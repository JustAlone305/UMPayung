const { initializeApp } = require("firebase-admin/app");
const { FieldValue, GeoPoint, getFirestore } = require("firebase-admin/firestore");
const { onDocumentCreated, onDocumentWritten } = require("firebase-functions/v2/firestore");

initializeApp();
const db = getFirestore();
const windowMs = 15 * 60 * 1000;
const activeStatuses = new Set(["Reported", "Verified", "Dispatched"]);

function distanceMeters(lat1, lon1, lat2, lon2) {
  const radians = degrees => degrees * Math.PI / 180;
  const a = Math.sin(radians(lat2 - lat1) / 2) ** 2
    + Math.cos(radians(lat1)) * Math.cos(radians(lat2)) * Math.sin(radians(lon2 - lon1) / 2) ** 2;
  return 12_742_000 * Math.asin(Math.sqrt(Math.min(1, a)));
}

exports.mergeNearbyHazardReports = onDocumentCreated({
  document: "hazardReports/{reportId}",
  retry: true,
}, async event => {
  if (!event.data) return;
  await db.runTransaction(async transaction => {
    const current = await transaction.get(event.data.ref);
    const report = current.data();
    if (!report || report.dedupChecked || !activeStatuses.has(report.status)) return;
    if (!Number.isFinite(report.timestamp) || !Number.isFinite(report.latitude)
        || !Number.isFinite(report.longitude)) return;

    // Serialize matching within each hazard type. The report marker makes event retries idempotent.
    const lock = db.collection("hazardMergeLocks").doc(report.type);
    await transaction.get(lock);
    const candidates = await transaction.get(db.collection("hazardReports")
      .where("timestamp", ">=", report.timestamp - windowMs)
      .where("timestamp", "<=", report.timestamp + windowMs));

    const match = candidates.docs
      .filter(candidate => candidate.id !== current.id)
      .map(candidate => ({ ref: candidate.ref, report: candidate.data() }))
      .filter(candidate => candidate.report.type === report.type && candidate.report.dedupChecked
        && activeStatuses.has(candidate.report.status))
      .map(candidate => ({
        ...candidate,
        distance: distanceMeters(report.latitude, report.longitude,
          candidate.report.latitude, candidate.report.longitude),
      }))
      .filter(candidate => candidate.distance <= 50)
      .sort((a, b) => a.distance - b.distance || a.report.timestamp - b.report.timestamp)[0];

    transaction.set(lock, { updatedAt: FieldValue.serverTimestamp() });
    if (match) {
      transaction.update(match.ref, { reportCount: FieldValue.increment(1), updatedAt: Date.now() });
      transaction.update(current.ref, {
        dedupChecked: true, status: "Merged", mergedInto: match.ref.id, updatedAt: Date.now(),
      });
    } else {
      transaction.update(current.ref, { dedupChecked: true });
    }
  });
});

exports.syncPendingFloodArea = onDocumentWritten({
  document: "hazardReports/{reportId}",
  retry: true,
}, async event => {
  const before = event.data?.before.data();
  const after = event.data?.after.data();
  if (before?.type !== "Flood" && after?.type !== "Flood") return;

  const reportId = event.params.reportId;
  const incident = db.collection("hazardReports").doc(reportId);
  const area = db.collection("pendingFloodAreas").doc(reportId);
  await db.runTransaction(async transaction => {
    // Read the current report so a delayed event cannot restore an obsolete marker.
    const report = (await transaction.get(incident)).data();
    if (report?.type === "Flood" && report.status === "Reported"
        && Number.isFinite(report.latitude) && Math.abs(report.latitude) <= 90
        && Number.isFinite(report.longitude) && Math.abs(report.longitude) <= 180) {
      transaction.set(area, { location: new GeoPoint(report.latitude, report.longitude) });
    } else {
      transaction.delete(area);
    }
  });
});

const { createHash } = require("node:crypto");
const { getMessaging } = require("firebase-admin/messaging");
const { onSchedule } = require("firebase-functions/v2/scheduler");

const metWarnings = "https://api.data.gov.my/weather/warning?limit=100";
const topic = "um_payung_public_weather";
const maximumReadingAgeMs = 2 * 60 * 60 * 1000;

async function fetchJson(url) {
  const response = await fetch(url, { signal: AbortSignal.timeout(15000) });
  if (!response.ok) throw new Error("Environmental feed HTTP " + response.status);
  return response.json();
}

function metTime(value) {
  if (typeof value !== "string") return NaN;
  return Date.parse(/(?:Z|[+-]\d{2}:?\d{2})$/i.test(value) ? value : value + "+08:00");
}

async function getStorms(now) {
  const payload = await fetchJson(metWarnings);
  if (!Array.isArray(payload)) throw new Error("Invalid MET warning feed");
  return payload.flatMap(warning => {
    const text = [warning.heading_en, warning.heading_bm, warning.text_en, warning.text_bm,
      warning.warning_issue?.title_en, warning.warning_issue?.title_bm]
      .filter(value => typeof value === "string").join(" ");
    const until = metTime(warning.valid_to);
    const from = metTime(warning.valid_from);
    if (!Number.isFinite(until) || until <= now || !Number.isFinite(from) || from > now
        || !/kuala lumpur|petaling jaya|petaling|selangor/i.test(text)
        || !/thunderstorm|heavy rain|ribut petir|hujan lebat/i.test(text)) return [];
    return [{
      label: warning.heading_en || warning.heading_bm || warning.warning_issue?.title_en || "MET Malaysia warning",
      expiresAt: until,
      id: createHash("sha256").update(String(warning.warning_issue?.issued) + text).digest("hex"),
    }];
  });
}

async function getAir(now) {
  const url = process.env.APIMS_FEED_URL;
  if (!url) return null;
  if (new URL(url).protocol !== "https:") throw new Error("APIMS feed URL must use HTTPS");
  const data = await fetchJson(url);
  const observedAt = Date.parse(data.observedAt);
  if (!Number.isInteger(data.api) || data.api < 0 || !Number.isFinite(observedAt)
      || observedAt > now || now - observedAt > maximumReadingAgeMs
      || typeof data.station !== "string" || !data.station.trim()) return null;
  return { api: data.api, station: data.station, observedAt };
}

async function publishOnce(id, title, body) {
  const event = db.collection("environmentAlertDeliveries").doc(id);
  if ((await event.get()).exists) return;
  await getMessaging().send({ topic, data: { id, title, body }, android: { priority: "high" } });
  await event.set({ sentAt: FieldValue.serverTimestamp() });
}

exports.syncCampusEnvironment = onSchedule({
  schedule: "every 15 minutes",
  timeZone: "Asia/Kuala_Lumpur",
  maxInstances: 1,
}, async () => {
  const now = Date.now();
  const [met, apims] = await Promise.allSettled([getStorms(now), getAir(now)]);
  if (met.status === "rejected") console.warn("MET warning sync failed");
  if (apims.status === "rejected") console.warn("APIMS reading sync failed");
  const storms = met.status === "fulfilled" ? met.value.sort((a, b) => a.expiresAt - b.expiresAt) : null;
  const air = apims.status === "fulfilled" ? apims.value : null;
  await db.collection("environment").doc("campus").set({
    storms: storms ?? [],
    metAvailable: storms !== null,
    airApi: air?.api ?? null,
    airStation: air?.station ?? null,
    airObservedAt: air?.observedAt ?? null,
    checkedAt: now,
  });
  for (const storm of storms ?? []) {
    await publishOnce("met-" + storm.id, "MET Malaysia weather warning",
      "Check the current warning. If you can safely relocate a vehicle parked near trees before the storm, do so now.");
  }
  if (air && air.api > 100) {
    const day = new Date(air.observedAt + 8 * 60 * 60 * 1000).toISOString().slice(0, 10);
    const stationId = createHash("sha256").update(air.station).digest("hex").slice(0, 16);
    await publishOnce("apims-" + stationId + "-" + day, "DOE APIMS haze advisory",
      "Air Pollutant Index " + air.api + " at " + air.station + ". Check official guidance and limit outdoor activity.");
  }
});

function routeIntersectsHazard(points, hazard) {
  const longitudeScale = Math.cos(3.12 * Math.PI / 180);
  for (let index = 1; index < points.length; index++) {
    const from = points[index - 1];
    const to = points[index];
    if (![from?.latitude, from?.longitude, to?.latitude, to?.longitude].every(Number.isFinite)) continue;
    const dx = (to.longitude - from.longitude) * longitudeScale;
    const dy = to.latitude - from.latitude;
    const x = (hazard.longitude - from.longitude) * longitudeScale;
    const y = hazard.latitude - from.latitude;
    const squared = dx * dx + dy * dy;
    const fraction = squared === 0 ? 0 : Math.min(1, Math.max(0, (x * dx + y * dy) / squared));
    if (Math.hypot(x - dx * fraction, y - dy * fraction) * 111195 <= 30) return true;
  }
  return false;
}

exports.checkSavedCommutes = onSchedule({
  schedule: "every 5 minutes",
  timeZone: "Asia/Kuala_Lumpur",
  maxInstances: 1,
}, async () => {
  const [activeReports, commutes] = await Promise.all([
    db.collection("hazardReports").where("status", "in", ["Verified", "Dispatched"]).get(),
    db.collectionGroup("commutes").get(),
  ]);
  const hazards = activeReports.docs.map(document => document.data()).filter(report => report.type !== "Haze");
  for (const commute of commutes.docs) {
    const user = commute.ref.parent.parent;
    const data = commute.data();
    if (!user || user.parent.id !== "users" || commute.id !== "current" || !Array.isArray(data.points)
        || typeof data.token !== "string" || data.token.length === 0) continue;
    const blocked = hazards.some(hazard => routeIntersectsHazard(data.points, hazard));
    if ((data.blocked ?? false) === blocked) continue;
    try {
      await getMessaging().send({
        token: data.token,
        data: {
          recipient: user.id,
          id: "commute-" + user.id,
          title: blocked ? "Saved commute interrupted" : "Saved commute cleared",
          body: blocked ? "A verified road hazard intersects your saved route. Check the map for a detour."
            : "The verified hazards affecting your saved route have cleared. Check the map before travelling.",
        },
        android: { priority: "high" },
      });
      await commute.ref.update({ blocked }, { lastUpdateTime: commute.updateTime });
    } catch (error) {
      if (error.code === "messaging/registration-token-not-registered") {
        await commute.ref.update({ token: "" }, { lastUpdateTime: commute.updateTime }).catch(() => {});
      } else {
        console.warn("Saved commute alert delivery failed");
      }
    }
  }
});

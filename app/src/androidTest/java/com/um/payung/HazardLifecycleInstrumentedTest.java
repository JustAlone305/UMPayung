package com.um.payung;

import android.content.Context;
import android.graphics.Bitmap;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.FirebaseFirestoreException;
import com.google.firebase.firestore.GeoPoint;
import com.google.firebase.firestore.Source;
import com.um.payung.models.CampusEdge;
import com.um.payung.models.CampusNode;
import com.um.payung.models.HazardReport;
import com.um.payung.ui.CampusMapView;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

@RunWith(AndroidJUnit4.class)
public class HazardLifecycleInstrumentedTest {
    private static final String PROJECT = "demo-um-payung";
    private static final String HOST = "10.0.2.2";
    private static final String AUTH_URL = "http://" + HOST + ":9099";
    private static final String API_KEY = "demo-api-key";

    @Test
    public void verifiedSignupReportRerouteAndClear() throws Exception {
        assumeTrue("Run only with the local Firebase Emulator Suite",
                "true".equals(InstrumentationRegistry.getArguments().getString("firebaseEmulator")));
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String runId = Long.toString(System.nanoTime());
        FirebaseOptions options = new FirebaseOptions.Builder().setProjectId(PROJECT)
                .setApplicationId("1:123456789:android:0000000000000000").setApiKey(API_KEY).build();
        FirebaseApp memberApp = FirebaseApp.initializeApp(context, options, "member-" + runId);
        FirebaseApp dispatcherApp = FirebaseApp.initializeApp(context, options, "dispatcher-" + runId);
        FirebaseApp observerApp = FirebaseApp.initializeApp(context, options, "observer-" + runId);
        try {
            FirebaseAuth member = auth(memberApp);
            FirebaseAuth dispatcher = auth(dispatcherApp);
            FirebaseAuth observer = auth(observerApp);
            FirebaseFirestore memberDb = firestore(memberApp);
            FirebaseFirestore dispatcherDb = firestore(dispatcherApp);
            FirebaseFirestore observerDb = firestore(observerApp);
            HazardStore reporter = new HazardStore(memberDb);
            HazardStore incidentQueue = new HazardStore(dispatcherDb);
            HazardStore mapSource = new HazardStore(observerDb);
            FirebaseUser reporterUser = signUp(member, "report-" + runId + "@siswa.um.edu.my");
            assertFalse(UmAccount.isVerified(reporterUser));
            HazardReport hazard = new HazardReport();
            hazard.setReporterId(reporterUser.getUid());
            hazard.setType("Flood");
            hazard.setSeverity("High");
            hazard.setDescription("Synthetic campus road flood");
            hazard.setLatitude(3.12);
            hazard.setLongitude(101.651);
            Bitmap bitmap = Bitmap.createBitmap(12, 12, Bitmap.Config.ARGB_8888);
            ByteArrayOutputStream photo = new ByteArrayOutputStream();
            try {
                assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 80, photo));
            } finally {
                bitmap.recycle();
            }
            byte[] jpeg = photo.toByteArray();
            expectDenied(reporter.submit(hazard, jpeg));
            verifyEmail(reporterUser);
            FirebaseUser adminUser = signUp(dispatcher, "dispatcher-" + runId + "@um.edu.my");
            verifyEmail(adminUser);
            JSONObject role = new JSONObject().put("localId", adminUser.getUid())
                    .put("customAttributes", new JSONObject().put("dispatcher", true).toString());
            request("/identitytoolkit.googleapis.com/v1/projects/" + PROJECT + "/accounts:update", role);
            assertEquals(Boolean.TRUE, await(adminUser.getIdToken(true)).getClaims().get("dispatcher"));
            FirebaseUser observerUser = signUp(observer, "observer-" + runId + "@um.edu.my");
            verifyEmail(observerUser);
            List<GeoPoint> commute = List.of(new GeoPoint(3.12, 101.65), new GeoPoint(3.12, 101.652));
            var commuteRef = SavedRoute.reference(observerDb, observerUser.getUid());
            await(SavedRoute.save(observerDb, observerUser.getUid(), commute));
            var savedCommute = await(commuteRef.get(Source.SERVER));
            assertEquals(commute, SavedRoute.readPoints(savedCommute));
            assertFalse(savedCommute.contains("token"));
            expectDenied(SavedRoute.save(memberDb, observerUser.getUid(), commute));
            expectDenied(commuteRef.set(Map.of("points", commute, "blocked", true)));
            await(commuteRef.set(Map.of("points", commute, "token", "legacy-demo-token")));
            List<GeoPoint> other = List.of(new GeoPoint(3.12, 101.651), new GeoPoint(3.12, 101.652));
            await(SavedRoute.save(observerDb, observerUser.getUid(), other));
            assertEquals(other, SavedRoute.readPoints(await(commuteRef.get(Source.SERVER))));
            await(SavedRoute.save(observerDb, observerUser.getUid(), commute));
            expectDenied(SavedRoute.reference(memberDb, observerUser.getUid()).get(Source.SERVER));

            String placePath = "users/" + reporterUser.getUid() + "/savedPlaces/A";
            var savedPlace = memberDb.document(placePath);
            await(savedPlace.set(Map.of("name", "Test place", "nodeId", "A")));
            expectDenied(observerDb.document(placePath).delete());
            await(savedPlace.delete());
            assertFalse(await(savedPlace.get(Source.SERVER)).exists());

            assertEquals(Arrays.asList("A", "B"), route(context, active(mapSource)));
            await(reporter.submit(hazard, jpeg));
            var incident = dispatcherDb.collection("hazardReports").document(hazard.getId());
            assertEquals("Reported", await(incident.get(Source.SERVER)).getString("status"));
            assertEquals(hazard.getId(), await(reporter.reportsByUser(reporterUser.getUid())
                    .get(Source.SERVER)).getDocuments().get(0).getId());
            expectDenied(mapSource.reportsByUser(reporterUser.getUid()).get(Source.SERVER));
            assertArrayEquals(jpeg, await(dispatcherDb.document(hazard.getPhotoUrl()).get(Source.SERVER))
                    .getBlob("jpeg").toBytes());
            assertArrayEquals(jpeg, await(memberDb.document(hazard.getPhotoUrl()).get(Source.SERVER))
                    .getBlob("jpeg").toBytes());
            var observerPhoto = observerDb.document(hazard.getPhotoUrl());
            expectDenied(observerPhoto.get(Source.SERVER));
            var floodArea = observerDb.collection("pendingFloodAreas").document(hazard.getId());
            boolean functionsEnabled = "true".equals(InstrumentationRegistry.getArguments().getString("firebaseFunctions"));
            if (functionsEnabled) {
                GeoPoint location = new GeoPoint(hazard.getLatitude(), hazard.getLongitude());
                waitForField(floodArea, "location", location);
                assertEquals(Map.of("location", location), await(floodArea.get(Source.SERVER)).getData());
                expectDenied(floodArea.update("location", new GeoPoint(3.12, 101.653)));
                waitForField(incident, "dedupChecked", true);
                HazardReport duplicate = new HazardReport();
                duplicate.setReporterId(reporterUser.getUid());
                duplicate.setType("Flood");
                duplicate.setSeverity("High");
                duplicate.setDescription("Same flood reported nearby");
                duplicate.setLatitude(hazard.getLatitude() + 0.0001);
                duplicate.setLongitude(hazard.getLongitude());
                await(reporter.submit(duplicate, jpeg));
                var merged = dispatcherDb.collection("hazardReports").document(duplicate.getId());
                waitForField(merged, "status", "Merged");
                assertEquals(hazard.getId(), await(merged.get(Source.SERVER)).getString("mergedInto"));
                assertEquals(Long.valueOf(2), await(incident.get(Source.SERVER)).getLong("reportCount"));
            }
            assertEquals(Arrays.asList("A", "B"), route(context, active(mapSource)));
            assertFalse(SavedRoute.isInterrupted(commute, active(mapSource)));
            expectDenied(reporter.updateStatus(hazard.getId(), "Verified"));

            HazardReport rejected = new HazardReport();
            rejected.setReporterId(reporterUser.getUid());
            rejected.setType("Blocked_drain");
            rejected.setSeverity("Medium");
            rejected.setDescription("Synthetic report for the rejection test");
            rejected.setLatitude(hazard.getLatitude());
            rejected.setLongitude(hazard.getLongitude());
            await(reporter.submit(rejected, jpeg));
            expectDenied(reporter.updateStatus(rejected.getId(), "Rejected"));
            expectDenied(mapSource.updateStatus(rejected.getId(), "Rejected"));
            await(incidentQueue.updateStatus(rejected.getId(), "Rejected"));
            assertEquals("Rejected", await(memberDb.collection("hazardReports").document(rejected.getId())
                    .get(Source.SERVER)).getString("status"));
            expectDenied(observerDb.collection("hazardReports").document(rejected.getId()).get(Source.SERVER));
            expectDenied(observerDb.document(rejected.getPhotoUrl()).get(Source.SERVER));
            expectDenied(incidentQueue.updateStatus(rejected.getId(), "Verified"));
            assertTrue(active(mapSource).stream().noneMatch(report -> rejected.getId().equals(report.getId())));
            assertFalse(SavedRoute.isInterrupted(commute, active(mapSource)));

            await(incidentQueue.updateStatus(hazard.getId(), "Verified"));
            expectDenied(incidentQueue.updateStatus(hazard.getId(), "Rejected"));
            if (functionsEnabled) awaitFloodAreaRemoval(floodArea);
            assertArrayEquals(jpeg, await(observerPhoto.get(Source.SERVER)).getBlob("jpeg").toBytes());
            expectDenied(observerDb.collection("hazardPhotos").get(Source.SERVER));
            assertEquals(Arrays.asList("A", "C", "B"), route(context, active(mapSource)));
            assertTrue(SavedRoute.isInterrupted(commute, active(mapSource)));
            List<GeoPoint> differentCommute = List.of(new GeoPoint(3.123, 101.65), new GeoPoint(3.123, 101.652));
            assertFalse(SavedRoute.isInterrupted(differentCommute, active(mapSource)));
            HazardReport haze = new HazardReport();
            haze.setType("Haze");
            haze.setStatus("Verified");
            haze.setLatitude(hazard.getLatitude());
            haze.setLongitude(hazard.getLongitude());
            assertFalse(SavedRoute.isInterrupted(commute, List.of(haze)));
            await(incidentQueue.updateStatus(hazard.getId(), "Dispatched"));
            assertArrayEquals(jpeg, await(observerPhoto.get(Source.SERVER)).getBlob("jpeg").toBytes());
            assertEquals(Arrays.asList("A", "C", "B"), route(context, active(mapSource)));
            await(incidentQueue.updateStatus(hazard.getId(), "Cleared"));
            expectDenied(observerPhoto.get(Source.SERVER));
            assertFalse(SavedRoute.isInterrupted(commute, active(mapSource)));
            assertEquals("Cleared", await(memberDb.collection("hazardReports").document(hazard.getId())
                    .get(Source.SERVER)).getString("status"));
            assertEquals(Arrays.asList("A", "B"), route(context, active(mapSource)));
        } finally {
            memberApp.delete();
            dispatcherApp.delete();
            observerApp.delete();
        }
    }

    private static void awaitFloodAreaRemoval(com.google.firebase.firestore.DocumentReference area) throws Exception {
        long expires = android.os.SystemClock.elapsedRealtime() + 30_000;
        do {
            if (!await(area.get(Source.SERVER)).exists()) return;
            Thread.sleep(250);
        } while (android.os.SystemClock.elapsedRealtime() < expires);
        fail("Pending flood area still exists after verification");
    }

    private static FirebaseUser signUp(FirebaseAuth auth, String email) throws Exception {
        assertTrue(UmAccount.isCampusEmail(email));
        return await(auth.createUserWithEmailAndPassword(email, "Local-test-password-2026!")).getUser();
    }

    private static void verifyEmail(FirebaseUser user) throws Exception {
        await(user.sendEmailVerification());
        var codes = request("/emulator/v1/projects/" + PROJECT + "/oobCodes", null).getJSONArray("oobCodes");
        for (int index = codes.length() - 1; index >= 0; index--) {
            JSONObject code = codes.getJSONObject(index);
            if (!user.getEmail().equals(code.optString("email"))) continue;
            request("/identitytoolkit.googleapis.com/v1/accounts:update?key=" + API_KEY,
                    new JSONObject().put("oobCode", code.getString("oobCode")));
            await(user.reload());
            await(user.getIdToken(true));
            assertTrue(UmAccount.isVerified(user));
            return;
        }
        fail("No verification code for local test account");
    }

    private static FirebaseAuth auth(FirebaseApp app) {
        FirebaseAuth auth = FirebaseAuth.getInstance(app);
        auth.useEmulator(HOST, 9099);
        return auth;
    }

    private static FirebaseFirestore firestore(FirebaseApp app) {
        FirebaseFirestore firestore = FirebaseFirestore.getInstance(app);
        firestore.useEmulator(HOST, 8080);
        return firestore;
    }

    private static List<HazardReport> active(HazardStore store) throws Exception {
        return await(store.activeHazards().get(Source.SERVER)).toObjects(HazardReport.class);
    }

    private static List<String> route(Context context, List<HazardReport> hazards) {
        var result = new java.util.concurrent.atomic.AtomicReference<List<String>>();
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            Map<String, CampusNode> nodes = new HashMap<>();
            nodes.put("A", new CampusNode("A", 3.12, 101.65));
            nodes.put("B", new CampusNode("B", 3.12, 101.652));
            nodes.put("C", new CampusNode("C", 3.122, 101.651));
            List<CampusEdge> edges = Arrays.asList(new CampusEdge("direct", "A", "B", 200),
                    new CampusEdge("first-detour", "A", "C", 250),
                    new CampusEdge("second-detour", "C", "B", 250));
            CampusMapView map = new CampusMapView(context, null);
            map.setGraph(new CampusGraphParser.GraphData(nodes, edges));
            map.setHazards(hazards, true);
            map.selectSavedPoint("A");
            map.selectSavedPoint("B");
            result.set(map.currentRoute().stream().map(CampusNode::getId).collect(Collectors.toList()));
        });
        return result.get();
    }

    private static <T> T await(Task<T> task) throws Exception {
        return Tasks.await(task, 30, TimeUnit.SECONDS);
    }

    private static void waitForField(com.google.firebase.firestore.DocumentReference document,
                                     String field, Object expected) throws Exception {
        long expires = android.os.SystemClock.elapsedRealtime() + 30000;
        do {
            if (expected.equals(await(document.get(Source.SERVER)).get(field))) return;
            Thread.sleep(250);
        } while (android.os.SystemClock.elapsedRealtime() < expires);
        fail("Local Functions trigger did not update " + field);
    }

    private static void expectDenied(Task<?> task) throws Exception {
        try {
            await(task);
            fail("Firestore rules permitted an unauthorized operation");
        } catch (ExecutionException exception) {
            Throwable cause = exception.getCause();
            assertTrue(cause instanceof FirebaseFirestoreException);
            assertEquals(FirebaseFirestoreException.Code.PERMISSION_DENIED, ((FirebaseFirestoreException) cause).getCode());
        }
    }

    private static JSONObject request(String path, JSONObject body) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(AUTH_URL + path).openConnection();
        try {
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(10000);
            if (path.contains("/projects/") && body != null) connection.setRequestProperty("Authorization", "Bearer owner");
            if (body != null) {
                connection.setRequestMethod("POST");
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/json");
                try (OutputStream output = connection.getOutputStream()) {
                    output.write(body.toString().getBytes(StandardCharsets.UTF_8));
                }
            }
            int status = connection.getResponseCode();
            if (status < 200 || status >= 300) throw new IllegalStateException("Auth emulator request failed: " + status);
            try (InputStream input = connection.getInputStream()) {
                ByteArrayOutputStream output = new ByteArrayOutputStream();
                byte[] chunk = new byte[1024];
                int count;
                while ((count = input.read(chunk)) != -1) output.write(chunk, 0, count);
                return new JSONObject(output.toString("UTF-8"));
            }
        } finally {
            connection.disconnect();
        }
    }
}

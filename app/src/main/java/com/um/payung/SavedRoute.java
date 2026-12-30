package com.um.payung;

import com.google.android.gms.tasks.Task;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.GeoPoint;
import com.um.payung.models.HazardReport;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class SavedRoute {
    public static final String OPEN_ON_MAP = "openSavedRoute";
    public static final double HAZARD_DISTANCE_METERS = 30;
    private static final double DEGREE_METERS = 111_195;
    private static final double LONGITUDE_SCALE = Math.cos(Math.toRadians(3.12));

    private SavedRoute() {}

    public static DocumentReference reference(FirebaseFirestore db, String userId) {
        return db.collection("users").document(userId).collection("commutes").document("current");
    }

    public static Task<Void> save(FirebaseFirestore db, String userId, List<GeoPoint> points) {
        return reference(db, userId).set(Collections.singletonMap("points", points));
    }

    public static List<GeoPoint> readPoints(DocumentSnapshot document) {
        Object raw = document.get("points");
        if (!(raw instanceof List<?>)) return Collections.emptyList();
        List<?> values = (List<?>) raw;
        if (values.size() < 2 || values.size() > 1000) return Collections.emptyList();
        List<GeoPoint> points = new ArrayList<>(values.size());
        for (Object point : values) {
            if (!(point instanceof GeoPoint)) return Collections.emptyList();
            points.add((GeoPoint) point);
        }
        return points;
    }

    public static boolean isInterrupted(List<GeoPoint> points, List<HazardReport> reports) {
        for (HazardReport report : reports) {
            if ("Haze".equals(report.getType()) || !("Verified".equals(report.getStatus())
                    || "Dispatched".equals(report.getStatus()))) continue;
            for (int index = 1; index < points.size(); index++) {
                GeoPoint from = points.get(index - 1);
                GeoPoint to = points.get(index);
                if (intersects(from.getLatitude(), from.getLongitude(),
                        to.getLatitude(), to.getLongitude(), report)) return true;
            }
        }
        return false;
    }

    public static boolean intersects(double startLat, double startLon, double endLat, double endLon,
                                     HazardReport report) {
        double dx = (endLon - startLon) * LONGITUDE_SCALE;
        double dy = endLat - startLat;
        double x = (report.getLongitude() - startLon) * LONGITUDE_SCALE;
        double y = report.getLatitude() - startLat;
        double squared = dx * dx + dy * dy;
        double fraction = squared == 0 ? 0 : Math.max(0, Math.min(1, (x * dx + y * dy) / squared));
        return Math.hypot(x - fraction * dx, y - fraction * dy) * DEGREE_METERS <= HAZARD_DISTANCE_METERS;
    }
}

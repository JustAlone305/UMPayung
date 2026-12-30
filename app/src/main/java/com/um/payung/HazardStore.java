package com.um.payung;

import com.google.android.gms.tasks.Task;
import com.google.firebase.firestore.Blob;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.Query;
import com.um.payung.models.HazardReport;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

public final class HazardStore {
    private final FirebaseFirestore database;

    public HazardStore(FirebaseFirestore database) {
        this.database = database;
    }

    public Query activeHazards() {
        return database.collection("hazardReports").whereIn("status", Arrays.asList("Verified", "Dispatched"));
    }

    public Query reportsByUser(String userId) {
        return database.collection("hazardReports").whereEqualTo("reporterId", userId);
    }

    public Task<Void> submit(HazardReport report, byte[] jpeg) {
        var document = database.collection("hazardReports").document();
        var photo = database.collection("hazardPhotos").document(document.getId());
        long now = System.currentTimeMillis();
        report.setId(document.getId());
        report.setStatus("Reported");
        report.setReportCount(1);
        report.setTimestamp(now);
        report.setUpdatedAt(now);
        report.setPhotoUrl(photo.getPath());
        Map<String, Object> photoFields = new HashMap<>();
        photoFields.put("owner", report.getReporterId());
        photoFields.put("jpeg", Blob.fromBytes(jpeg));
        return database.batch().set(document, report).set(photo, photoFields).commit();
    }

    public Task<Void> updateStatus(String reportId, String status) {
        return database.collection("hazardReports").document(reportId)
                .update("status", status, "updatedAt", System.currentTimeMillis());
    }
}

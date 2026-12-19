package com.um.payung.firebase;

import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.ListenerRegistration;
import com.um.payung.models.HazardReport;
import com.um.payung.models.User;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;


public class FirestoreManager {

    public static final String USERS = "users";
    public static final String HAZARDS = "hazardReports";

    public static final String STATUS_REPORTED = "Reported";
    public static final String STATUS_VERIFIED = "Verified";
    public static final String STATUS_CLEARED = "Cleared";

    public interface Callback<T> {
        void onSuccess(T result);
        void onError(Exception e);
    }

    private static FirestoreManager instance;
    private final FirebaseFirestore db;

    private FirestoreManager() {
        db = FirebaseFirestore.getInstance();
    }

    public static synchronized FirestoreManager getInstance() {
        if (instance == null) {
            instance = new FirestoreManager();
        }
        return instance;
    }

    // ===================== User =====================

    public void saveUser(User user, Callback<Void> cb) {
        db.collection(USERS).document(user.getUid()).set(user)
                .addOnSuccessListener(v -> cb.onSuccess(null))
                .addOnFailureListener(cb::onError);
    }

    public void getUser(String uid, Callback<User> cb) {
        db.collection(USERS).document(uid).get()
                .addOnSuccessListener(snap -> cb.onSuccess(snap.toObject(User.class)))
                .addOnFailureListener(cb::onError);
    }

    public void updateFcmToken(String uid, String token, Callback<Void> cb) {
        db.collection(USERS).document(uid).update("fcmToken", token)
                .addOnSuccessListener(v -> cb.onSuccess(null))
                .addOnFailureListener(cb::onError);
    }

    public void updateLanguage(String uid, String language, Callback<Void> cb) {
        db.collection(USERS).document(uid).update("language", language)
                .addOnSuccessListener(v -> cb.onSuccess(null))
                .addOnFailureListener(cb::onError);
    }

    // ================== HazardReport ==================
    public void addHazardReport(HazardReport report, Callback<String> cb) {
        DocumentReference ref = db.collection(HAZARDS).document();
        long now = System.currentTimeMillis();

        report.setId(ref.getId());
        if (report.getTimestamp() == 0) report.setTimestamp(now);
        report.setUpdatedAt(now);
        if (report.getStatus() == null) report.setStatus(STATUS_REPORTED);
        if (report.getReportCount() == 0) report.setReportCount(1);

        ref.set(report)
                .addOnSuccessListener(v -> cb.onSuccess(ref.getId()))
                .addOnFailureListener(cb::onError);
    }

    public void getHazardReport(String id, Callback<HazardReport> cb) {
        db.collection(HAZARDS).document(id).get()
                .addOnSuccessListener(snap -> cb.onSuccess(snap.toObject(HazardReport.class)))
                .addOnFailureListener(cb::onError);
    }

    public void updateHazardStatus(String id, String status, Callback<Void> cb) {
        Map<String, Object> updates = new HashMap<>();
        updates.put("status", status);
        updates.put("updatedAt", System.currentTimeMillis());

        db.collection(HAZARDS).document(id).update(updates)
                .addOnSuccessListener(v -> cb.onSuccess(null))
                .addOnFailureListener(cb::onError);
    }

    public void incrementReportCount(String id, Callback<Void> cb) {
        Map<String, Object> updates = new HashMap<>();
        updates.put("reportCount", FieldValue.increment(1));
        updates.put("updatedAt", System.currentTimeMillis());

        db.collection(HAZARDS).document(id).update(updates)
                .addOnSuccessListener(v -> cb.onSuccess(null))
                .addOnFailureListener(cb::onError);
    }

    public void deleteHazardReport(String id, Callback<Void> cb) {
        db.collection(HAZARDS).document(id).delete()
                .addOnSuccessListener(v -> cb.onSuccess(null))
                .addOnFailureListener(cb::onError);
    }

    public void getRecentHazards(long sinceMillis, Callback<List<HazardReport>> cb) {
        db.collection(HAZARDS).whereGreaterThanOrEqualTo("timestamp", sinceMillis).get()
                .addOnSuccessListener(snap -> cb.onSuccess(snap.toObjects(HazardReport.class)))
                .addOnFailureListener(cb::onError);
    }


    public ListenerRegistration listenToActiveHazards(Callback<List<HazardReport>> cb) {
        return db.collection(HAZARDS)
                .whereIn("status", Arrays.asList(STATUS_REPORTED, STATUS_VERIFIED))
                .addSnapshotListener((snap, e) -> {
                    if (e != null) {
                        cb.onError(e);
                        return;
                    }
                    if (snap != null) {
                        cb.onSuccess(snap.toObjects(HazardReport.class));
                    }
                });
    }
}
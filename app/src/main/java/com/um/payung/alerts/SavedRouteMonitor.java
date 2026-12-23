package com.um.payung.alerts;

import android.content.Context;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.GeoPoint;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.MetadataChanges;
import com.um.payung.HazardStore;
import com.um.payung.SavedRoute;
import com.um.payung.UmAccount;
import com.um.payung.models.HazardReport;

import java.util.Collections;
import java.util.List;

public final class SavedRouteMonitor {
    private final Context context;
    private final FirebaseAuth auth = FirebaseAuth.getInstance();
    private final FirebaseFirestore db = FirebaseFirestore.getInstance();
    private final FirebaseAuth.IdTokenListener accountListener = this::onAccountChanged;
    private ListenerRegistration routeListener;
    private ListenerRegistration hazardListener;
    private String userId;
    private boolean started;
    private List<GeoPoint> points = Collections.emptyList();
    private List<HazardReport> currentHazards;

    public SavedRouteMonitor(Context context) {
        this.context = context.getApplicationContext();
    }

    public void start() {
        started = true;
        auth.addIdTokenListener(accountListener);
    }

    public void stop() {
        started = false;
        auth.removeIdTokenListener(accountListener);
        stopListening();
    }

    private void onAccountChanged(FirebaseAuth auth) {
        if (!started) return;
        FirebaseUser user = auth.getCurrentUser();
        if (!UmAccount.isVerified(user)) {
            stopListening();
            SavedRouteAlerts.stop(context);
            return;
        }
        String uid = user.getUid();
        if (uid.equals(userId)) return;
        stopListening();
        userId = uid;
        routeListener = SavedRoute.reference(db, uid).addSnapshotListener(MetadataChanges.INCLUDE, (snapshot, error) -> {
            if (!uid.equals(userId)) return;
            if (error != null || snapshot == null || snapshot.getMetadata().isFromCache()
                    || snapshot.getMetadata().hasPendingWrites()) {
                points = Collections.emptyList();
                return;
            }
            points = SavedRoute.readPoints(snapshot);
            if (points.isEmpty()) {
                stopHazards();
                SavedRouteAlerts.stop(context);
                return;
            }
            SavedRouteAlerts.schedule(context);
            if (hazardListener == null) {
                hazardListener = new HazardStore(db).activeHazards().addSnapshotListener(MetadataChanges.INCLUDE,
                        (hazards, issue) -> {
                            if (!uid.equals(userId)) return;
                            currentHazards = issue == null && hazards != null && !hazards.getMetadata().isFromCache()
                                    && !hazards.getMetadata().hasPendingWrites()
                                    ? hazards.toObjects(HazardReport.class) : null;
                            recheck();
                        });
            }
            recheck();
        });
    }

    public void recheck() {
        if (userId != null && !points.isEmpty() && currentHazards != null) {
            SavedRouteAlerts.check(context, userId, points, currentHazards);
        }
    }

    private void stopListening() {
        userId = null;
        if (routeListener != null) routeListener.remove();
        routeListener = null;
        points = Collections.emptyList();
        stopHazards();
    }

    private void stopHazards() {
        if (hazardListener != null) hazardListener.remove();
        hazardListener = null;
        currentHazards = null;
    }
}

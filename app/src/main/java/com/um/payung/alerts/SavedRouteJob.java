package com.um.payung.alerts;

import android.app.job.JobParameters;
import android.app.job.JobService;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.GeoPoint;
import com.google.firebase.firestore.Source;
import com.um.payung.HazardStore;
import com.um.payung.SavedRoute;
import com.um.payung.UmAccount;
import com.um.payung.models.HazardReport;

import java.util.List;

public class SavedRouteJob extends JobService {
    private JobParameters running;

    @Override
    public boolean onStartJob(JobParameters parameters) {
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (!UmAccount.isVerified(user)) {
            SavedRouteAlerts.stop(this);
            return false;
        }
        if (!SavedRouteAlerts.canNotify(this)) return false;

        running = parameters;
        String uid = user.getUid();
        FirebaseFirestore db = FirebaseFirestore.getInstance();
        SavedRoute.reference(db, uid).get(Source.SERVER).addOnCompleteListener(route -> {
            if (running != parameters) return;
            if (!route.isSuccessful() || route.getResult().getMetadata().hasPendingWrites()) {
                finish(parameters);
                return;
            }
            List<GeoPoint> points = SavedRoute.readPoints(route.getResult());
            if (points.isEmpty()) {
                finish(parameters);
                SavedRouteAlerts.stop(this);
                return;
            }
            new HazardStore(db).activeHazards().get(Source.SERVER).addOnCompleteListener(result -> {
                if (running != parameters) return;
                if (result.isSuccessful() && !result.getResult().getMetadata().hasPendingWrites()) {
                    SavedRouteAlerts.check(this, uid, points, result.getResult().toObjects(HazardReport.class));
                }
                finish(parameters);
            });
        });
        return true;
    }

    private void finish(JobParameters parameters) {
        running = null;
        jobFinished(parameters, false);
    }

    @Override
    public boolean onStopJob(JobParameters parameters) {
        if (running == parameters) running = null;
        return false;
    }
}

package com.um.payung.ui;

import android.annotation.SuppressLint;
import android.location.Location;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.widget.TextView;

import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.LocationCallback;
import com.google.android.gms.location.LocationRequest;
import com.google.android.gms.location.LocationResult;
import com.google.android.gms.location.LocationServices;
import com.google.android.gms.location.Priority;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.snackbar.Snackbar;
import com.google.firebase.firestore.GeoPoint;
import com.um.payung.R;

import java.util.List;
import java.util.concurrent.TimeUnit;

final class WalkingNavigation {
    private static final long STALE_AFTER_MILLIS = 15_000;
    private static final float MAX_GUIDANCE_ACCURACY_METERS = 45f;
    private final CampusMapView map;
    private final View root;
    private final MaterialButton toggle;
    private final View recenter;
    private final TextView status;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final FusedLocationProviderClient locations;
    private final Runnable signalTimeout = this::showSignalLost;
    private LocationCallback tracking;
    private Location lastFix;
    private List<GeoPoint> previousRoute;

    WalkingNavigation(View root, CampusMapView map) {
        this.root = root;
        this.map = map;
        toggle = root.findViewById(R.id.map_navigation);
        recenter = root.findViewById(R.id.map_navigation_recenter);
        status = root.findViewById(R.id.map_navigation_status);
        locations = LocationServices.getFusedLocationProviderClient(root.getContext());
        recenter.setOnClickListener(button -> map.followGps());
    }

    boolean isTracking() {
        return tracking != null;
    }

    void onRouteChanged() {
        List<GeoPoint> route = map.navigableRoute();
        if (tracking == null && previousRoute != route) status.setVisibility(View.GONE);
        previousRoute = route;
        if (tracking != null && route.isEmpty()) {
            stop();
            message(R.string.map_navigation_route_changed);
        }
        toggle.setVisibility(route.isEmpty() ? View.GONE : View.VISIBLE);
        if (tracking != null && lastFix != null) showProgress(lastFix);
    }

    @SuppressLint("MissingPermission")
    void start() {
        if (tracking != null || map.navigableRoute().size() < 2) return;
        LocationCallback callback = new LocationCallback() {
            @Override
            public void onLocationResult(LocationResult result) {
                if (tracking != this) return;
                Location fix = result.getLastLocation();
                if (fix == null || TimeUnit.NANOSECONDS.toMillis(
                        SystemClock.elapsedRealtimeNanos() - fix.getElapsedRealtimeNanos()) > STALE_AFTER_MILLIS) return;
                lastFix = fix;
                main.removeCallbacks(signalTimeout);
                main.postDelayed(signalTimeout, STALE_AFTER_MILLIS);
                showProgress(fix);
            }
        };
        tracking = callback;
        map.setGpsTracking(true);
        map.setKeepScreenOn(true);
        toggle.setText(R.string.map_navigation_stop);
        status.setVisibility(View.VISIBLE);
        status.setText(R.string.map_navigation_waiting);
        main.postDelayed(signalTimeout, STALE_AFTER_MILLIS);
        LocationRequest request = new LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 2000)
                .setMinUpdateIntervalMillis(1000)
                .setMaxUpdateAgeMillis(0)
                .build();
        try {
            locations.requestLocationUpdates(request, callback, Looper.getMainLooper())
                    .addOnFailureListener(error -> {
                        if (tracking == callback) {
                            stop();
                            message(R.string.map_navigation_unavailable);
                        }
                    });
        } catch (SecurityException error) {
            stop();
            message(R.string.map_navigation_permission);
        }
    }

    private void showProgress(Location fix) {
        List<GeoPoint> route = map.navigableRoute();
        if (route.size() < 2) return;
        GeoPoint position = new GeoPoint(fix.getLatitude(), fix.getLongitude());
        if (!map.isWithinBasemap(position.getLatitude(), position.getLongitude())) {
            map.clearGpsPosition();
            recenter.setVisibility(View.GONE);
            status.setText(R.string.map_navigation_outside);
            return;
        }

        float accuracy = fix.hasAccuracy() ? fix.getAccuracy() : Float.POSITIVE_INFINITY;
        map.setGpsPosition(position, accuracy);
        recenter.setVisibility(View.VISIBLE);
        if (accuracy > MAX_GUIDANCE_ACCURACY_METERS) {
            status.setText(R.string.map_navigation_low_accuracy);
            return;
        }

        WalkingRouteProgress progress = WalkingRouteProgress.from(route, position);
        if (progress.hasArrived(accuracy)) {
            stop();
            status.setText(R.string.map_navigation_arrived);
            status.setVisibility(View.VISIBLE);
        } else if (progress.isOffRoute(accuracy)) {
            status.setText(root.getResources().getString(R.string.map_navigation_off_route,
                    Math.round(progress.distanceFromRouteMeters)));
        } else {
            status.setText(root.getResources().getString(R.string.map_navigation_remaining,
                    Math.max(1, Math.round(progress.remainingMeters))));
        }
    }

    private void showSignalLost() {
        lastFix = null;
        map.clearGpsPosition();
        recenter.setVisibility(View.GONE);
        status.setText(R.string.map_navigation_signal_lost);
    }

    void stop() {
        LocationCallback callback = tracking;
        tracking = null;
        if (callback != null) locations.removeLocationUpdates(callback);
        main.removeCallbacks(signalTimeout);
        lastFix = null;
        map.setGpsTracking(false);
        map.setKeepScreenOn(false);
        status.setVisibility(View.GONE);
        recenter.setVisibility(View.GONE);
        toggle.setText(R.string.map_navigation_start);
    }

    void message(int text) {
        Snackbar.make(root, text, Snackbar.LENGTH_LONG).show();
    }
}

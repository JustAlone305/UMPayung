package com.um.payung.ui;

import com.google.firebase.firestore.GeoPoint;

import java.util.List;

final class WalkingRouteProgress {
    private static final double METERS_PER_DEGREE = 111_195;
    private static final double OFF_ROUTE_METERS = 35;
    private static final double ARRIVAL_METERS = 18;

    final double remainingMeters;
    final double distanceFromRouteMeters;
    final double distanceToFinishMeters;

    private WalkingRouteProgress(double remaining, double fromRoute, double toFinish) {
        remainingMeters = remaining;
        distanceFromRouteMeters = fromRoute;
        distanceToFinishMeters = toFinish;
    }

    static WalkingRouteProgress from(List<GeoPoint> route, GeoPoint position) {
        double longitudeScale = METERS_PER_DEGREE * Math.cos(Math.toRadians(position.getLatitude()));
        double distanceWalked = 0;
        double closestProgress = 0;
        double closestDistance = Double.POSITIVE_INFINITY;
        GeoPoint first = route.get(0);
        double x0 = (first.getLongitude() - position.getLongitude()) * longitudeScale;
        double y0 = (first.getLatitude() - position.getLatitude()) * METERS_PER_DEGREE;
        for (int i = 1; i < route.size(); i++) {
            GeoPoint point = route.get(i);
            double x1 = (point.getLongitude() - position.getLongitude()) * longitudeScale;
            double y1 = (point.getLatitude() - position.getLatitude()) * METERS_PER_DEGREE;
            double dx = x1 - x0;
            double dy = y1 - y0;
            double squared = dx * dx + dy * dy;
            double fraction = squared == 0 ? 0 : Math.max(0, Math.min(1, -(x0 * dx + y0 * dy) / squared));
            double segment = Math.sqrt(squared);
            double distance = Math.hypot(x0 + fraction * dx, y0 + fraction * dy);
            if (distance < closestDistance) {
                closestDistance = distance;
                closestProgress = distanceWalked + fraction * segment;
            }
            distanceWalked += segment;
            x0 = x1;
            y0 = y1;
        }
        return new WalkingRouteProgress(distanceWalked - closestProgress, closestDistance, Math.hypot(x0, y0));
    }

    boolean isOffRoute(float accuracyMeters) {
        return distanceFromRouteMeters > Math.max(OFF_ROUTE_METERS, accuracyMeters);
    }

    boolean hasArrived(float accuracyMeters) {
        return accuracyMeters <= ARRIVAL_METERS && remainingMeters <= ARRIVAL_METERS
                && distanceToFinishMeters <= ARRIVAL_METERS;
    }
}

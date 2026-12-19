package com.um.payung.utils;

public final class HaversineHelper {

    // Average radius of the Earth in meters
    private static final double EARTH_RADIUS_METERS = 6371000.0;

    // Maximum distance for duplicate hazard reports
    public static final double DUPLICATE_DISTANCE_METERS = 50.0;

    // Maximum time difference for duplicate hazard reports
    public static final long DUPLICATE_TIME_MILLIS = 15 * 60 * 1000L;

    // Prevent instantiation of this utility class
    private HaversineHelper() {
    }
    // Calculate the distance between two GPS coordinates in meters
    public static double calculateDistance(
            double lat1,
            double lon1,
            double lat2,
            double lon2) {

        // Validate both GPS coordinates
        validateCoordinates(lat1, lon1);
        validateCoordinates(lat2, lon2);

        // Convert coordinate differences from degrees to radians
        double deltaLat = Math.toRadians(lat2 - lat1);
        double deltaLon = Math.toRadians(lon2 - lon1);

        // Convert latitudes from degrees to radians
        double lat1Rad = Math.toRadians(lat1);
        double lat2Rad = Math.toRadians(lat2);

        // Apply the Haversine formula
        double a =
                Math.pow(Math.sin(deltaLat / 2), 2)
                        + Math.cos(lat1Rad)
                        * Math.cos(lat2Rad)
                        * Math.pow(Math.sin(deltaLon / 2), 2);

        // Prevent floating-point rounding errors
        a = Math.max(0.0, Math.min(1.0, a));

        double c = 2 * Math.atan2(
                Math.sqrt(a),
                Math.sqrt(1 - a)
        );

        // Return the distance in meters
        return EARTH_RADIUS_METERS * c;
    }
    // Calculate the absolute time difference in milliseconds
    public static long calculateTimeDifference(
            long timestamp1,
            long timestamp2) {

        // Validate both timestamps
        validateTimestamp(timestamp1);
        validateTimestamp(timestamp2);

        return Math.abs(timestamp2 - timestamp1);
    }
    // Check whether two hazard reports are possible duplicates
    public static boolean isDuplicate(
            double lat1,
            double lon1,
            long timestamp1,
            double lat2,
            double lon2,
            long timestamp2) {

        // Calculate the distance between two reports
        double distance = calculateDistance(
                lat1,
                lon1,
                lat2,
                lon2
        );

        // Calculate the absolute time difference
        long timeDifference = calculateTimeDifference(
                timestamp1,
                timestamp2
        );

        // Both conditions must be satisfied
        return distance <= DUPLICATE_DISTANCE_METERS
                && timeDifference <= DUPLICATE_TIME_MILLIS;
    }
    // Validate GPS coordinates
    private static void validateCoordinates(
            double latitude,
            double longitude) {

        if (Double.isNaN(latitude)
                || Double.isInfinite(latitude)
                || latitude < -90.0
                || latitude > 90.0) {

            throw new IllegalArgumentException(
                    "Latitude must be between -90 and 90"
            );
        }

        if (Double.isNaN(longitude)
                || Double.isInfinite(longitude)
                || longitude < -180.0
                || longitude > 180.0) {

            throw new IllegalArgumentException(
                    "Longitude must be between -180 and 180"
            );
        }
    }
    // Validate Unix timestamp in milliseconds
    private static void validateTimestamp(long timestamp) {

        if (timestamp < 0) {

            throw new IllegalArgumentException(
                    "Timestamp must not be negative"
            );
        }
    }
}
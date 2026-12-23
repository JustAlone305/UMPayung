package com.um.payung.utils;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertFalse;

public class HaversineHelperTest {

    // Allowed floating-point error in meters
    private static final double DELTA = 0.01;

    // Test 1: Same location
    @Test
    public void calculateDistance_sameLocation_returnsZero() {

        double distance = HaversineHelper.calculateDistance(
                3.120000, 101.650000,
                3.120000, 101.650000
        );

        assertEquals(0.0, distance, DELTA);
    }

    // Test 2: Nearby locations
    @Test
    public void calculateDistance_nearbyLocations_returnsCorrectDistance() {

        double distance = HaversineHelper.calculateDistance(
                3.120000, 101.650000,
                3.120300, 101.650000
        );

        assertEquals(33.36, distance, DELTA);
    }

    // Test 3: Distant locations
    @Test
    public void calculateDistance_distantLocations_returnsCorrectDistance() {

        double distance = HaversineHelper.calculateDistance(
                3.120000, 101.650000,
                3.121000, 101.650000
        );

        assertEquals(111.19, distance, DELTA);
    }

    // Test 4: Distance should be independent of direction
    @Test
    public void calculateDistance_reverseCoordinates_returnsSameDistance() {

        double distanceAB = HaversineHelper.calculateDistance(
                3.120000, 101.650000,
                3.120300, 101.650200
        );

        double distanceBA = HaversineHelper.calculateDistance(
                3.120300, 101.650200,
                3.120000, 101.650000
        );

        assertEquals(distanceAB, distanceBA, DELTA);
    }

    // Test 5: Distance near the 50-meter boundary
    @Test
    public void calculateDistance_boundary_returnsApproximately50Meters() {

        double distance = HaversineHelper.calculateDistance(
                3.120000, 101.650000,
                3.12044966, 101.650000
        );

        assertEquals(50.0, distance, DELTA);
    }
    // Test 6: Same timestamp
    @Test
    public void calculateTimeDifference_sameTimestamp_returnsZero() {

        long timestamp = 1760000000000L;

        long difference = HaversineHelper.calculateTimeDifference(
                timestamp,
                timestamp
        );

        assertEquals(0L, difference);
    }

    // Test 7: Normal time difference
    @Test
    public void calculateTimeDifference_eightMinutes_returnsCorrectValue() {

        long timestamp1 = 1760000000000L;
        long timestamp2 = timestamp1 + 480000L;

        long difference = HaversineHelper.calculateTimeDifference(
                timestamp1,
                timestamp2
        );

        assertEquals(480000L, difference);
    }

    // Test 8: Reverse timestamp order
    @Test
    public void calculateTimeDifference_reverseTimestamps_returnsPositiveValue() {

        long timestamp1 = 1760000000000L;
        long timestamp2 = timestamp1 + 480000L;

        long difference = HaversineHelper.calculateTimeDifference(
                timestamp2,
                timestamp1
        );

        assertEquals(480000L, difference);
    }

    // Test 9: Exact 15-minute boundary
    @Test
    public void calculateTimeDifference_exactBoundary_returnsCorrectValue() {

        long timestamp1 = 1760000000000L;
        long timestamp2 = timestamp1 + 900000L;

        long difference = HaversineHelper.calculateTimeDifference(
                timestamp1,
                timestamp2
        );

        assertEquals(900000L, difference);
    }

    // Test 10: One millisecond beyond the time boundary
    @Test
    public void calculateTimeDifference_exceedsBoundary_returnsCorrectValue() {

        long timestamp1 = 1760000000000L;
        long timestamp2 = timestamp1 + 900001L;

        long difference = HaversineHelper.calculateTimeDifference(
                timestamp1,
                timestamp2
        );

        assertEquals(900001L, difference);
    }
    // Test 11: Both conditions are satisfied
    @Test
    public void isDuplicate_bothWithinLimits_returnsTrue() {

        long timestamp = 1760000000000L;

        boolean result = HaversineHelper.isDuplicate(
                3.120000, 101.650000, timestamp,
                3.120300, 101.650000, timestamp + 480000L
        );

        assertTrue(result);
    }

    // Test 12: Distance exceeds 50 meters
    @Test
    public void isDuplicate_distanceExceeded_returnsFalse() {

        long timestamp = 1760000000000L;

        boolean result = HaversineHelper.isDuplicate(
                3.120000, 101.650000, timestamp,
                3.121000, 101.650000, timestamp + 480000L
        );

        assertFalse(result);
    }

    // Test 13: Time difference exceeds 15 minutes
    @Test
    public void isDuplicate_timeExceeded_returnsFalse() {

        long timestamp = 1760000000000L;

        boolean result = HaversineHelper.isDuplicate(
                3.120000, 101.650000, timestamp,
                3.120300, 101.650000, timestamp + 960000L
        );

        assertFalse(result);
    }

    // Test 14: Both conditions exceed their limits
    @Test
    public void isDuplicate_bothExceeded_returnsFalse() {

        long timestamp = 1760000000000L;

        boolean result = HaversineHelper.isDuplicate(
                3.120000, 101.650000, timestamp,
                3.121000, 101.650000, timestamp + 960000L
        );

        assertFalse(result);
    }

    // Test 15: Identical location and timestamp
    @Test
    public void isDuplicate_identicalReports_returnsTrue() {

        long timestamp = 1760000000000L;

        boolean result = HaversineHelper.isDuplicate(
                3.120000, 101.650000, timestamp,
                3.120000, 101.650000, timestamp
        );

        assertTrue(result);
    }

    // Test 16: Reverse report order
    @Test
    public void isDuplicate_reverseReports_returnsSameResult() {

        long timestamp = 1760000000000L;

        boolean resultAB = HaversineHelper.isDuplicate(
                3.120000, 101.650000, timestamp,
                3.120300, 101.650000, timestamp + 480000L
        );

        boolean resultBA = HaversineHelper.isDuplicate(
                3.120300, 101.650000, timestamp + 480000L,
                3.120000, 101.650000, timestamp
        );

        assertTrue(resultAB);
        assertEquals(resultAB, resultBA);
    }
    // Test 17: Exact 50-meter distance boundary
    @Test
    public void isDuplicate_exactDistanceBoundary_returnsTrue() {

        double latitude = Math.toDegrees(50.0 / 6371000.0);
        long timestamp = 1760000000000L;

        assertTrue(HaversineHelper.isDuplicate(
                0.0, 0.0, timestamp,
                latitude, 0.0, timestamp
        ));
    }

    // Test 18: Distance slightly exceeds 50 meters
    @Test
    public void isDuplicate_aboveDistanceBoundary_returnsFalse() {

        double latitude = Math.toDegrees(50.01 / 6371000.0);
        long timestamp = 1760000000000L;

        assertFalse(HaversineHelper.isDuplicate(
                0.0, 0.0, timestamp,
                latitude, 0.0, timestamp
        ));
    }

    // Test 19: Exact 15-minute time boundary
    @Test
    public void isDuplicate_exactTimeBoundary_returnsTrue() {

        long timestamp = 1760000000000L;

        assertTrue(HaversineHelper.isDuplicate(
                3.120000, 101.650000, timestamp,
                3.120000, 101.650000, timestamp + 900000L
        ));
    }

    // Test 20: One millisecond beyond the time boundary
    @Test
    public void isDuplicate_aboveTimeBoundary_returnsFalse() {

        long timestamp = 1760000000000L;

        assertFalse(HaversineHelper.isDuplicate(
                3.120000, 101.650000, timestamp,
                3.120000, 101.650000, timestamp + 900001L
        ));
    }

    // Test 21: Both conditions reach their boundaries
    @Test
    public void isDuplicate_bothAtBoundary_returnsTrue() {

        double latitude = Math.toDegrees(50.0 / 6371000.0);
        long timestamp = 1760000000000L;

        assertTrue(HaversineHelper.isDuplicate(
                0.0, 0.0, timestamp,
                latitude, 0.0, timestamp + 900000L
        ));
    }

    // Test 22: Invalid latitude
    @Test(expected = IllegalArgumentException.class)
    public void calculateDistance_invalidLatitude_throwsException() {

        HaversineHelper.calculateDistance(
                95.0, 101.65,
                3.12, 101.65
        );
    }

    // Test 23: Invalid longitude
    @Test(expected = IllegalArgumentException.class)
    public void calculateDistance_invalidLongitude_throwsException() {

        HaversineHelper.calculateDistance(
                3.12, 101.65,
                3.12, 200.0
        );
    }

    // Test 24: NaN coordinate
    @Test(expected = IllegalArgumentException.class)
    public void calculateDistance_nanCoordinate_throwsException() {

        HaversineHelper.calculateDistance(
                Double.NaN, 101.65,
                3.12, 101.65
        );
    }

    // Test 25: Infinite coordinate
    @Test(expected = IllegalArgumentException.class)
    public void calculateDistance_infiniteCoordinate_throwsException() {

        HaversineHelper.calculateDistance(
                3.12, Double.POSITIVE_INFINITY,
                3.12, 101.65
        );
    }

    // Test 26: Negative timestamp
    @Test(expected = IllegalArgumentException.class)
    public void calculateTimeDifference_negativeTimestamp_throwsException() {

        HaversineHelper.calculateTimeDifference(
                -1000L,
                1760000000000L
        );
    }

    // Test 27: Extreme timestamps without overflow
    @Test
    public void calculateTimeDifference_extremeTimestamps_noOverflow() {

        assertEquals(
                Long.MAX_VALUE,
                HaversineHelper.calculateTimeDifference(
                        0L, Long.MAX_VALUE
                )
        );

        assertEquals(
                Long.MAX_VALUE,
                HaversineHelper.calculateTimeDifference(
                        Long.MAX_VALUE, 0L
                )
        );
    }

    // Test 28: Duplicate detection with invalid input
    @Test(expected = IllegalArgumentException.class)
    public void isDuplicate_invalidInput_throwsException() {

        HaversineHelper.isDuplicate(
                95.0, 101.65, 1760000000000L,
                3.12, 101.65, 1760000000000L
        );
    }
}
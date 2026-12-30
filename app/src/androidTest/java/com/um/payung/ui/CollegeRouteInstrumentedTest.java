package com.um.payung.ui;

import android.content.Context;
import android.os.SystemClock;
import android.view.MotionEvent;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.google.firebase.firestore.GeoPoint;
import com.um.payung.CampusGraphParser;
import com.um.payung.models.CampusNode;
import com.um.payung.models.HazardReport;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
public class CollegeRouteInstrumentedTest {
    @Test
    public void routesBetweenSelectedCollegesAndRecomputesForVerifiedHazards() throws Exception {
        var instrumentation = InstrumentationRegistry.getInstrumentation();
        Context context = instrumentation.getTargetContext();
        CampusGraphParser.GraphData graph = CampusGraphParser.loadUMGraph(context);
        CampusBasemap basemap = CampusBasemap.load(context);
        assertEquals(13, basemap.colleges.size());
        assertEquals(14, basemap.faculties.size());
        assertEquals(2, basemap.gates.size());

        instrumentation.runOnMainSync(() -> {
            CampusMapView map = new CampusMapView(context, null);
            map.setGraph(graph);
            map.setBasemap(basemap);
            map.setHazards(Collections.emptyList(), true);
            CampusBasemap.Place start = basemap.colleges.get(0);
            for (CampusBasemap.Place destination : basemap.colleges.subList(1, basemap.colleges.size())) {
                map.resetSelection();
                map.selectPlace(start);
                assertTrue("The first tap should only select a start", map.currentRoute().isEmpty());
                map.selectPlace(destination);
                assertFalse("No walking route to " + destination.code, map.currentRoute().isEmpty());
            }

            for (CampusBasemap.Place gate : basemap.gates) {
                for (CampusBasemap.Place faculty : basemap.faculties) {
                    map.resetSelection();
                    map.selectPlace(gate);
                    map.selectPlace(faculty);
                    assertFalse("No mapped walking route from " + gate.code + " to " + faculty.code,
                            map.currentRoute().isEmpty());
                }
            }

            CampusBasemap.Place college = basemap.colleges.get(1);
            map.selectPlace(start);
            assertTrue("Choosing again after a route should start a new route", map.currentRoute().isEmpty());
            map.selectPlace(start);
            assertTrue("A route requires two distinct endpoints", map.currentRoute().isEmpty());
            map.selectPlace(college);
            List<CampusNode> baseline = map.currentRoute();
            assertTrue(baseline.size() > 2);
            List<String> original = nodeIds(baseline);

            int middle = baseline.size() / 2;
            CampusNode a = baseline.get(middle - 1);
            CampusNode b = baseline.get(middle);
            HazardReport flood = new HazardReport();
            flood.setId("test-flood");
            flood.setType("Flood");
            flood.setStatus("Verified");
            flood.setLatitude((a.getLatitude() + b.getLatitude()) / 2);
            flood.setLongitude((a.getLongitude() + b.getLongitude()) / 2);
            flood.setStatus("Reported");
            map.setOwnPendingReports(Map.of(flood.getId(), flood));
            assertTrue(map.hasPendingFloodAreas());
            assertFalse(map.hasPendingHazardMarkers());
            assertEquals("A pending flood must not interrupt routing", original, nodeIds(map.currentRoute()));

            HazardReport tree = new HazardReport();
            tree.setType("Fallen_tree");
            map.setOwnPendingReports(Map.of(flood.getId(), flood, "test-tree", tree));
            assertTrue(map.hasPendingHazardMarkers());

            flood.setStatus("Verified");
            map.setHazards(Collections.singletonList(flood), true);
            assertFalse("Verified flood must replace the pending overlay", map.hasPendingFloodAreas());
            map.setOwnPendingReports(Collections.emptyMap());
            assertNotEquals("Verified flood did not affect this route", original, nodeIds(map.currentRoute()));

            map.setHazards(Collections.emptyList(), true);
            assertEquals(original, nodeIds(map.currentRoute()));

            map.setHazards(Collections.emptyList(), false);
            assertTrue(map.currentRoute().isEmpty());
            map.setHazards(Collections.emptyList(), true);
            assertEquals(original, nodeIds(map.currentRoute()));
            map.resetSelection();
            assertTrue(map.currentRoute().isEmpty());
        });
    }

    @Test
    public void tappingOverlappingHazardsShowsBothReportsWithoutSelectingARoad() throws Exception {
        var instrumentation = InstrumentationRegistry.getInstrumentation();
        Context context = instrumentation.getTargetContext();
        CampusBasemap basemap = CampusBasemap.load(context);
        var graph = CampusGraphParser.loadUMGraph(context);
        instrumentation.runOnMainSync(() -> {
            CampusMapView map = new CampusMapView(context, null);
            map.layout(0, 0, 720, 900);
            map.setGraph(graph);
            map.setBasemap(basemap);

            HazardReport tree = new HazardReport();
            tree.setId("tree");
            tree.setType("Fallen_tree");
            tree.setStatus("Reported");
            tree.setLatitude((basemap.minLat + basemap.maxLat) / 2);
            tree.setLongitude((basemap.minLon + basemap.maxLon) / 2);
            HazardReport haze = new HazardReport();
            haze.setId("haze");
            haze.setType("Haze");
            haze.setStatus("Verified");
            haze.setLatitude(tree.getLatitude());
            haze.setLongitude(tree.getLongitude());
            map.setOwnPendingReports(Map.of(tree.getId(), tree));
            map.setHazards(Collections.singletonList(haze), true);

            var selected = new java.util.ArrayList<HazardReport>();
            map.setHazardSelectionListener(selected::addAll);
            long now = SystemClock.uptimeMillis();
            MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, 360, 450, 0);
            MotionEvent up = MotionEvent.obtain(now, now + 30, MotionEvent.ACTION_UP, 360, 450, 0);
            try {
                map.dispatchTouchEvent(down);
                map.dispatchTouchEvent(up);
            } finally {
                down.recycle();
                up.recycle();
            }
            assertEquals(List.of(haze, tree), selected);
            assertEquals(null, map.selectedPoint());
        });
    }

    @Test
    public void savedRouteFromProfileReachesMapWithOriginalPoints() throws Exception {
        var instrumentation = InstrumentationRegistry.getInstrumentation();
        Context context = instrumentation.getTargetContext();
        CampusBasemap basemap = CampusBasemap.load(context);
        List<GeoPoint> original = List.of(new GeoPoint(3.120, 101.650), new GeoPoint(3.121, 101.652));
        var args = FrontendPanels.savedRouteArguments("route-owner", original);
        assertTrue(FrontendPanels.savedRoutePoints(args, "other-account").isEmpty());
        instrumentation.runOnMainSync(() -> {
            CampusMapView map = new CampusMapView(context, null);
            map.setBasemap(basemap);
            List<GeoPoint> points = FrontendPanels.savedRoutePoints(args, "route-owner");
            assertEquals(original, points);
            map.showSavedRoute(points);
            assertTrue(map.isShowingSavedRoute());
            map.resetSelection();
            assertFalse(map.isShowingSavedRoute());
        });
    }

    @Test
    public void safetyAssistantMatchesOnlyCurrentVerifiedReportsNearRequestedCollege() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        CampusBasemap basemap = CampusBasemap.load(context);
        var live = CampusHazardLookup.parse("Is KK 4 flooded right now?");
        assertTrue(live.live);
        var places = CampusHazardLookup.places(live, basemap);
        assertEquals(1, places.size());
        var kk4 = places.get(0);
        assertEquals("KK4", kk4.code);
        assertFalse(CampusHazardLookup.parse("What should I do if I see flooding near KK4?").live);
        assertTrue(CampusHazardLookup.parse("What should I do if I see flooding near KK4?").floodAdvice);
        assertTrue(CampusHazardLookup.parse("Adakah KK4 banjir sekarang?").live);
        assertFalse(CampusHazardLookup.parse("Will KK4 flood tomorrow?").live);
        assertTrue(CampusHazardLookup.places(CampusHazardLookup.parse("Is KK40 flooded?"), basemap).isEmpty());

        HazardReport flood = hazardAt(kk4, "Flood", "Verified", .0004);
        HazardReport pending = hazardAt(kk4, "Flood", "Reported", 0);
        HazardReport farFlood = hazardAt(kk4, "Flood", "Dispatched", .004);
        HazardReport tree = hazardAt(kk4, "Fallen_tree", "Verified", 0);
        HazardReport cleared = hazardAt(kk4, "Flood", "Cleared", 0);
        assertEquals(List.of(flood), CampusHazardLookup.matching(live, kk4,
                List.of(flood, pending, farFlood, tree, cleared)));
        assertTrue(CampusHazardLookup.matching(live, kk4, List.of(pending, farFlood, tree, cleared)).isEmpty());
    }

    private static HazardReport hazardAt(CampusBasemap.Place place, String type, String status, double offset) {
        HazardReport report = new HazardReport();
        report.setType(type);
        report.setStatus(status);
        report.setLatitude(place.latitude + offset);
        report.setLongitude(place.longitude);
        return report;
    }

    @Test
    public void walkingProgressFollowsTheRouteAndRequiresAccurateArrival() {
        GeoPoint start = new GeoPoint(3.12, 101.650);
        GeoPoint turn = new GeoPoint(3.12, 101.651);
        GeoPoint finish = new GeoPoint(3.121, 101.651);
        List<GeoPoint> path = List.of(start, turn, finish);
        var beginning = WalkingRouteProgress.from(path, start);
        var middle = WalkingRouteProgress.from(path, turn);
        var offRoute = WalkingRouteProgress.from(path, new GeoPoint(3.119, 101.651));
        var ending = WalkingRouteProgress.from(path, finish);
        assertTrue(beginning.remainingMeters > 210);
        assertTrue(middle.remainingMeters > 100 && middle.remainingMeters < 120);
        assertFalse(middle.isOffRoute(10));
        assertTrue(offRoute.isOffRoute(10));
        assertFalse(offRoute.hasArrived(10));
        assertTrue(ending.hasArrived(10));
        assertFalse(ending.hasArrived(40));
    }

    private static List<String> nodeIds(List<CampusNode> nodes) {
        return nodes.stream().map(CampusNode::getId).collect(Collectors.toList());
    }
}

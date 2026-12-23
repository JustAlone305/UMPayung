package com.um.payung.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.Typeface;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

import com.google.firebase.firestore.GeoPoint;
import com.um.payung.CampusGraphParser;
import com.um.payung.CampusRouter;
import com.um.payung.R;
import com.um.payung.SavedRoute;
import com.um.payung.models.CampusEdge;
import com.um.payung.models.CampusNode;
import com.um.payung.models.HazardReport;

import java.util.Collections;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

public class CampusMapView extends View {
    private static final double DEGREE_METERS = 111_195;
    private static final double CAMPUS_LONGITUDE_SCALE = Math.cos(Math.toRadians(3.12));
    private static final double PLACE_SNAP_METERS = 120;
    private static final float MAX_ZOOM = 8f;
    private static final float ZOOM_STEP = 1.4f;
    private static final int ROUTE_COLOR = Color.rgb(24, 78, 188);
    private static final int START_COLOR = Color.rgb(143, 83, 16);
    private static final int DESTINATION_COLOR = Color.rgb(20, 42, 82);
    private final DashPathEffect pendingFloodOutline;
    private Map<String, GeoPoint> pendingFloodAreas = Collections.emptyMap();
    private Map<String, HazardReport> ownPendingReports = Collections.emptyMap();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint routePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path routePath = new Path();
    private final Path directionArrow = new Path();
    private final PathMeasure routeMeasure = new PathMeasure();
    private final float[] arrowPosition = new float[2];
    private final float[] arrowTangent = new float[2];
    private final String startLabel;
    private final String finishLabel;
    private final GestureDetector gestures;
    private final ScaleGestureDetector pinch;
    private CampusBasemap basemap;
    private Consumer<GeoPoint> reportPointListener;
    private GeoPoint reportPoint;
    private CampusBasemap.Place startPlace;
    private CampusBasemap.Place destinationPlace;
    private BiConsumer<CampusBasemap.Place, CampusBasemap.Place> placeSelection = (first, second) -> {};
    private final List<RectF> placeLabels = new ArrayList<>();
    private final List<CampusBasemap.Place> labeledPlaces = new ArrayList<>();
    private final List<CampusBasemap.Place> visibleMarkers = new ArrayList<>();
    private float zoom = 1f;
    private float offsetX;
    private float offsetY;
    private boolean multiTouch;
    private CampusGraphParser.GraphData graph;
    private CampusRouter router;
    private Set<String> connectedNodes = Collections.emptySet();
    private CampusNode start;
    private CampusNode destination;
    private int selectionMessage;
    private List<HazardReport> hazards = Collections.emptyList();
    private final List<HazardReport> hazardMarkers = new ArrayList<>();
    private Consumer<List<HazardReport>> hazardSelection = ignored -> {};
    private List<HazardReport> historicalHazards;
    private boolean live;
    private List<String> route = Collections.emptyList();
    private List<GeoPoint> savedRoute = Collections.emptyList();
    private List<GeoPoint> displayedRoute = Collections.emptyList();
    private boolean frameRoute;
    private boolean trackingGps;
    private boolean followingGps;
    private GeoPoint gpsPosition;
    private float gpsAccuracy;
    private boolean savedRouteBlocked;
    private Consumer<CharSequence> routeStatus = ignored -> {};
    private double minLat = Double.POSITIVE_INFINITY;
    private double minLon = Double.POSITIVE_INFINITY;
    private double maxLat = Double.NEGATIVE_INFINITY;
    private double maxLon = Double.NEGATIVE_INFINITY;

    public CampusMapView(Context context, AttributeSet attrs) {
        super(context, attrs);
        startLabel = context.getString(R.string.map_route_start_pin);
        finishLabel = context.getString(R.string.map_route_finish_pin);
        routePaint.setStrokeCap(Paint.Cap.ROUND);
        routePaint.setStrokeJoin(Paint.Join.ROUND);
        routePaint.setTypeface(Typeface.DEFAULT_BOLD);
        routePaint.setTextAlign(Paint.Align.CENTER);
        pendingFloodOutline = new DashPathEffect(new float[]{5 * density(), 3 * density()}, 0);
        gestures = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent event) {
                return true;
            }

            @Override
            public boolean onSingleTapUp(MotionEvent event) {
                if (!multiTouch) {
                    performClick();
                    if (reportPointListener != null) {
                        pickReportPoint(event.getX(), event.getY());
                    } else if (!selectHazard(event.getX(), event.getY()) && !trackingGps
                            && !selectPlaceLabel(event.getX(), event.getY())) {
                        selectNearestRoad(event.getX(), event.getY());
                    }
                }
                return true;
            }

            @Override
            public boolean onScroll(MotionEvent startEvent, MotionEvent currentEvent,
                                    float distanceX, float distanceY) {
                if (!multiTouch) {
                    frameRoute = false;
                    followingGps = false;
                    offsetX -= distanceX;
                    offsetY -= distanceY;
                    constrainPan();
                    invalidate();
                }
                return true;
            }
        });
        pinch = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(ScaleGestureDetector detector) {
                zoomAround(detector.getScaleFactor(), detector.getFocusX(), detector.getFocusY());
                return true;
            }
        });
        pinch.setQuickScaleEnabled(false);
    }

    public void zoomIn() {
        zoomAround(ZOOM_STEP, getWidth() / 2f, getHeight() / 2f);
    }

    public void zoomOut() {
        zoomAround(1f / ZOOM_STEP, getWidth() / 2f, getHeight() / 2f);
    }

    public void fitCampus() {
        frameRoute = false;
        followingGps = false;
        zoom = 1f;
        offsetX = 0;
        offsetY = 0;
        invalidate();
    }

    void showLocation(double latitude, double longitude) {
        frameRoute = false;
        followingGps = false;
        zoom = 2.2f;
        offsetX = 0;
        offsetY = 0;
        double scale = scale();
        offsetX = getWidth() / 2f - x(longitude, scale);
        offsetY = getHeight() / 2f - y(latitude, scale);
        constrainPan();
        invalidate();
    }

    void setBasemap(CampusBasemap data) {
        basemap = data;
        minLat = data.minLat;
        minLon = data.minLon;
        maxLat = data.maxLat;
        maxLon = data.maxLon;
        fitCampus();
    }

    void enableReportPointPicking(Consumer<GeoPoint> listener) {
        reportPointListener = listener;
    }

    boolean showReportPoint(GeoPoint point) {
        if (!isWithinBasemap(point.getLatitude(), point.getLongitude())) return false;
        reportPoint = point;
        showLocation(point.getLatitude(), point.getLongitude());
        return true;
    }

    boolean isWithinBasemap(double latitude, double longitude) {
        return basemap != null && latitude >= minLat && latitude <= maxLat
                && longitude >= minLon && longitude <= maxLon;
    }

    private void pickReportPoint(float touchX, float touchY) {
        if (basemap == null) return;
        double mapScale = scale();
        double latitude = (minLat + maxLat) / 2 - (touchY - getHeight() / 2d - offsetY) / mapScale;
        double longitude = (minLon + maxLon) / 2
                + (touchX - getWidth() / 2d - offsetX) / (mapScale * CAMPUS_LONGITUDE_SCALE);
        if (!isWithinBasemap(latitude, longitude)) return;
        reportPoint = new GeoPoint(latitude, longitude);
        reportPointListener.accept(reportPoint);
        invalidate();
    }

    private boolean hasMap() {
        return basemap != null || (graph != null && !graph.edges.isEmpty());
    }

    void setPlaceSelectionListener(BiConsumer<CampusBasemap.Place, CampusBasemap.Place> listener) {
        placeSelection = listener;
    }

    void selectPlace(CampusBasemap.Place place) {
        CampusNode node = nearestConnectedNode(place.latitude, place.longitude, PLACE_SNAP_METERS);
        if (node == null) {
            selectionMessage = R.string.map_place_not_connected;
            updateRoute();
            return;
        }
        select(node, place);
    }

    private boolean selectPlaceLabel(float touchX, float touchY) {
        for (int index = 0; index < placeLabels.size(); index++) {
            if (placeLabels.get(index).contains(touchX, touchY)) {
                selectPlace(labeledPlaces.get(index));
                return true;
            }
        }
        CampusBasemap.Place nearest = null;
        double nearestDistance = 10 * density();
        double scale = scale();
        for (CampusBasemap.Place marker : visibleMarkers) {
            double distance = Math.hypot(x(marker.longitude, scale) - touchX, y(marker.latitude, scale) - touchY);
            if (distance < nearestDistance) {
                nearest = marker;
                nearestDistance = distance;
            }
        }
        if (nearest == null) return false;
        selectPlace(nearest);
        return true;
    }

    private void zoomAround(float factor, float focusX, float focusY) {
        if (!hasMap()) return;
        frameRoute = false;
        followingGps = false;
        float next = Math.max(1f, Math.min(MAX_ZOOM, zoom * factor));
        float ratio = next / zoom;
        float x = focusX - getWidth() / 2f;
        float y = focusY - getHeight() / 2f;
        offsetX = x - (x - offsetX) * ratio;
        offsetY = y - (y - offsetY) * ratio;
        zoom = next;
        constrainPan();
        invalidate();
    }

    private void constrainPan() {
        if (!hasMap()) return;
        double scale = scale();
        float limitX = (float) Math.max(0, ((maxLon - minLon) * CAMPUS_LONGITUDE_SCALE * scale - getWidth()) / 2);
        float limitY = (float) Math.max(0, ((maxLat - minLat) * scale - getHeight()) / 2);
        offsetX = Math.max(-limitX, Math.min(limitX, offsetX));
        offsetY = Math.max(-limitY, Math.min(limitY, offsetY));
    }

    @Override
    protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        if (followingGps && gpsPosition != null) centerGps();
        else if (frameRoute && !displayedRoute.isEmpty()) fitWalkingRoute();
        else constrainPan();
    }

    public void setRouteStatusListener(Consumer<CharSequence> listener) {
        routeStatus = listener;
    }

    public void setGraph(CampusGraphParser.GraphData graph) {
        this.graph = graph;
        router = new CampusRouter(graph);
        connectedNodes = router.largestConnectedNetwork();
        minLat = Double.POSITIVE_INFINITY;
        minLon = Double.POSITIVE_INFINITY;
        maxLat = Double.NEGATIVE_INFINITY;
        maxLon = Double.NEGATIVE_INFINITY;
        for (CampusEdge edge : graph.edges) {
            CampusNode node = graph.nodes.get(edge.getFromNodeId());
            if (node == null) continue;
            minLat = Math.min(minLat, node.getLatitude());
            maxLat = Math.max(maxLat, node.getLatitude());
            minLon = Math.min(minLon, node.getLongitude());
            maxLon = Math.max(maxLon, node.getLongitude());
        }
        fitCampus();
        updateRoute();
    }

    public void setHazards(List<HazardReport> active, boolean current) {
        live = current;
        hazards = active == null ? Collections.emptyList() : active;
        refreshHazardMarkers();
        updateRoute();
    }

    public void setPendingFloodAreas(Map<String, GeoPoint> areas) {
        pendingFloodAreas = areas;
        refreshHazardMarkers();
    }

    void setOwnPendingReports(Map<String, HazardReport> reports) {
        ownPendingReports = reports;
        refreshHazardMarkers();
    }

    boolean hasPendingFloodAreas() {
        return pendingFloodAreas.keySet().stream().anyMatch(id -> !isActiveHazard(id))
                || ownPendingReports.entrySet().stream().anyMatch(entry ->
                        "Flood".equals(entry.getValue().getType()) && !isActiveHazard(entry.getKey()));
    }

    boolean hasPendingHazardMarkers() {
        return ownPendingReports.entrySet().stream().anyMatch(entry ->
                !"Flood".equals(entry.getValue().getType()) && !isActiveHazard(entry.getKey()));
    }

    void setHazardSelectionListener(Consumer<List<HazardReport>> listener) {
        hazardSelection = listener;
    }

    private void refreshHazardMarkers() {
        hazardMarkers.clear();
        hazardMarkers.addAll(hazards);
        for (Map.Entry<String, HazardReport> entry : ownPendingReports.entrySet()) {
            if (!isActiveHazard(entry.getKey())) hazardMarkers.add(entry.getValue());
        }
        for (Map.Entry<String, GeoPoint> entry : pendingFloodAreas.entrySet()) {
            if (isActiveHazard(entry.getKey()) || ownPendingReports.containsKey(entry.getKey())) continue;
            GeoPoint location = entry.getValue();
            HazardReport flood = new HazardReport();
            flood.setId(entry.getKey());
            flood.setType("Flood");
            flood.setStatus("Reported");
            flood.setLatitude(location.getLatitude());
            flood.setLongitude(location.getLongitude());
            hazardMarkers.add(flood);
        }
        invalidate();
    }

    private boolean selectHazard(float touchX, float touchY) {
        if (hazardMarkers.isEmpty() || !hasMap()) return false;
        double mapScale = scale();
        double radius = 16 * density();
        List<HazardReport> matching = new ArrayList<>();
        for (HazardReport report : hazardMarkers) {
            float px = x(report.getLongitude(), mapScale);
            float py = y(report.getLatitude(), mapScale);
            if (inView(px, py) && Math.hypot(px - touchX, py - touchY) <= radius) matching.add(report);
        }
        if (matching.isEmpty()) return false;
        matching.sort(Comparator.comparingDouble(report -> Math.hypot(
                x(report.getLongitude(), mapScale) - touchX, y(report.getLatitude(), mapScale) - touchY)));
        hazardSelection.accept(matching);
        return true;
    }

    private boolean isActiveHazard(String id) {
        return hazards.stream().anyMatch(report -> Objects.equals(report.getId(), id));
    }

    public void showHotspots(List<HazardReport> incidents) {
        historicalHazards = incidents;
        invalidate();
    }

    boolean isShowingSavedRoute() {
        return !savedRoute.isEmpty();
    }

    void showSavedRoute(List<GeoPoint> points) {
        resetSelection();
        savedRoute = points;
        frameRoute = true;
        updateRoute();
    }

    public void resetSelection() {
        frameRoute = false;
        savedRoute = Collections.emptyList();
        selectionMessage = 0;
        startPlace = null;
        destinationPlace = null;
        start = null;
        destination = null;
        placeSelection.accept(null, null);
        updateRoute();
    }

    private CampusNode nearestConnectedNode(double latitude, double longitude, double radiusMeters) {
        CampusNode closest = null;
        double best = radiusMeters;
        for (String id : connectedNodes) {
            CampusNode node = graph.nodes.get(id);
            double dx = (node.getLongitude() - longitude) * CAMPUS_LONGITUDE_SCALE;
            double dy = node.getLatitude() - latitude;
            double distance = Math.hypot(dx, dy) * DEGREE_METERS;
            if (distance < best) {
                closest = node;
                best = distance;
            }
        }
        return closest;
    }

    public CampusNode selectedPoint() {
        return destination == null ? start : destination;
    }

    public List<CampusNode> currentRoute() {
        java.util.ArrayList<CampusNode> points = new java.util.ArrayList<>();
        for (String node : route) points.add(graph.nodes.get(node));
        return points;
    }

    public void selectSavedPoint(String nodeId) {
        if (graph != null && graph.nodes.containsKey(nodeId)) select(graph.nodes.get(nodeId), null);
    }

    private void select(CampusNode node, CampusBasemap.Place place) {
        savedRoute = Collections.emptyList();
        selectionMessage = 0;
        if (start == null || destination != null) {
            frameRoute = false;
            start = node;
            startPlace = place;
            destination = null;
            destinationPlace = null;
        } else if (start.getId().equals(node.getId())) {
            selectionMessage = R.string.map_different_destination;
        } else {
            destination = node;
            destinationPlace = place;
            frameRoute = true;
        }
        placeSelection.accept(startPlace, destinationPlace);
        updateRoute();
    }

    private void updateRoute() {
        List<String> previousRoute = route;
        List<GeoPoint> previousDisplay = displayedRoute;
        route = Collections.emptyList();
        displayedRoute = Collections.emptyList();
        savedRouteBlocked = false;
        if (isShowingSavedRoute()) {
            displayedRoute = savedRoute;
            savedRouteBlocked = live && SavedRoute.isInterrupted(savedRoute, hazards);
            if (!live) show(R.string.saved_route_status_unavailable);
            else show(savedRouteBlocked ? R.string.saved_route_interrupted : R.string.saved_route_clear);
        } else if (graph == null || graph.edges.isEmpty()) {
            show(R.string.map_loading);
        } else if (selectionMessage != 0 && destination == null) {
            show(selectionMessage);
        } else if (start == null) {
            show(R.string.map_select_start);
        } else if (destination == null) {
            show(R.string.map_select_destination);
        } else if (!live) {
            show(R.string.map_route_unavailable);
        } else {
            for (CampusEdge edge : graph.edges) {
                CampusNode from = graph.nodes.get(edge.getFromNodeId());
                CampusNode to = graph.nodes.get(edge.getToNodeId());
                edge.setBlocked(hazards.stream().anyMatch(hazard -> blocks(hazard, edge, from, to)));
            }
            CampusRouter.PathResult result = router.findShortestPath(start.getId(), destination.getId());
            route = result.getPathNodeIds();
            if (result.isPathFound()) {
                if (route.equals(previousRoute)) {
                    displayedRoute = previousDisplay;
                } else {
                    List<GeoPoint> points = new ArrayList<>(route.size());
                    for (String id : route) {
                        CampusNode node = graph.nodes.get(id);
                        points.add(new GeoPoint(node.getLatitude(), node.getLongitude()));
                    }
                    displayedRoute = points;
                }
                routeStatus.accept(getResources().getString(R.string.map_route_distance,
                        Math.round(result.getTotalDistanceMeters())));
            } else {
                show(R.string.map_no_route);
            }
        }
        if (followingGps && gpsPosition != null) centerGps();
        else if (frameRoute && displayedRoute != previousDisplay && !displayedRoute.isEmpty()) fitWalkingRoute();
        invalidate();
    }

    List<GeoPoint> navigableRoute() {
        return live && !savedRouteBlocked && displayedRoute.size() >= 2
                ? displayedRoute : Collections.emptyList();
    }

    void setGpsTracking(boolean enabled) {
        trackingGps = enabled;
        if (enabled) followGps();
        else {
            followingGps = false;
            clearGpsPosition();
        }
    }

    void followGps() {
        followingGps = true;
        frameRoute = false;
        if (gpsPosition != null) {
            zoom = Math.max(3.2f, zoom);
            centerGps();
            invalidate();
        }
    }

    void setGpsPosition(GeoPoint position, float accuracy) {
        boolean firstFix = gpsPosition == null;
        gpsPosition = position;
        gpsAccuracy = accuracy;
        if (followingGps) {
            if (firstFix) zoom = Math.max(3.2f, zoom);
            centerGps();
        }
        invalidate();
    }

    void clearGpsPosition() {
        gpsPosition = null;
        invalidate();
    }

    private void centerGps() {
        double scale = scale();
        offsetX += getWidth() / 2f - x(gpsPosition.getLongitude(), scale);
        offsetY += getHeight() / 2f - y(gpsPosition.getLatitude(), scale);
        constrainPan();
    }

    private void fitWalkingRoute() {
        if (!hasMap() || getWidth() <= 0 || getHeight() <= 0) return;
        double south = Double.POSITIVE_INFINITY;
        double north = Double.NEGATIVE_INFINITY;
        double west = Double.POSITIVE_INFINITY;
        double east = Double.NEGATIVE_INFINITY;
        for (GeoPoint point : displayedRoute) {
            south = Math.min(south, point.getLatitude());
            north = Math.max(north, point.getLatitude());
            west = Math.min(west, point.getLongitude());
            east = Math.max(east, point.getLongitude());
        }
        float padding = Math.min(64 * density(), Math.min(getWidth(), getHeight()) / 5f);
        double fitWidth = (getWidth() - 2 * padding) / Math.max(0.00001, (east - west) * CAMPUS_LONGITUDE_SCALE);
        double fitHeight = (getHeight() - 2 * padding) / Math.max(0.00001, north - south);
        double campusScale = scale() / zoom;
        zoom = (float) Math.max(1, Math.min(MAX_ZOOM, Math.min(fitWidth, fitHeight) / campusScale));
        offsetX = 0;
        offsetY = 0;
        double fittedScale = scale();
        offsetX = getWidth() / 2f - x((east + west) / 2, fittedScale);
        offsetY = getHeight() / 2f - y((north + south) / 2, fittedScale);
        constrainPan();
    }

    private boolean blocks(HazardReport hazard, CampusEdge edge, CampusNode from, CampusNode to) {
        if ("Haze".equals(hazard.getType()) || from == null || to == null) return false;
        if (edge.getEdgeId().equals(hazard.getEdgeId())) return true;
        return SavedRoute.intersects(from.getLatitude(), from.getLongitude(),
                to.getLatitude(), to.getLongitude(), hazard);
    }

    private void show(int message) {
        routeStatus.accept(getResources().getText(message));
    }

    private double scale() {
        double width = Math.max(maxLon - minLon, 0.00001) * CAMPUS_LONGITUDE_SCALE;
        double height = Math.max(maxLat - minLat, 0.00001);
        double padding = 32 * getResources().getDisplayMetrics().density;
        return zoom * Math.max(1, Math.min((getWidth() - padding) / width, (getHeight() - padding) / height));
    }

    private float x(double lon, double scale) {
        return (float) (getWidth() / 2d + offsetX + (lon - (minLon + maxLon) / 2) * scale * CAMPUS_LONGITUDE_SCALE);
    }

    private float y(double lat, double scale) {
        return (float) (getHeight() / 2d + offsetY - (lat - (minLat + maxLat) / 2) * scale);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        canvas.drawColor(Color.rgb(243, 242, 238));
        placeLabels.clear();
        labeledPlaces.clear();
        visibleMarkers.clear();
        if (!hasMap()) return;
        double scale = scale();
        if (basemap == null) {
            for (CampusEdge edge : graph.edges) {
                drawEdge(canvas, graph.nodes.get(edge.getFromNodeId()), graph.nodes.get(edge.getToNodeId()),
                        scale, Color.rgb(119, 137, 159), 1.5f);
            }
        } else {
            basemap.draw(canvas, paint, x(basemap.originLon, scale), y(basemap.originLat, scale),
                    (float) (scale / CampusBasemap.UNITS_PER_DEGREE), density(), zoom);
        }
        if (historicalHazards == null) {
            drawFloodAreas(canvas, scale);
            drawGpsAccuracy(canvas, scale);
            if (displayedRoute.size() > 1) drawWalkingRoute(canvas, scale);
        }
        if (basemap != null) drawPlaces(canvas, scale);
        if (reportPoint != null) {
            float px = x(reportPoint.getLongitude(), scale);
            float py = y(reportPoint.getLatitude(), scale);
            paint.setColor(Color.WHITE);
            canvas.drawCircle(px, py, 11 * density(), paint);
            paint.setColor(Color.rgb(175, 35, 44));
            canvas.drawCircle(px, py, 8 * density(), paint);
        }

        if (historicalHazards != null) {
            paint.setColor(Color.argb(55, 200, 63, 37));
            for (HazardReport incident : historicalHazards) {
                canvas.drawCircle(x(incident.getLongitude(), scale), y(incident.getLatitude(), scale),
                        18, paint);
            }
            return;
        }

        if (!displayedRoute.isEmpty()) {
            GeoPoint first = displayedRoute.get(0);
            GeoPoint last = displayedRoute.get(displayedRoute.size() - 1);
            drawRoutePin(canvas, x(first.getLongitude(), scale), y(first.getLatitude(), scale), true);
            drawRoutePin(canvas, x(last.getLongitude(), scale), y(last.getLatitude(), scale), false);
        } else {
            if (start != null) drawRoutePin(canvas, x(start.getLongitude(), scale), y(start.getLatitude(), scale), true);
            if (destination != null) {
                drawRoutePin(canvas, x(destination.getLongitude(), scale), y(destination.getLatitude(), scale), false);
            }
        }
        for (HazardReport report : hazardMarkers) {
            float px = x(report.getLongitude(), scale);
            float py = y(report.getLatitude(), scale);
            if (!inView(px, py)) continue;
            float radius = ("Flood".equals(report.getType()) ? 2.5f : 5f) * density();
            paint.setColor(Color.WHITE);
            canvas.drawCircle(px, py, radius + density(), paint);
            paint.setColor(Color.rgb(175, 35, 44));
            canvas.drawCircle(px, py, radius, paint);
        }
        if (gpsPosition != null) {
            float px = x(gpsPosition.getLongitude(), scale);
            float py = y(gpsPosition.getLatitude(), scale);
            paint.setColor(Color.WHITE);
            canvas.drawCircle(px, py, 10 * density(), paint);
            paint.setColor(Color.rgb(0, 113, 206));
            canvas.drawCircle(px, py, 7 * density(), paint);
        }
    }

    private void drawGpsAccuracy(Canvas canvas, double scale) {
        if (gpsPosition == null || !Float.isFinite(gpsAccuracy)) return;
        float radius = (float) (gpsAccuracy * scale / DEGREE_METERS);
        paint.setColor(Color.argb(44, 0, 113, 206));
        canvas.drawCircle(x(gpsPosition.getLongitude(), scale), y(gpsPosition.getLatitude(), scale), radius, paint);
    }

    private void drawWalkingRoute(Canvas canvas, double scale) {
        routePath.rewind();
        GeoPoint first = displayedRoute.get(0);
        routePath.moveTo(x(first.getLongitude(), scale), y(first.getLatitude(), scale));
        for (int i = 1; i < displayedRoute.size(); i++) {
            GeoPoint point = displayedRoute.get(i);
            routePath.lineTo(x(point.getLongitude(), scale), y(point.getLatitude(), scale));
        }
        float dp = density();
        routePaint.setStyle(Paint.Style.STROKE);
        routePaint.setColor(Color.WHITE);
        routePaint.setStrokeWidth(11 * dp);
        canvas.drawPath(routePath, routePaint);
        routePaint.setColor(ROUTE_COLOR);
        routePaint.setStrokeWidth(7 * dp);
        canvas.drawPath(routePath, routePaint);

        routeMeasure.setPath(routePath, false);
        float length = routeMeasure.getLength();
        routePaint.setColor(Color.WHITE);
        routePaint.setStrokeWidth(1.5f * dp);
        float spacing = Math.max(72 * dp, length / 20);
        for (float distance = Math.min(length / 2, spacing * .75f); distance > 14 * dp
                && distance < length - 14 * dp; distance += spacing) {
            if (!routeMeasure.getPosTan(distance, arrowPosition, arrowTangent)
                    || !inView(arrowPosition[0], arrowPosition[1])) continue;
            float tx = arrowTangent[0] * 2.5f * dp;
            float ty = arrowTangent[1] * 2.5f * dp;
            float px = arrowPosition[0];
            float py = arrowPosition[1];
            directionArrow.rewind();
            directionArrow.moveTo(px - tx - ty, py - ty + tx);
            directionArrow.lineTo(px + tx, py + ty);
            directionArrow.lineTo(px - tx + ty, py - ty - tx);
            canvas.drawPath(directionArrow, routePaint);
        }
        routePaint.setStyle(Paint.Style.FILL);
    }

    private void drawRoutePin(Canvas canvas, float px, float py, boolean startPin) {
        if (!inView(px, py)) return;
        float dp = density();
        int color = startPin ? START_COLOR : DESTINATION_COLOR;
        String label = startPin ? startLabel : finishLabel;
        routePaint.setTextSize(11 * dp);
        float half = routePaint.measureText(label) / 2 + 7 * dp;
        float height = 19 * dp;
        float centerX = Math.max(half + dp, Math.min(getWidth() - half - dp, px));
        float preferredTop = startPin ? py - height - 10 * dp : py + 10 * dp;
        float top = Math.max(dp, Math.min(getHeight() - height - dp, preferredTop));
        routePaint.setColor(Color.WHITE);
        routePaint.setStrokeWidth(4 * dp);
        canvas.drawLine(px, py, centerX, top + height / 2, routePaint);
        canvas.drawCircle(px, py, 7 * dp, routePaint);
        canvas.drawRoundRect(centerX - half - dp, top - dp, centerX + half + dp,
                top + height + dp, 6 * dp, 6 * dp, routePaint);
        routePaint.setColor(color);
        routePaint.setStrokeWidth(2 * dp);
        canvas.drawLine(px, py, centerX, top + height / 2, routePaint);
        canvas.drawCircle(px, py, 5 * dp, routePaint);
        canvas.drawRoundRect(centerX - half, top, centerX + half, top + height, 5 * dp, 5 * dp, routePaint);
        routePaint.setColor(Color.WHITE);
        canvas.drawText(label, centerX, top + height / 2 - (routePaint.ascent() + routePaint.descent()) / 2,
                routePaint);
    }

    private void drawFloodAreas(Canvas canvas, double scale) {
        for (HazardReport report : hazardMarkers) {
            if ("Flood".equals(report.getType())) {
                drawFloodArea(canvas, report.getLatitude(), report.getLongitude(), scale,
                        "Reported".equals(report.getStatus()));
            }
        }
    }

    private void drawFloodArea(Canvas canvas, double latitude, double longitude, double scale, boolean pending) {
        float cx = x(longitude, scale);
        float cy = y(latitude, scale);
        float radius = (float) (SavedRoute.HAZARD_DISTANCE_METERS * scale / DEGREE_METERS);
        paint.setColor(Color.argb(pending ? 47 : 82, 197, 37, 50));
        canvas.drawCircle(cx, cy, radius, paint);
        paint.setColor(Color.rgb(175, 35, 44));
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.5f * density());
        if (pending) paint.setPathEffect(pendingFloodOutline);
        canvas.drawCircle(cx, cy, radius, paint);
        paint.setPathEffect(null);
        paint.setStyle(Paint.Style.FILL);
    }

    private void drawPlaces(Canvas canvas, double scale) {
        float dp = density();
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        paint.setTextSize(11 * dp);
        if (displayedRoute.isEmpty()) {
            if (startPlace != null) visibleMarkers.add(startPlace);
            if (destinationPlace != null) visibleMarkers.add(destinationPlace);
        }
        drawPlaceMarkers(canvas, basemap.gates, scale, dp);
        drawPlaceMarkers(canvas, basemap.colleges, scale, dp);
        drawPlaceMarkers(canvas, basemap.faculties, scale, dp);
        paint.setTypeface(android.graphics.Typeface.DEFAULT);
        paint.setColor(Color.rgb(47, 62, 83));
        paint.setTextSize(11 * dp);
        for (CampusBasemap.Place place : basemap.landmarks) {
            float px = x(place.longitude, scale);
            float py = y(place.latitude, scale);
            if (!inView(px, py)) continue;
            float half = paint.measureText(place.name) / 2;
            RectF label = new RectF(px - half - 2 * dp, py - 10 * dp, px + half + 2 * dp, py + 3 * dp);
            if (placeLabels.stream().noneMatch(occupied -> RectF.intersects(occupied, label))) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(2.5f * dp);
                paint.setColor(Color.rgb(248, 249, 241));
                canvas.drawText(place.name, px, py, paint);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(Color.rgb(47, 62, 83));
                canvas.drawText(place.name, px, py, paint);
            }
        }
    }

    private void drawPlaceMarkers(Canvas canvas, List<CampusBasemap.Place> places, double scale, float dp) {
        for (CampusBasemap.Place place : places) {
            if (place != startPlace && place != destinationPlace) drawPlaceMarker(canvas, place, scale, dp);
        }
    }

    private void drawPlaceMarker(Canvas canvas, CampusBasemap.Place place, double scale, float dp) {
        float px = x(place.longitude, scale);
        float py = y(place.latitude, scale);
        if (!inView(px, py)) return;
        visibleMarkers.add(place);
        int color = Color.rgb(20, 42, 82);
        if (place.kind == CampusBasemap.PlaceKind.FACULTY) color = Color.rgb(96, 56, 137);
        if (place.kind == CampusBasemap.PlaceKind.GATE) color = Color.rgb(119, 74, 16);
        if (place == startPlace) color = Color.rgb(151, 93, 22);
        if (place == destinationPlace) color = Color.rgb(33, 79, 173);
        paint.setColor(color);
        canvas.drawCircle(px, py, 3 * dp, paint);
        float half = paint.measureText(place.code) / 2 + 5 * dp;
        float height = 17 * dp;
        RectF label = new RectF();
        float[] dx = {0, half + 6 * dp, -half - 6 * dp, 0, half + 6 * dp, -half - 6 * dp};
        float[] dy = {-height - 5 * dp, -height / 2, -height / 2, 5 * dp, -height - 5 * dp, -height - 5 * dp};
        for (int index = 0; index < dx.length; index++) {
            float cx = Math.max(half + dp, Math.min(getWidth() - half - dp, px + dx[index]));
            float top = Math.max(dp, Math.min(getHeight() - height - dp, py + dy[index]));
            label.set(cx - half, top, cx + half, top + height);
            if (placeLabels.stream().anyMatch(occupied -> RectF.intersects(occupied, label))) continue;
            canvas.drawLine(px, py, label.centerX(), label.centerY(), paint);
            canvas.drawRoundRect(label, 5 * dp, 5 * dp, paint);
            paint.setColor(Color.WHITE);
            canvas.drawText(place.code, label.centerX(), label.centerY() - (paint.ascent() + paint.descent()) / 2, paint);
            placeLabels.add(label);
            labeledPlaces.add(place);
            return;
        }
    }

    private boolean inView(float px, float py) {
        return px >= 0 && py >= 0 && px <= getWidth() && py <= getHeight();
    }

    private float density() {
        return getResources().getDisplayMetrics().density;
    }

    private void drawEdge(Canvas canvas, CampusNode from, CampusNode to, double scale, int color, float width) {
        if (from == null || to == null) return;
        paint.setColor(color);
        paint.setStrokeWidth(width);
        canvas.drawLine(x(from.getLongitude(), scale), y(from.getLatitude(), scale),
                x(to.getLongitude(), scale), y(to.getLatitude(), scale), paint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (historicalHazards != null) return false;
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) multiTouch = false;
        if (event.getPointerCount() > 1) multiTouch = true;
        pinch.onTouchEvent(event);
        gestures.onTouchEvent(event);
        return true;
    }

    private void selectNearestRoad(float touchX, float touchY) {
        if (graph == null || graph.edges.isEmpty()) return;
        double scale = scale();
        CampusNode closest = null;
        double distance = Double.POSITIVE_INFINITY;
        for (CampusEdge edge : graph.edges) {
            CampusNode node = graph.nodes.get(edge.getFromNodeId());
            if (node == null) continue;
            double candidate = Math.hypot(x(node.getLongitude(), scale) - touchX,
                    y(node.getLatitude(), scale) - touchY);
            if (candidate < distance) {
                distance = candidate;
                closest = node;
            }
        }
        if (closest != null && distance <= 32 * getResources().getDisplayMetrics().density) {
            select(closest, null);
        }
    }

    @Override
    public boolean performClick() {
        super.performClick();
        return true;
    }
}

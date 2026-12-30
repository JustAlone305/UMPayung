package com.um.payung.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

final class CampusBasemap {
    static final float UNITS_PER_DEGREE = 100_000;
    final double originLat;
    final double originLon;
    final double minLat;
    final double minLon;
    final double maxLat;
    final double maxLon;
    final List<Place> colleges;
    final List<Place> faculties;
    final List<Place> gates;
    final List<Place> landmarks;
    private final Path campus;
    private final Path green;
    private final Path water;
    private final Path buildings;
    private final Path roads;
    private final Path mainRoads;
    private final Path footpaths;

    enum PlaceKind { COLLEGE, FACULTY, GATE, LANDMARK }

    static final class Place {
        final PlaceKind kind;
        final String code;
        final String name;
        final double latitude;
        final double longitude;

        Place(JSONObject source) throws JSONException {
            code = source.getString("code");
            name = source.getString("name");
            switch (source.optString("kind")) {
                case "faculty": kind = PlaceKind.FACULTY; break;
                case "gate": kind = PlaceKind.GATE; break;
                default: kind = code.isEmpty() ? PlaceKind.LANDMARK : PlaceKind.COLLEGE;
            }
            latitude = source.getDouble("lat");
            longitude = source.getDouble("lon");
        }

        boolean isOffCampus() {
            return "KK13".equals(code);
        }
    }

    static CampusBasemap load(Context context) throws IOException, JSONException {
        try (InputStream input = context.getAssets().open("um_campus_basemap.json");
             ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) bytes.write(buffer, 0, count);
            return new CampusBasemap(new JSONObject(new String(bytes.toByteArray(), StandardCharsets.UTF_8)));
        }
    }

    private CampusBasemap(JSONObject data) throws JSONException {
        JSONArray origin = data.getJSONArray("origin");
        originLat = origin.getDouble(0);
        originLon = origin.getDouble(1);
        JSONArray bounds = data.getJSONArray("bounds");
        minLat = bounds.getDouble(0);
        minLon = bounds.getDouble(1);
        maxLat = bounds.getDouble(2);
        maxLon = bounds.getDouble(3);
        JSONObject layers = data.getJSONObject("layers");
        campus = readPath(layers.getJSONArray("campus"), true);
        green = readPath(layers.getJSONArray("green"), true);
        water = readPath(layers.getJSONArray("water"), true);
        buildings = readPath(layers.getJSONArray("building"), true);
        roads = readPath(layers.getJSONArray("localRoad"), false);
        mainRoads = readPath(layers.getJSONArray("mainRoad"), false);
        footpaths = readPath(layers.getJSONArray("path"), false);
        List<Place> collegePins = new ArrayList<>();
        List<Place> facultyPins = new ArrayList<>();
        List<Place> gatePins = new ArrayList<>();
        List<Place> otherLabels = new ArrayList<>();
        JSONArray places = data.getJSONArray("places");
        for (int index = 0; index < places.length(); index++) {
            Place place = new Place(places.getJSONObject(index));
            switch (place.kind) {
                case COLLEGE: collegePins.add(place); break;
                case FACULTY: facultyPins.add(place); break;
                case GATE: gatePins.add(place); break;
                case LANDMARK: otherLabels.add(place); break;
            }
        }
        colleges = Collections.unmodifiableList(collegePins);
        faculties = Collections.unmodifiableList(facultyPins);
        gates = Collections.unmodifiableList(gatePins);
        landmarks = Collections.unmodifiableList(otherLabels);
    }

    private static Path readPath(JSONArray lines, boolean closed) throws JSONException {
        Path path = new Path();
        for (int lineIndex = 0; lineIndex < lines.length(); lineIndex++) {
            JSONArray line = lines.getJSONArray(lineIndex);
            path.moveTo((float) line.getDouble(0), (float) line.getDouble(1));
            for (int index = 2; index < line.length(); index += 2) {
                path.lineTo((float) line.getDouble(index), (float) line.getDouble(index + 1));
            }
            if (closed) path.close();
        }
        return path;
    }

    void draw(Canvas canvas, Paint paint, float originX, float originY,
              float unitSize, float density, float zoom) {
        canvas.save();
        canvas.translate(originX, originY);
        canvas.scale(unitSize, unitSize);
        fill(canvas, paint, campus, Color.rgb(234, 239, 247));
        fill(canvas, paint, green, Color.rgb(211, 220, 232));
        fill(canvas, paint, water, Color.rgb(163, 211, 228));
        fill(canvas, paint, buildings, Color.rgb(216, 209, 199));
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeCap(Paint.Cap.ROUND);
        float screen = density / unitSize;
        stroke(canvas, paint, roads, Color.rgb(211, 207, 197), screen * 2.2f);
        stroke(canvas, paint, roads, Color.WHITE, screen * 1.45f);
        stroke(canvas, paint, mainRoads, Color.rgb(191, 173, 143), screen * 3.6f);
        stroke(canvas, paint, mainRoads, Color.rgb(255, 241, 211), screen * 2.6f);
        if (zoom >= 1.5f) stroke(canvas, paint, footpaths, Color.rgb(131, 145, 162), screen * 0.8f);
        if (zoom >= 1.2f) stroke(canvas, paint, campus, Color.rgb(139, 157, 181), screen * 0.8f);
        canvas.restore();
        paint.setStyle(Paint.Style.FILL);
    }

    private static void fill(Canvas canvas, Paint paint, Path path, int color) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        canvas.drawPath(path, paint);
    }

    private static void stroke(Canvas canvas, Paint paint, Path path, int color, float width) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(width);
        paint.setColor(color);
        canvas.drawPath(path, paint);
    }
}

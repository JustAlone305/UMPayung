
package com.um.payung.network;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.um.payung.models.WeatherAlert;

import java.io.IOException;
import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * Fetches MET Malaysia weather warnings and Malaysia DOE APIMS air quality.
 *
 * All network methods perform blocking calls.
 * Call them from a background thread, never the main thread.
 */
public class WeatherApiClient {

    // Universiti Malaya coordinates
    public static final double UM_LAT = 3.1209;
    public static final double UM_LNG = 101.6538;

    // Missing air quality reading
    public static final int AQI_UNAVAILABLE = -1;

    // MET Malaysia weather warning API
    private static final String WARNING_URL =
            "https://api.data.gov.my/weather/warning/?limit=30";

    // Malaysia DOE MyEQMS / APIMS API
    private static final String APIMS_BASE_URL =
            "https://eqms.doe.gov.my/api3/publicportalapims/";

    private static final String NEAREST_STATION_URL =
            APIMS_BASE_URL + "getstationidbylonglat";

    private static final String CURRENT_API_URL =
            APIMS_BASE_URL + "currentapicurrentlocation";

    private final OkHttpClient client = new OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build();

    // ---------------------- Generic GET ----------------------

    private String get(String url) throws IOException {

        Request req = new Request.Builder()
                .url(url)
                .header("User-Agent", "UMPayung/1.0")
                .header("Accept", "application/json")
                .build();

        try (Response res = client.newCall(req).execute()) {

            if (!res.isSuccessful() || res.body() == null) {
                throw new IOException("HTTP " + res.code());
            }

            return res.body().string();
        }
    }

    // ------------------- MET weather warnings -------------------

    /**
     * Returns active weather warnings mentioning
     * Kuala Lumpur or Selangor.
     */
    public List<WeatherAlert> fetchWeatherWarnings() throws IOException {

        JsonElement root = JsonParser.parseString(get(WARNING_URL));

        JsonArray arr = root.isJsonArray()
                ? root.getAsJsonArray()
                : new JsonArray();

        List<WeatherAlert> result = new ArrayList<>();

        long now = System.currentTimeMillis();

        for (JsonElement el : arr) {

            if (!el.isJsonObject()) continue;

            JsonObject o = el.getAsJsonObject();

            String title = firstNonEmpty(
                    str(o, "warning_issue", "title_en"),
                    str(o, "heading_en"),
                    str(o, "warning_issue", "title_bm"),
                    str(o, "heading_bm")
            );

            String message = firstNonEmpty(
                    str(o, "text_en"),
                    str(o, "text_bm")
            );

            long issued = parseTime(
                    str(o, "warning_issue", "issued")
            );

            long validTo = parseTime(
                    str(o, "valid_to")
            );

            String titleLower = title.toLowerCase(Locale.ROOT);

            String lower = (title + " " + message)
                    .toLowerCase(Locale.ROOT);

            // Skip "No Advisory"
            if (titleLower.contains("no advisory")
                    || titleLower.contains("tiada nasihat")) {
                continue;
            }

            // Skip expired warnings
            if (validTo > 0 && validTo < now) {
                continue;
            }

            // Skip marine warnings
            if (titleLower.contains("rough seas")
                    || titleLower.contains("laut bergelora")) {
                continue;
            }

            // Keep relevant locations only
            boolean relevant =
                    lower.contains("kuala lumpur")
                            || lower.contains("selangor")
                            || lower.contains("wilayah persekutuan");

            if (!relevant) continue;

            WeatherAlert a = new WeatherAlert();

            a.setId("met-" + issued + "-"
                    + Math.abs(title.hashCode()));

            if (lower.contains("thunderstorm")
                    || lower.contains("ribut petir")) {

                a.setType("STORM");

            } else if (lower.contains("rain")
                    || lower.contains("hujan")) {

                a.setType("RAIN");

            } else {

                a.setType("OTHER");
            }

            a.setTitle(title);
            a.setMessage(message);

            a.setSeverity(
                    lower.contains("danger")
                            || lower.contains("bahaya")
                            ? "HIGH"
                            : "MEDIUM"
            );

            a.setApiValue(AQI_UNAVAILABLE);
            a.setSource("MET");

            a.setIssuedAt(issued > 0 ? issued : now);
            a.setExpiresAt(validTo);

            result.add(a);
        }

        return result;
    }

    // ------------------- Air quality (DOE APIMS) -------------------

    /**
     * Fetches the nearest APIMS monitoring station to UM
     * and retrieves its latest Malaysian Air Pollutant Index.
     * <p>
     * Missing readings return AQI_UNAVAILABLE (-1).
     * Network failures throw IOException.
     */
    public WeatherAlert fetchAirQuality() throws IOException {

        long now = System.currentTimeMillis();

        String stationId;

        try {

            // Step 1: Find nearest APIMS station
            String nearestUrl = NEAREST_STATION_URL
                    + "?latitude=" + UM_LAT
                    + "&longitude=" + UM_LNG;

            JsonObject nearestRoot =
                    JsonParser.parseString(get(nearestUrl))
                            .getAsJsonObject();

            JsonArray stations = getDataArray(nearestRoot);

            if (stations.size() == 0) {
                return createUnavailableAlert(now);
            }

            JsonObject station = stations.get(0).getAsJsonObject();

            stationId = getString(station, "STATION_ID");

            if (stationId.isEmpty()) {
                return createUnavailableAlert(now);
            }

        } catch (RuntimeException e) {

            // Invalid JSON or missing station information
            return createUnavailableAlert(now);
        }

        try {

            // Step 2: Get current APIMS reading
            String encodedStationId =
                    URLEncoder.encode(stationId, "UTF-8");

            String readingUrl = CURRENT_API_URL
                    + "?stationid=" + encodedStationId;

            JsonObject readingRoot =
                    JsonParser.parseString(get(readingUrl))
                            .getAsJsonObject();

            JsonArray readings = getDataArray(readingRoot);

            if (readings.size() == 0) {
                return createUnavailableAlert(now);
            }

            JsonObject reading = readings.get(0).getAsJsonObject();

            // Step 3: Extract Malaysian API reading
            int api = getInteger(reading, "API");

            if (api == AQI_UNAVAILABLE) {
                return createUnavailableAlert(now);
            }

            // Step 4: Create WeatherAlert
            WeatherAlert alert = new WeatherAlert();

            alert.setId("apims-" + stationId + "-" + now);
            alert.setType("HAZE");
            alert.setApiValue(api);
            alert.setSource("DOE APIMS");
            alert.setIssuedAt(now);
            alert.setExpiresAt(now + 60 * 60 * 1000L);

            String location = getString(
                    reading, "PLACE"
            );

            if (location.isEmpty()) {
                location = stationId;
            }

            // Step 5: Classify using Malaysia DOE API categories
            if (api <= 50) {

                alert.setSeverity("LOW");
                alert.setTitle("Air quality: Good");
                alert.setMessage(
                        "API: " + api + ". Air quality is good."
                );

            } else if (api <= 100) {

                alert.setSeverity("MEDIUM");
                alert.setTitle("Air quality: Moderate");
                alert.setMessage(
                        "API: " + api
                                + ". Air quality is moderate."
                );

            } else if (api <= 200) {

                alert.setSeverity("HIGH");
                alert.setTitle("Air quality: Unhealthy");
                alert.setMessage(
                        "API: " + api
                                + ". Reduce prolonged outdoor activities."
                );

            } else if (api <= 300) {

                alert.setSeverity("HIGH");
                alert.setTitle("Air quality: Very Unhealthy");
                alert.setMessage(
                        "API: " + api
                                + ". Avoid prolonged outdoor activities."
                );

            } else {

                alert.setSeverity("HIGH");
                alert.setTitle("Air quality: Hazardous");
                alert.setMessage(
                        "API: " + api
                                + ". Follow official health advisories."
                );
            }

            alert.setMessage(
                    alert.getMessage() + " Monitoring station: " + location
            );

            return alert;

        } catch (RuntimeException e) {

            // Invalid or missing API reading
            return createUnavailableAlert(now);
        }
    }

    // ------------------- Unavailable reading -------------------

    private WeatherAlert createUnavailableAlert(long now) {

        WeatherAlert alert = new WeatherAlert();

        alert.setId("apims-unavailable-" + now);
        alert.setType("HAZE");
        alert.setApiValue(AQI_UNAVAILABLE);
        alert.setSource("DOE APIMS");
        alert.setIssuedAt(now);
        alert.setExpiresAt(now + 60 * 60 * 1000L);

        alert.setSeverity("UNKNOWN");
        alert.setTitle("Air quality unavailable");
        alert.setMessage(
                "DOE APIMS air quality data is currently unavailable."
        );

        return alert;
    }

    // ------------------- Availability checks -------------------

    /**
     * True if the reading contains real data.
     */
    public static boolean isAvailable(WeatherAlert a) {

        return a != null
                && a.getApiValue() != AQI_UNAVAILABLE;
    }

    /**
     * True when API exceeds 100.
     */
    public static boolean isHazeAdvisory(WeatherAlert a) {

        return a != null
                && "HAZE".equals(a.getType())
                && isAvailable(a)
                && a.getApiValue() > 100;
    }

    // ------------------- JSON helpers -------------------

    private static JsonArray getDataArray(JsonObject root) {

        JsonElement data = root.get("data");

        if (data != null && data.isJsonArray()) {
            return data.getAsJsonArray();
        }

        return new JsonArray();
    }

    private static String getString(JsonObject object, String key) {

        if (object == null || !object.has(key)) {
            return "";
        }

        JsonElement value = object.get(key);

        if (value == null || value.isJsonNull()) {
            return "";
        }

        return value.getAsString();
    }

    /**
     * Returns -1 when API is missing or invalid.
     */
    private static int getInteger(JsonObject object, String key) {

        try {

            if (object == null || !object.has(key)) {
                return AQI_UNAVAILABLE;
            }

            JsonElement value = object.get(key);

            if (value == null || value.isJsonNull()) {
                return AQI_UNAVAILABLE;
            }

            int result = value.getAsInt();

            if (result < 0) {
                return AQI_UNAVAILABLE;
            }

            return result;

        } catch (RuntimeException e) {

            return AQI_UNAVAILABLE;
        }
    }

    private static String str(JsonObject o, String... path) {

        JsonElement cur = o;

        for (String key : path) {

            if (cur == null
                    || !cur.isJsonObject()
                    || !cur.getAsJsonObject().has(key)) {

                return "";
            }

            cur = cur.getAsJsonObject().get(key);
        }

        return (cur == null
                || cur.isJsonNull()
                || !cur.isJsonPrimitive())
                ? ""
                : cur.getAsString();
    }

    private static String firstNonEmpty(String... values) {

        for (String v : values) {

            if (v != null && !v.isEmpty()) {
                return v;
            }
        }

        return "";
    }

    // ------------------- Date helper -------------------

    /**
     * Parses Malaysia local time.
     * Returns 0 if parsing fails.
     */
    private static long parseTime(String s) {

        if (s == null || s.length() < 19) {
            return 0;
        }

        try {

            SimpleDateFormat f = new SimpleDateFormat(
                    "yyyy-MM-dd'T'HH:mm:ss",
                    Locale.US
            );

            f.setTimeZone(
                    TimeZone.getTimeZone("Asia/Kuala_Lumpur")
            );

            Date d = f.parse(s.substring(0, 19));

            return d != null ? d.getTime() : 0;

        } catch (Exception e) {

            return 0;
        }
    }
}
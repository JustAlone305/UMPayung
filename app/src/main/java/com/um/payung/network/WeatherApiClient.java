package com.um.payung.network;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.um.payung.models.WeatherAlert;

import java.io.IOException;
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

public class WeatherApiClient {

    public static final double UM_LAT = 3.1209;
    public static final double UM_LNG = 101.6538;

    private static final String WARNING_URL =
            "https://api.data.gov.my/weather/warning/?limit=30";

    private static final String AIR_URL =
            "https://air-quality-api.open-meteo.com/v1/air-quality?latitude=" + UM_LAT
                    + "&longitude=" + UM_LNG
                    + "&current=us_aqi,pm2_5,pm10&timezone=auto";

    private final OkHttpClient client = new OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build();


    private String get(String url) throws IOException {
        Request req = new Request.Builder()
                .url(url)
                .header("User-Agent", "UMPayung/1.0")
                .build();
        try (Response res = client.newCall(req).execute()) {
            if (!res.isSuccessful() || res.body() == null) {
                throw new IOException("HTTP " + res.code() + " for " + url);
            }
            return res.body().string();
        }
    }


    public List<WeatherAlert> fetchWeatherWarnings() throws IOException {
        JsonElement root = JsonParser.parseString(get(WARNING_URL));
        JsonArray arr = root.isJsonArray() ? root.getAsJsonArray() : new JsonArray();

        List<WeatherAlert> result = new ArrayList<>();
        long now = System.currentTimeMillis();

        for (JsonElement el : arr) {
            if (!el.isJsonObject()) continue;
            JsonObject o = el.getAsJsonObject();

            String title = firstNonEmpty(
                    str(o, "warning_issue", "title_en"),
                    str(o, "heading_en"),
                    str(o, "warning_issue", "title_bm"),
                    str(o, "heading_bm"));
            String message = firstNonEmpty(str(o, "text_en"), str(o, "text_bm"));
            long issued = parseTime(str(o, "warning_issue", "issued"));
            long validTo = parseTime(str(o, "valid_to"));

            String titleLower = title.toLowerCase(Locale.ROOT);
            String lower = (title + " " + message).toLowerCase(Locale.ROOT);

            if (titleLower.contains("no advisory") || titleLower.contains("tiada nasihat")) continue;

            if (validTo > 0 && validTo < now) continue;

            if (titleLower.contains("rough seas") || titleLower.contains("laut bergelora")) continue;

            boolean relevant = lower.contains("kuala lumpur")
                    || lower.contains("selangor")
                    || lower.contains("wilayah persekutuan");
            if (!relevant) continue;

            WeatherAlert a = new WeatherAlert();
            a.setId("met-" + issued + "-" + Math.abs(title.hashCode()));
            if (lower.contains("thunderstorm") || lower.contains("ribut petir")) {
                a.setType("STORM");
            } else if (lower.contains("rain") || lower.contains("hujan")) {
                a.setType("RAIN");
            } else {
                a.setType("OTHER");
            }
            a.setTitle(title);
            a.setMessage(message);
            a.setSeverity(lower.contains("danger") || lower.contains("bahaya") ? "HIGH" : "MEDIUM");
            a.setApiValue(0);
            a.setSource("MET");
            a.setIssuedAt(issued > 0 ? issued : now);
            a.setExpiresAt(validTo);
            result.add(a);
        }
        return result;
    }


    public WeatherAlert fetchAirQuality() throws IOException {
        JsonObject root = JsonParser.parseString(get(AIR_URL)).getAsJsonObject();
        JsonObject cur = root.getAsJsonObject("current");

        int aqi = 0;
        if (cur != null && cur.has("us_aqi") && !cur.get("us_aqi").isJsonNull()) {
            aqi = cur.get("us_aqi").getAsInt();
        }

        long now = System.currentTimeMillis();
        WeatherAlert a = new WeatherAlert();
        a.setId("haze-" + now);
        a.setType("HAZE");
        a.setApiValue(aqi);
        a.setSource("Open-Meteo");
        a.setIssuedAt(now);
        a.setExpiresAt(now + 60 * 60 * 1000L);
        a.setSeverity(aqi > 200 ? "HIGH" : (aqi > 100 ? "MEDIUM" : "LOW"));
        a.setTitle("Air quality index: " + aqi);
        a.setMessage(aqi > 100
                ? "Unhealthy air. Wear an N95 mask outdoors and limit outdoor activity."
                : "Air quality is acceptable.");
        return a;
    }

    public static boolean isHazeAdvisory(WeatherAlert a) {
        return a != null && "HAZE".equals(a.getType()) && a.getApiValue() > 100;
    }


    private static String str(JsonObject o, String... path) {
        JsonElement cur = o;
        for (String key : path) {
            if (cur == null || !cur.isJsonObject() || !cur.getAsJsonObject().has(key)) return "";
            cur = cur.getAsJsonObject().get(key);
        }
        return (cur == null || cur.isJsonNull() || !cur.isJsonPrimitive()) ? "" : cur.getAsString();
    }

    private static String firstNonEmpty(String... values) {
        for (String v : values) {
            if (v != null && !v.isEmpty()) return v;
        }
        return "";
    }

    private static long parseTime(String s) {
        if (s == null || s.length() < 19) return 0;
        try {
            SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US);
            f.setTimeZone(TimeZone.getTimeZone("Asia/Kuala_Lumpur"));
            Date d = f.parse(s.substring(0, 19));
            return d != null ? d.getTime() : 0;
        } catch (Exception e) {
            return 0;
        }
    }
}

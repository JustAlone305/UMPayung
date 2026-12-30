package com.um.payung.ui;

import android.content.Context;

import com.um.payung.R;
import com.um.payung.models.HazardReport;

import java.text.DateFormat;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

final class CampusHazardLookup {
    static final int NEARBY_METERS = 150;
    private static final double LATITUDE_DEGREE_METERS = 111_195;
    private static final Pattern FLOOD = words("flood(?:s|ed|ing|water)?|banjir|洪水|水灾|积水|淹水");
    private static final Pattern TREE = words("fallen tree(?:s)?|tree(?:s)? (?:fell|fallen|down)|pokok tumbang|倒树|树倒|树木倒塌");
    private static final Pattern DRAIN = words("(?:blocked|clogged) drain(?:s)?|longkang tersumbat|排水沟堵塞|水沟堵塞");
    private static final Pattern HAZE = words("haze|jerebu|烟霾|雾霾");
    private static final Pattern GENERIC = words("hazard(?:s)?|incidents?|bahaya|险情");
    private static final Pattern ADVICE = words("what (?:should|can|do) (?:i|we) do|how (?:should|can|do) (?:i|we)|"
            + "how to|should (?:i|we)|can (?:i|we) (?:walk|drive|cross|go|enter)|"
            + "apa (?:yang perlu|patut|perlu) saya|apa nak buat|macam mana|如何|怎么办|应不应该");
    private static final Pattern NOW = words("right now|currently|now|at the moment|at present|today|sekarang|masa ini|现在|目前|今天");
    private static final Pattern STATUS = words("any|reported|reports?|verified|ada|laporan|disahkan|有没有|是否|已核实|报告");
    private static final Pattern FUTURE = words("tomorrow|will|forecast|esok|明天|预测");
    private static final Pattern STARTS_AS_STATUS = Pattern.compile("^(?:is|are|has|have|ada|adakah|masih)(?:\\s|$)");
    private static final Pattern CAMPUS = words("campus|umpayung|um payung|universiti malaya|kampus|马大|校园");
    private static final Pattern COLLEGE = Pattern.compile("(?<![a-z0-9])kk\\s*([0-9]{1,2})(?![a-z0-9])");

    private CampusHazardLookup() {}

    static final class Question {
        final String text;
        final String type;
        final boolean live;
        final boolean floodAdvice;

        Question(String text, String type, boolean live, boolean floodAdvice) {
            this.text = text;
            this.type = type;
            this.live = live;
            this.floodAdvice = floodAdvice;
        }
    }

    static Question parse(String message) {
        String text = normalize(message);
        String type = null;
        if (FLOOD.matcher(text).find()) type = "Flood";
        else if (TREE.matcher(text).find()) type = "Fallen_tree";
        else if (DRAIN.matcher(text).find()) type = "Blocked_drain";
        else if (HAZE.matcher(text).find()) type = "Haze";

        boolean advice = ADVICE.matcher(text).find();
        boolean startsAsStatus = STARTS_AS_STATUS.matcher(text).find();
        boolean knownHazard = type != null || GENERIC.matcher(text).find();
        boolean explicitCurrent = NOW.matcher(text).find();
        boolean live = knownHazard && (!FUTURE.matcher(text).find() || explicitCurrent)
                && (advice ? startsAsStatus : explicitCurrent || startsAsStatus || STATUS.matcher(text).find()
                || text.endsWith("?") || text.endsWith("？"));
        return new Question(text, type, live, advice && "Flood".equals(type));
    }

    static List<CampusBasemap.Place> places(Question question, CampusBasemap map) {
        List<CampusBasemap.Place> found = new ArrayList<>();
        for (List<CampusBasemap.Place> group : List.of(map.colleges, map.faculties, map.gates, map.landmarks)) {
            for (CampusBasemap.Place place : group) {
                String code = normalize(place.code);
                if (!code.isEmpty() && code.startsWith("kk")) code = "kk\\s*" + code.substring(2);
                else code = Pattern.quote(code);
                if ((!place.code.isEmpty() && words(code).matcher(question.text).find())
                        || words(Pattern.quote(normalize(place.name))).matcher(question.text).find()) {
                    found.add(place);
                }
            }
        }
        return found;
    }

    static boolean asksForCampus(Question question) {
        return CAMPUS.matcher(question.text).find() && !COLLEGE.matcher(question.text).find();
    }

    static List<HazardReport> matching(Question question, CampusBasemap.Place place, List<HazardReport> reports) {
        List<HazardReport> matches = new ArrayList<>();
        for (HazardReport report : reports) {
            if (!("Verified".equals(report.getStatus()) || "Dispatched".equals(report.getStatus()))) continue;
            if (question.type != null && !question.type.equals(report.getType())) continue;
            if (place == null || distanceMeters(place, report) <= NEARBY_METERS) matches.add(report);
        }
        return matches;
    }

    static String answer(Context context, Question question, CampusBasemap.Place place,
                         List<HazardReport> reports, Date checkedAt) {
        List<HazardReport> matches = matching(question, place, reports);
        String hazard = question.type == null ? context.getString(R.string.chat_live_any_hazard)
                : FrontendPanels.hazardTypeLabel(context, question.type);
        String scope = context.getString(R.string.chat_live_campus_scope);
        if (place != null) {
            String label = place.code.isEmpty() ? place.name
                    : context.getString(R.string.map_place_label, place.code, place.name);
            scope = context.getString(R.string.chat_live_nearby_scope, NEARBY_METERS, label);
        }
        String time = DateFormat.getTimeInstance(DateFormat.SHORT).format(checkedAt);
        String answer = context.getString(R.string.chat_live_result, hazard, scope, matches.size(), time);
        if (matches.isEmpty()) return answer + "\n\n" + context.getString(R.string.chat_live_no_confirmation);
        long lastUpdate = 0L;
        for (HazardReport report : matches) {
            lastUpdate = Math.max(lastUpdate, Math.max(report.getTimestamp(), report.getUpdatedAt()));
        }
        if (lastUpdate > 0L && lastUpdate <= checkedAt.getTime()) {
            String updated = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(new Date(lastUpdate));
            answer += "\n" + context.getString(R.string.chat_live_last_update, updated);
        }
        return answer + "\n\n" + context.getString(R.string.chat_live_reported_condition);
    }

    private static double distanceMeters(CampusBasemap.Place place, HazardReport report) {
        double dx = (report.getLongitude() - place.longitude) * Math.cos(Math.toRadians(place.latitude));
        return Math.hypot(dx, report.getLatitude() - place.latitude) * LATITUDE_DEGREE_METERS;
    }

    private static Pattern words(String pattern) {
        return Pattern.compile("(?<![a-z0-9])(?:" + pattern + ")(?![a-z0-9])");
    }

    private static String normalize(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT)
                .replace('\u2019', '\'').replaceAll("[\\p{Z}\\s]+", " ").trim();
    }
}

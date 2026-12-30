package com.um.payung.ui;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.Lifecycle;
import androidx.navigation.fragment.NavHostFragment;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.Blob;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.um.payung.HazardStore;
import com.google.firebase.firestore.GeoPoint;
import com.google.firebase.firestore.Source;
import com.um.payung.R;
import com.um.payung.SavedRoute;
import com.um.payung.UmAccount;
import com.um.payung.models.HazardReport;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.function.Consumer;

final class FrontendPanels {
    private static final int MAP_PHOTO_MAX_PIXELS = 1024;
    private static final String ROUTE_POINTS = "loadedSavedRoutePoints";
    private static final String ROUTE_OWNER = "loadedSavedRouteOwner";

    private FrontendPanels() {}

    static void openSavedRoute(Fragment fragment, View view, FirebaseUser user,
                               Consumer<List<GeoPoint>> showRoute, Runnable planRoute) {
        if (!UmAccount.isVerified(user)) {
            showMessage(fragment, R.string.saved_route_title, R.string.account_required);
            return;
        }
        AlertDialog loading = new AlertDialog.Builder(fragment.requireContext())
                .setTitle(R.string.saved_route_title).setMessage(R.string.saved_route_loading)
                .setNegativeButton(android.R.string.cancel, null).show();
        SavedRoute.reference(FirebaseFirestore.getInstance(), user.getUid()).get().addOnCompleteListener(result -> {
            if (!loading.isShowing()) return;
            loading.dismiss();
            FirebaseUser current = FirebaseAuth.getInstance().getCurrentUser();
            if (fragment.getView() != view || !UmAccount.isVerified(current)
                    || !user.getUid().equals(current.getUid()) || !fragment.getViewLifecycleOwner()
                    .getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.STARTED)) return;
            if (!result.isSuccessful()) {
                showMessage(fragment, R.string.saved_route_title, R.string.saved_route_load_error);
                return;
            }
            DocumentSnapshot document = result.getResult();
            List<GeoPoint> points = SavedRoute.readPoints(document);
            if (!points.isEmpty()) {
                showRoute.accept(points);
            } else if (document.exists() || document.getMetadata().isFromCache()) {
                showMessage(fragment, R.string.saved_route_title, R.string.saved_route_load_error);
            } else {
                new AlertDialog.Builder(fragment.requireContext()).setTitle(R.string.saved_route_title)
                        .setMessage(R.string.saved_route_empty)
                        .setPositiveButton(R.string.saved_route_plan, (dialog, which) -> planRoute.run())
                        .setNegativeButton(android.R.string.cancel, null).show();
            }
        });
    }

    static Bundle savedRouteArguments(String owner, List<GeoPoint> points) {
        double[] coordinates = new double[points.size() * 2];
        for (int i = 0; i < points.size(); i++) {
            coordinates[2 * i] = points.get(i).getLatitude();
            coordinates[2 * i + 1] = points.get(i).getLongitude();
        }
        Bundle args = new Bundle();
        args.putBoolean(SavedRoute.OPEN_ON_MAP, true);
        args.putString(ROUTE_OWNER, owner);
        args.putDoubleArray(ROUTE_POINTS, coordinates);
        return args;
    }

    static List<GeoPoint> savedRoutePoints(Bundle args, String owner) {
        if (!owner.equals(args.getString(ROUTE_OWNER))) return Collections.emptyList();
        double[] coordinates = args.getDoubleArray(ROUTE_POINTS);
        if (coordinates == null || coordinates.length < 4 || coordinates.length % 2 != 0) {
            return Collections.emptyList();
        }
        List<GeoPoint> points = new ArrayList<>(coordinates.length / 2);
        for (int i = 0; i < coordinates.length; i += 2) {
            points.add(new GeoPoint(coordinates[i], coordinates[i + 1]));
        }
        return points;
    }

    static void showSavedPlaces(Fragment fragment, View view, FirebaseUser user) {
        showSavedPlaces(fragment, view, user, nodeId -> {
            Bundle args = new Bundle();
            args.putString("savedCampusNode", nodeId);
            NavHostFragment.findNavController(fragment).navigate(R.id.navigation_home, args);
        }, () -> {
            Bundle args = new Bundle();
            args.putBoolean("chooseCampusPlace", true);
            NavHostFragment.findNavController(fragment).navigate(R.id.navigation_home, args);
        });
    }

    static void showSavedPlaces(Fragment fragment, View view, FirebaseUser user,
                                Consumer<String> open, Runnable add) {
        if (!UmAccount.isVerified(user)) return;
        FirebaseFirestore.getInstance().collection("users").document(user.getUid()).collection("savedPlaces")
                .orderBy("name").get().addOnCompleteListener(result -> {
                    if (fragment.getView() != view) return;
                    AlertDialog.Builder panel = new AlertDialog.Builder(fragment.requireContext())
                            .setTitle(R.string.saved_places)
                            .setPositiveButton(R.string.payung_add_place, (dialog, which) -> add.run())
                            .setNegativeButton(android.R.string.cancel, null);
                    if (!result.isSuccessful() || result.getResult() == null) {
                        panel.setMessage(R.string.place_error);
                    } else if (result.getResult().isEmpty()) {
                        panel.setMessage(R.string.no_places);
                    } else {
                        List<DocumentSnapshot> documents = result.getResult().getDocuments();
                        CharSequence[] labels = documents.stream().map(document -> document.getString("name"))
                                .toArray(CharSequence[]::new);
                        panel.setItems(labels, (dialog, which) -> {
                            DocumentSnapshot place = documents.get(which);
                            new AlertDialog.Builder(fragment.requireContext()).setTitle(labels[which])
                                    .setPositiveButton(R.string.payung_view_map,
                                            (detail, action) -> open.accept(place.getId()))
                                    .setNeutralButton(R.string.place_delete, (detail, action) ->
                                            confirmPlaceDeletion(fragment, view, user, open, add, place))
                                    .setNegativeButton(android.R.string.cancel, null).show();
                        });
                    }
                    panel.show();
                });
    }

    private static void confirmPlaceDeletion(Fragment fragment, View view, FirebaseUser user,
                                             Consumer<String> open, Runnable add, DocumentSnapshot place) {
        new AlertDialog.Builder(fragment.requireContext()).setTitle(R.string.place_delete)
                .setMessage(fragment.getString(R.string.place_delete_question, place.getString("name")))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.place_delete, (dialog, which) -> place.getReference().delete()
                        .addOnCompleteListener(result -> {
                            if (fragment.getView() != view) return;
                            Toast.makeText(view.getContext(), result.isSuccessful()
                                    ? R.string.place_deleted : R.string.place_error, Toast.LENGTH_SHORT).show();
                            showSavedPlaces(fragment, view, user, open, add);
                        })).show();
    }

    static void showReports(Fragment fragment, View view, FirebaseUser user) {
        if (!UmAccount.isVerified(user)) {
            new AlertDialog.Builder(fragment.requireContext()).setTitle(R.string.payung_my_reports)
                    .setMessage(R.string.account_required).setPositiveButton(android.R.string.ok, null).show();
            return;
        }
        new HazardStore(FirebaseFirestore.getInstance()).reportsByUser(user.getUid())
                .get().addOnCompleteListener(result -> {
                    if (fragment.getView() != view) return;
                    if (!result.isSuccessful() || result.getResult() == null) {
                        showMessage(fragment, R.string.payung_my_reports, R.string.report_load_failed);
                        return;
                    }
                    List<HazardReport> reports = result.getResult().toObjects(HazardReport.class);
                    reports.sort(Comparator.comparingLong(HazardReport::getTimestamp).reversed());
                    if (reports.isEmpty()) {
                        showMessage(fragment, R.string.payung_my_reports, R.string.report_empty);
                        return;
                    }
                    List<String> rows = new ArrayList<>();
                    for (HazardReport report : reports) {
                        rows.add(hazardLabel(fragment, report) + " · " + reportStatus(fragment, report));
                    }
                    new AlertDialog.Builder(fragment.requireContext()).setTitle(R.string.payung_my_reports)
                            .setItems(rows.toArray(new String[0]), (dialog, which) -> showReport(fragment, reports.get(which)))
                            .setNegativeButton(android.R.string.cancel, null).show();
                });
    }

    private static String reportStatus(Fragment fragment, HazardReport report) {
        return "Rejected".equals(report.getStatus()) ? fragment.getString(R.string.report_rejected) : report.getStatus();
    }

    private static void showReport(Fragment fragment, HazardReport report) {
        String created = DateFormat.getDateTimeInstance().format(new Date(report.getTimestamp()));
        String updated = DateFormat.getDateTimeInstance().format(new Date(report.getUpdatedAt()));
        String details = (report.getDescription() == null || report.getDescription().isEmpty() ? ""
                : report.getDescription() + "\n\n")
                + fragment.getString(R.string.payung_report_created, created) + "\n"
                + fragment.getString(R.string.payung_report_current, reportStatus(fragment, report), updated);
        LinearLayout content = new LinearLayout(fragment.requireContext());
        content.setOrientation(LinearLayout.VERTICAL);
        int inset = Math.round(20 * content.getResources().getDisplayMetrics().density);
        content.setPadding(inset, inset / 2, inset, inset);
        TextView title = new TextView(fragment.requireContext());
        title.setTextAppearance(R.style.PayungHeroTitle);
        title.setBackgroundResource(R.drawable.payung_hero);
        title.setPadding(inset, inset, inset, inset);
        title.setText(hazardLabel(fragment, report));
        content.addView(title);
        TextView progress = new TextView(fragment.requireContext());
        progress.setTextAppearance(R.style.PayungBody);
        progress.setTextColor(ContextCompat.getColor(fragment.requireContext(), R.color.payung_ink));
        progress.setText(details);
        progress.setPadding(0, inset, 0, 0);
        content.addView(progress);
        ScrollView scroll = new ScrollView(fragment.requireContext());
        scroll.addView(content);
        new AlertDialog.Builder(fragment.requireContext()).setTitle(R.string.payung_report_status)
                .setView(scroll)
                .setPositiveButton(R.string.payung_view_map, (dialog, which) -> {
                    Bundle args = new Bundle();
                    args.putDouble("reportLatitude", report.getLatitude());
                    args.putDouble("reportLongitude", report.getLongitude());
                    NavHostFragment.findNavController(fragment).navigate(R.id.navigation_home, args);
                }).setNegativeButton(android.R.string.cancel, null).show();
    }

    static void showMapHazards(Fragment fragment, List<HazardReport> reports) {
        if (reports.size() == 1) {
            showMapHazard(fragment, reports.get(0));
            return;
        }
        String[] labels = reports.stream().map(report -> hazardLabel(fragment, report)
                + " · " + fragment.getString(mapHazardStatus(report))).toArray(String[]::new);
        new AlertDialog.Builder(fragment.requireContext()).setTitle(R.string.map_nearby_hazards)
                .setItems(labels, (dialog, index) -> showMapHazard(fragment, reports.get(index)))
                .setNegativeButton(android.R.string.cancel, null).show();
    }

    private static void showMapHazard(Fragment fragment, HazardReport report) {
        String details = fragment.getString(mapHazardStatus(report));
        int severity;
        switch (String.valueOf(report.getSeverity())) {
            case "Low": severity = 0; break;
            case "Medium": severity = 1; break;
            case "High": severity = 2; break;
            default: severity = -1;
        }
        if (severity >= 0) {
            String label = fragment.getResources().getStringArray(R.array.hazard_severities)[severity];
            details += "\n" + fragment.getString(R.string.map_hazard_severity, label);
        }
        AlertDialog.Builder panel = new AlertDialog.Builder(fragment.requireContext())
                .setTitle(hazardLabel(fragment, report)).setPositiveButton(android.R.string.ok, null);
        String reportId = report.getId();
        // Pending area projections can show a location, but do not include an attachment.
        if (reportId == null || reportId.contains("/")
                || !("hazardPhotos/" + reportId).equals(report.getPhotoUrl())) {
            panel.setMessage(details).show();
            return;
        }

        LinearLayout content = new LinearLayout(fragment.requireContext());
        content.setOrientation(LinearLayout.VERTICAL);
        int inset = Math.round(24 * content.getResources().getDisplayMetrics().density);
        content.setPadding(inset, inset / 2, inset, inset / 2);
        TextView summary = new TextView(fragment.requireContext());
        summary.setTextAppearance(R.style.PayungBody);
        summary.setText(details);
        content.addView(summary);

        TextView photoStatus = new TextView(fragment.requireContext());
        photoStatus.setTextAppearance(R.style.PayungBody);
        photoStatus.setText(R.string.map_hazard_photo_loading);
        photoStatus.setPadding(0, inset / 2, 0, 0);
        photoStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        content.addView(photoStatus);

        ImageView photo = new ImageView(fragment.requireContext());
        photo.setId(R.id.map_hazard_photo);
        photo.setAdjustViewBounds(true);
        photo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        photo.setMaxHeight(content.getResources().getDisplayMetrics().heightPixels / 2);
        photo.setContentDescription(fragment.getString(R.string.report_photo_preview));
        photo.setVisibility(View.GONE);
        LinearLayout.LayoutParams photoSize = new LinearLayout.LayoutParams(-1, -2);
        photoSize.topMargin = inset / 2;
        content.addView(photo, photoSize);

        ScrollView scroll = new ScrollView(fragment.requireContext());
        scroll.addView(content);
        AlertDialog dialog = panel.setView(scroll).show();
        loadMapPhoto(reportId, dialog, photo, photoStatus);
    }

    private static void loadMapPhoto(String reportId, AlertDialog dialog, ImageView photo, TextView status) {
        FirebaseFirestore.getInstance().collection("hazardPhotos").document(reportId).get(Source.SERVER)
                .addOnCompleteListener(result -> {
                    if (!dialog.isShowing()) return;
                    Blob jpeg = result.isSuccessful() ? result.getResult().getBlob("jpeg") : null;
                    if (jpeg == null) {
                        status.setText(R.string.map_hazard_photo_unavailable);
                        return;
                    }
                    new Thread(() -> {
                        Bitmap bitmap = decodeMapPhoto(jpeg.toBytes());
                        status.post(() -> {
                            if (!dialog.isShowing()) {
                                if (bitmap != null) bitmap.recycle();
                                return;
                            }
                            if (bitmap == null) {
                                status.setText(R.string.map_hazard_photo_unavailable);
                                return;
                            }
                            photo.setImageBitmap(bitmap);
                            photo.setVisibility(View.VISIBLE);
                            status.setVisibility(View.GONE);
                        });
                    }, "map-hazard-photo").start();
                });
    }

    private static Bitmap decodeMapPhoto(byte[] jpeg) {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, options);
        int maxDimension = Math.max(options.outWidth, options.outHeight);
        if (maxDimension <= 0) return null;
        options.inJustDecodeBounds = false;
        options.inSampleSize = 1;
        while (maxDimension / options.inSampleSize > MAP_PHOTO_MAX_PIXELS) options.inSampleSize *= 2;
        return BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, options);
    }

    private static int mapHazardStatus(HazardReport report) {
        switch (String.valueOf(report.getStatus())) {
            case "Verified": return R.string.map_hazard_verified;
            case "Dispatched": return R.string.payung_dispatched;
            default: return R.string.map_hazard_waiting;
        }
    }

    static String hazardLabel(Fragment fragment, HazardReport report) {
        return hazardLabel(fragment.requireContext(), report);
    }

    static String hazardLabel(android.content.Context context, HazardReport report) {
        return hazardTypeLabel(context, report.getType());
    }

    static String hazardTypeLabel(android.content.Context context, String type) {
        String[] labels = context.getResources().getStringArray(R.array.hazard_types);
        switch (String.valueOf(type)) {
            case "Flood": return labels[0];
            case "Fallen_tree": return labels[1];
            case "Blocked_drain": return labels[2];
            case "Haze": return labels[3];
            default: return context.getString(R.string.payung_report_title);
        }
    }

    private static void showMessage(Fragment fragment, int title, int body) {
        new AlertDialog.Builder(fragment.requireContext()).setTitle(title).setMessage(body)
                .setPositiveButton(android.R.string.ok, null).show();
    }
}

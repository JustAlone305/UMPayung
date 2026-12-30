package com.um.payung.ui;

import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import com.google.android.material.button.MaterialButton;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.Blob;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.ListenerRegistration;
import com.um.payung.R;
import com.um.payung.HazardStore;
import com.um.payung.CampusGraphParser;
import com.um.payung.UmAccount;
import com.um.payung.models.HazardReport;

import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

public class AdminActivity extends AppCompatActivity {
    private ListenerRegistration incidents;
    private TextView status;
    private LinearLayout queue;
    private FirebaseFirestore db;
    private List<HazardReport> activeReports = Collections.emptyList();
    private String filter;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_admin);
        status = findViewById(R.id.admin_status);
        queue = findViewById(R.id.admin_queue);
        findViewById(R.id.admin_hotspots).setOnClickListener(button -> loadHotspots());
        findViewById(R.id.admin_active).setOnClickListener(button -> setFilter(null));
        findViewById(R.id.admin_review).setOnClickListener(button -> setFilter("Reported"));
        findViewById(R.id.admin_dispatched).setOnClickListener(button -> setFilter("Dispatched"));
    }

    @Override
    protected void onStart() {
        super.onStart();
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (!UmAccount.isDispatcherView(this, user)) {
            finish();
            return;
        }
        user.getIdToken(false).addOnSuccessListener(this, token -> {
            if (!Boolean.TRUE.equals(token.getClaims().get("dispatcher"))
                    || FirebaseAuth.getInstance().getCurrentUser() != user) {
                finish();
                return;
            }
            if (!getLifecycle().getCurrentState().isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) return;
            db = FirebaseFirestore.getInstance();
            incidents = db.collection("hazardReports")
                    .whereIn("status", Arrays.asList("Reported", "Verified", "Dispatched"))
                    .addSnapshotListener(this, (snapshot, error) -> {
                        if (error != null || snapshot == null) {
                            status.setText(R.string.admin_load_failed);
                            return;
                        }
                        List<HazardReport> reports = snapshot.toObjects(HazardReport.class);
                        reports.sort(Comparator.comparingInt(AdminActivity::severityRank).reversed()
                                .thenComparing(Comparator.comparingInt(HazardReport::getReportCount).reversed())
                                .thenComparingLong(HazardReport::getTimestamp));
                        activeReports = reports;
                        renderQueue();
                    });
        }).addOnFailureListener(this, error -> status.setText(R.string.admin_load_failed));
    }

    private static int severityRank(HazardReport report) {
        if ("High".equals(report.getSeverity())) return 3;
        if ("Medium".equals(report.getSeverity())) return 2;
        return 1;
    }

    private void setFilter(String next) {
        filter = next;
        int active = next == null ? R.id.admin_active
                : "Reported".equals(next) ? R.id.admin_review : R.id.admin_dispatched;
        for (int id : new int[]{R.id.admin_active, R.id.admin_review, R.id.admin_dispatched}) {
            MaterialButton button = findViewById(id);
            button.setSelected(id == active);
            button.setBackgroundTintList(ContextCompat.getColorStateList(this,
                    id == active ? R.color.payung_primary_container : R.color.payung_surface));
        }
        renderQueue();
    }

    private void renderQueue() {
        queue.removeAllViews();
        for (HazardReport report : activeReports) {
            if (filter == null || filter.equals(report.getStatus())) showReport(report);
        }
        status.setText(queue.getChildCount() == 0 ? getString(R.string.admin_empty) : "");
    }

    private void loadHotspots() {
        if (db == null) return;
        View button = findViewById(R.id.admin_hotspots);
        CampusMapView map = findViewById(R.id.admin_hotspot_map);
        if (map.getVisibility() == View.VISIBLE) {
            map.setVisibility(View.GONE);
            return;
        }
        button.setEnabled(false);
        db.collection("hazardReports").whereEqualTo("status", "Cleared").get()
                .addOnCompleteListener(this, result -> {
                    if (!result.isSuccessful() || result.getResult() == null) {
                        status.setText(R.string.admin_load_failed);
                        button.setEnabled(true);
                        return;
                    }
                    List<HazardReport> history = result.getResult().toObjects(HazardReport.class);
                    history.removeIf(report -> !"Flood".equals(report.getType())
                            && !"Fallen_tree".equals(report.getType()));
                    new Thread(() -> {
                        CampusGraphParser.GraphData graph = CampusGraphParser.loadUMGraph(getApplicationContext());
                        CampusBasemap basemap;
                        try {
                            basemap = CampusBasemap.load(getApplicationContext());
                        } catch (java.io.IOException | org.json.JSONException error) {
                            basemap = null;
                        }
                        CampusBasemap loaded = basemap;
                        runOnUiThread(() -> {
                            if (isDestroyed()) return;
                            map.setGraph(graph);
                            if (loaded != null) map.setBasemap(loaded);
                            map.showHotspots(history);
                            map.setVisibility(View.VISIBLE);
                            button.setEnabled(true);
                        });
                    }, "historical-campus-map").start();
                });
    }

    private void showReport(HazardReport report) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.payung_card);
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams row = new LinearLayout.LayoutParams(-1, -2);
        row.bottomMargin = dp(10);
        queue.addView(card, row);
        addText(card, FrontendPanels.hazardLabel(this, report), R.style.PayungSection);
        if (report.getDescription() != null && !report.getDescription().trim().isEmpty()) {
            addText(card, report.getDescription(), R.style.PayungBody);
        }
        addText(card, getString(R.string.payung_incident_summary, report.getSeverity(),
                report.getStatus(), report.getReportCount()), R.style.PayungLabel);
        card.setFocusable(true);
        card.setOnClickListener(view -> showIncidentDetails(report));
    }

    private void showIncidentDetails(HazardReport report) {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(20), dp(10), dp(20), dp(18));
        addText(content, FrontendPanels.hazardLabel(this, report), R.style.PayungTitle);
        addText(content, getString(R.string.payung_incident_summary, report.getSeverity(),
                report.getStatus(), report.getReportCount()), R.style.PayungLabel);
        addText(content, report.getDescription(), R.style.PayungBody);
        ImageView photo = new ImageView(this);
        photo.setVisibility(View.GONE);
        photo.setContentDescription(getString(R.string.report_photo_preview));
        content.addView(photo, new LinearLayout.LayoutParams(-1, dp(180)));

        Button inspect = new MaterialButton(this);
        inspect.setText(R.string.admin_view_photo);
        content.addView(inspect);
        TextView detailStatus = addText(content, "", R.style.PayungBody);
        inspect.setOnClickListener(button -> {
            inspect.setEnabled(false);
            db.collection("hazardPhotos").document(report.getId()).get().addOnCompleteListener(this, result -> {
                inspect.setEnabled(true);
                if (!result.isSuccessful() || result.getResult() == null) {
                    detailStatus.setText(R.string.admin_load_failed);
                    return;
                }
                Blob jpeg = result.getResult().getBlob("jpeg");
                if (jpeg != null) {
                    byte[] bytes = jpeg.toBytes();
                    photo.setImageBitmap(BitmapFactory.decodeByteArray(bytes, 0, bytes.length));
                    photo.setVisibility(View.VISIBLE);
                } else {
                    detailStatus.setText(R.string.admin_load_failed);
                }
            });
        });

        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.addView(content);
        AlertDialog.Builder dialog = new AlertDialog.Builder(this).setTitle(R.string.payung_incident_details)
                .setView(scroll).setNegativeButton(android.R.string.cancel, null);
        if ("Reported".equals(report.getStatus())) {
            dialog.setPositiveButton(R.string.admin_verify, (window, which) -> updateIncident(report, "Verified"));
            dialog.setNeutralButton(R.string.admin_reject, (window, which) -> confirmRejection(report));
        } else if ("Verified".equals(report.getStatus())) {
            dialog.setPositiveButton(R.string.admin_dispatch, (window, which) -> updateIncident(report, "Dispatched"));
            dialog.setNeutralButton(R.string.admin_clear, (window, which) -> updateIncident(report, "Cleared"));
        } else {
            dialog.setPositiveButton(R.string.admin_clear, (window, which) -> updateIncident(report, "Cleared"));
        }
        dialog.show();
    }

    private TextView addText(LinearLayout parent, String content, int appearance) {
        TextView text = new TextView(this);
        text.setTextAppearance(appearance);
        text.setText(content);
        text.setPadding(0, 0, 0, dp(5));
        parent.addView(text);
        return text;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void confirmRejection(HazardReport report) {
        new AlertDialog.Builder(this).setTitle(R.string.admin_reject_title)
                .setMessage(R.string.admin_reject_warning)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.admin_reject, (dialog, which) -> updateIncident(report, "Rejected"))
                .show();
    }

    private void updateIncident(HazardReport report, String next) {
        new HazardStore(db).updateStatus(report.getId(), next)
                .addOnCompleteListener(this, result -> {
                    if (!result.isSuccessful()) {
                        status.setText(R.string.admin_update_failed);
                    } else if ("Rejected".equals(next)) {
                        Toast.makeText(this, R.string.admin_rejected_result, Toast.LENGTH_SHORT).show();
                    }
                });
    }

    @Override
    protected void onStop() {
        if (incidents != null) {
            incidents.remove();
            incidents = null;
        }
        super.onStop();
    }
}

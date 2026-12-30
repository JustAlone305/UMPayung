package com.um.payung.ui;

import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.DialogFragment;

import com.google.firebase.firestore.GeoPoint;
import com.um.payung.R;

import org.json.JSONException;

import java.io.IOException;

public class ReportMapPicker extends DialogFragment {
    static final String RESULT = "reportMapPoint";
    static final String LATITUDE = "reportPointLatitude";
    static final String LONGITUDE = "reportPointLongitude";

    private GeoPoint point;

    static ReportMapPicker create(GeoPoint initial) {
        ReportMapPicker picker = new ReportMapPicker();
        if (initial != null) picker.setArguments(coordinates(initial));
        return picker;
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(Bundle savedInstanceState) {
        Bundle initial = savedInstanceState == null ? getArguments() : savedInstanceState;
        if (initial != null && initial.containsKey(LATITUDE)) {
            point = new GeoPoint(initial.getDouble(LATITUDE), initial.getDouble(LONGITUDE));
        }
        View content = getLayoutInflater().inflate(R.layout.dialog_report_map, null);
        CampusMapView map = content.findViewById(R.id.report_picker_map);
        TextView selection = content.findViewById(R.id.report_picker_selection);
        View frame = content.findViewById(R.id.report_picker_frame);
        frame.getLayoutParams().height = Math.min(frame.getLayoutParams().height,
                getResources().getDisplayMetrics().heightPixels / 2);
        content.findViewById(R.id.report_picker_attribution).setOnClickListener(view ->
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.openstreetmap.org/copyright"))));

        AlertDialog dialog = new AlertDialog.Builder(requireContext())
                .setTitle(R.string.report_choose_map)
                .setView(content)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.report_confirm_map_point, (ignored, which) -> {
                    if (point != null) getParentFragmentManager().setFragmentResult(RESULT, coordinates(point));
                }).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false));
        map.enableReportPointPicking(selected -> {
            point = selected;
            showSelection(dialog, selection);
        });
        Context context = requireContext().getApplicationContext();
        new Thread(() -> {
            try {
                CampusBasemap basemap = CampusBasemap.load(context);
                map.post(() -> {
                    if (getDialog() != dialog) return;
                    map.setBasemap(basemap);
                    if (point != null && map.showReportPoint(point)) showSelection(dialog, selection);
                });
            } catch (IOException | JSONException error) {
                Log.e("ReportMapPicker", "Could not load the campus basemap", error);
                map.post(() -> {
                    if (getDialog() != dialog) return;
                    frame.setVisibility(View.GONE);
                    selection.setVisibility(View.VISIBLE);
                    selection.setText(R.string.report_map_unavailable);
                });
            }
        }, "report-map-loader").start();
        return dialog;
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        if (point != null) outState.putAll(coordinates(point));
    }

    private void showSelection(AlertDialog dialog, TextView selection) {
        selection.setText(getString(R.string.report_map_location_selected, point.getLatitude(), point.getLongitude()));
        selection.setVisibility(View.VISIBLE);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
    }

    private static Bundle coordinates(GeoPoint point) {
        Bundle values = new Bundle();
        values.putDouble(LATITUDE, point.getLatitude());
        values.putDouble(LONGITUDE, point.getLongitude());
        return values;
    }
}

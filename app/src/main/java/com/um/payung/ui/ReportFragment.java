package com.um.payung.ui;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.content.ContentResolver;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;

import com.google.android.gms.location.CurrentLocationRequest;
import com.google.android.gms.location.LocationServices;
import com.google.android.gms.location.Priority;
import com.google.android.gms.tasks.CancellationTokenSource;
import com.google.common.util.concurrent.FutureCallback;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.GeoPoint;
import com.google.android.material.button.MaterialButton;
import com.um.payung.R;
import com.um.payung.HazardStore;
import com.um.payung.UmAccount;
import com.um.payung.ai.HazardClassifier;
import com.um.payung.models.HazardReport;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

public class ReportFragment extends Fragment {
    private static final String[] TYPES = {"Flood", "Fallen_tree", "Blocked_drain", "Haze"};
    private static final String[] SEVERITIES = {"Low", "Medium", "High"};
    private static final int[] TYPE_BUTTONS = {R.id.report_choice_flood, R.id.report_choice_tree,
            R.id.report_choice_drain, R.id.report_choice_haze};
    static final String OPEN_MAP_PICKER = "openReportMapPicker";
    private GeoPoint location;
    private boolean locationFromMap;
    private Uri photo;
    private int selectedType;
    private CancellationTokenSource locationRequest;
    private ListenableFuture<HazardClassifier.ClassificationResult> classification;

    private final ActivityResultLauncher<String> picker = registerForActivityResult(
            new ActivityResultContracts.GetContent(), result -> {
                if (result == null) return;
                photo = result;
                View view = getView();
                if (view != null) previewAndClassify(view, result);
            });

    private final ActivityResultLauncher<String[]> locationPermission = registerForActivityResult(
            new ActivityResultContracts.RequestMultiplePermissions(), result -> {
                if (Boolean.TRUE.equals(result.get(Manifest.permission.ACCESS_FINE_LOCATION))) {
                    findLocation();
                } else {
                    setLocationStatus(R.string.report_location_permission);
                }
            });

    public ReportFragment() {
        super(R.layout.fragment_report);
    }

    @Override
    public void onViewCreated(@NonNull View view, Bundle state) {
        Spinner severity = view.findViewById(R.id.report_severity);
        setChoices(severity, R.array.hazard_severities);
        if (state != null) {
            selectedType = state.getInt("selectedHazardType", 0);
            if (state.containsKey(ReportMapPicker.LATITUDE)) {
                location = new GeoPoint(state.getDouble(ReportMapPicker.LATITUDE), state.getDouble(ReportMapPicker.LONGITUDE));
                locationFromMap = state.getBoolean("locationFromMap");
            }
        }
        showLocationSelection();
        getChildFragmentManager().setFragmentResultListener(ReportMapPicker.RESULT, getViewLifecycleOwner(),
                (key, result) -> {
                    cancelLocationRequest();
                    location = new GeoPoint(result.getDouble(ReportMapPicker.LATITUDE), result.getDouble(ReportMapPicker.LONGITUDE));
                    locationFromMap = true;
                    showLocationSelection();
                });
        view.findViewById(R.id.report_choose_map).setOnClickListener(button -> openMapPicker(location));
        Bundle args = getArguments();
        if (args != null && args.getBoolean(OPEN_MAP_PICKER)) {
            args.remove(OPEN_MAP_PICKER);
            GeoPoint initial = args.containsKey(ReportMapPicker.LATITUDE)
                    ? new GeoPoint(args.getDouble(ReportMapPicker.LATITUDE), args.getDouble(ReportMapPicker.LONGITUDE))
                    : location;
            openMapPicker(initial);
        }
        String[] labels = getResources().getStringArray(R.array.hazard_types);
        for (int i = 0; i < TYPE_BUTTONS.length; i++) {
            int choice = i;
            MaterialButton button = view.findViewById(TYPE_BUTTONS[i]);
            button.setText(labels[i]);
            button.setOnClickListener(clicked -> selectHazardType(view, choice));
        }
        selectHazardType(view, selectedType);
        view.findViewById(R.id.report_photo).setOnClickListener(button -> picker.launch("image/*"));
        view.findViewById(R.id.report_location).setOnClickListener(button -> {
            if (ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.ACCESS_FINE_LOCATION)
                    == PackageManager.PERMISSION_GRANTED) {
                findLocation();
            } else {
                locationPermission.launch(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION});
            }
        });
        view.findViewById(R.id.report_submit).setOnClickListener(button -> submit(view));
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        view.findViewById(R.id.report_history_open).setOnClickListener(button ->
                FrontendPanels.showReports(this, view, FirebaseAuth.getInstance().getCurrentUser()));
        if (!UmAccount.isVerified(user)) {
            setStatus(R.string.account_required);
            view.findViewById(R.id.report_submit).setEnabled(false);
        }
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt("selectedHazardType", selectedType);
        if (location != null) {
            outState.putDouble(ReportMapPicker.LATITUDE, location.getLatitude());
            outState.putDouble(ReportMapPicker.LONGITUDE, location.getLongitude());
            outState.putBoolean("locationFromMap", locationFromMap);
        }
    }

    private void selectHazardType(View view, int index) {
        selectedType = index;
        for (int i = 0; i < TYPE_BUTTONS.length; i++) {
            MaterialButton button = view.findViewById(TYPE_BUTTONS[i]);
            boolean selected = i == index;
            button.setSelected(selected);
            button.setBackgroundTintList(ColorStateList.valueOf(ContextCompat.getColor(requireContext(),
                    selected ? R.color.payung_primary_container : R.color.payung_surface)));
            button.setStrokeColor(ColorStateList.valueOf(ContextCompat.getColor(requireContext(),
                    selected ? R.color.payung_primary : R.color.payung_border)));
        }
    }
    private void setChoices(Spinner spinner, int choices) {
        ArrayAdapter<CharSequence> adapter = ArrayAdapter.createFromResource(requireContext(), choices,
                android.R.layout.simple_spinner_item);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
    }

    private void previewAndClassify(View view, Uri source) {
        ContentResolver resolver = requireContext().getContentResolver();
        if (classification != null) classification.cancel(true);
        new Thread(() -> {
            byte[] jpeg;
            try {
                jpeg = compressPhoto(resolver, source);
            } catch (IOException | RuntimeException error) {
                view.post(() -> {
                    if (getView() == view && source.equals(photo)) {
                        photo = null;
                        setStatus(R.string.report_failed);
                    }
                });
                return;
            }
            Bitmap bitmap = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length);
            view.post(() -> {
                if (getView() != view || !source.equals(photo) || bitmap == null) return;
                ImageView preview = view.findViewById(R.id.report_preview);
                preview.setImageBitmap(bitmap);
                preview.setVisibility(View.VISIBLE);
                if (!UmAccount.isVerified(FirebaseAuth.getInstance().getCurrentUser())) return;
                try {
                    classification = new HazardClassifier().classifyImage(bitmap);
                } catch (RuntimeException unavailable) {
                    return;
                }
                Futures.addCallback(classification, new FutureCallback<HazardClassifier.ClassificationResult>() {
                    @Override
                    public void onSuccess(HazardClassifier.ClassificationResult result) {
                        if (getView() != view || !source.equals(photo) || result == null
                                || !view.findViewById(R.id.report_submit).isEnabled()) return;
                        int type = java.util.Arrays.asList("Flood", "Fallen Tree", "Blocked Drain")
                                .indexOf(result.getHazardType());
                        int severity = java.util.Arrays.asList(SEVERITIES).indexOf(result.getSeverity());
                        if (type < 0 || severity < 0) return;
                        String suggestion = getResources().getStringArray(R.array.hazard_types)[type]
                                + " · " + getResources().getStringArray(R.array.hazard_severities)[severity];
                        new AlertDialog.Builder(requireContext()).setTitle(R.string.report_ai_suggestion)
                                .setMessage(suggestion).setNegativeButton(android.R.string.cancel, null)
                                .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                                    selectHazardType(view, type);
                                    ((Spinner) view.findViewById(R.id.report_severity)).setSelection(severity);
                                }).show();
                    }

                    @Override
                    public void onFailure(@NonNull Throwable error) {
                        // The reporter can choose the hazard type and severity manually.
                    }
                }, ContextCompat.getMainExecutor(requireContext()));
            });
        }, "hazard-photo-preview").start();
    }

    private void openMapPicker(GeoPoint initial) {
        if (getChildFragmentManager().findFragmentByTag(ReportMapPicker.RESULT) != null) return;
        cancelLocationRequest();
        showLocationSelection();
        ReportMapPicker.create(initial).show(getChildFragmentManager(), ReportMapPicker.RESULT);
    }

    @SuppressLint("MissingPermission")
    private void findLocation() {
        View view = getView();
        if (view == null || locationRequest != null) return;
        CancellationTokenSource request = new CancellationTokenSource();
        locationRequest = request;
        view.findViewById(R.id.report_location).setEnabled(false);
        setLocationStatus(R.string.report_finding_location);
        CurrentLocationRequest options = new CurrentLocationRequest.Builder()
                .setPriority(Priority.PRIORITY_HIGH_ACCURACY)
                .setMaxUpdateAgeMillis(10_000)
                .setDurationMillis(15_000)
                .build();
        LocationServices.getFusedLocationProviderClient(requireContext())
                .getCurrentLocation(options, request.getToken())
                .addOnCompleteListener(result -> {
                    if (locationRequest != request || getView() != view) return;
                    locationRequest = null;
                    view.findViewById(R.id.report_location).setEnabled(true);
                    if (!result.isSuccessful() || result.getResult() == null) {
                        setLocationStatus(R.string.report_location_unavailable);
                        return;
                    }
                    location = new GeoPoint(result.getResult().getLatitude(), result.getResult().getLongitude());
                    locationFromMap = false;
                    showLocationSelection();
                });
    }

    private void cancelLocationRequest() {
        CancellationTokenSource request = locationRequest;
        locationRequest = null;
        if (request != null) request.cancel();
        View view = getView();
        if (view != null) view.findViewById(R.id.report_location).setEnabled(true);
    }

    private void showLocationSelection() {
        View view = getView();
        if (view == null) return;
        TextView status = view.findViewById(R.id.report_location_status);
        if (location == null) {
            status.setText(R.string.report_location_required);
        } else {
            status.setText(getString(locationFromMap ? R.string.report_map_location_selected
                    : R.string.report_current_location_selected, location.getLatitude(), location.getLongitude()));
        }
        setLocationStatus(0);
    }

    private void setLocationStatus(int message) {
        View view = getView();
        if (view == null) return;
        TextView feedback = view.findViewById(R.id.report_location_feedback);
        if (message != 0) feedback.setText(message);
        feedback.setVisibility(message == 0 ? View.GONE : View.VISIBLE);
    }

    private void submit(View view) {
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (!UmAccount.isVerified(user)) {
            setStatus(R.string.account_required);
            return;
        }
        if (location == null) {
            setStatus(R.string.report_location_required);
            return;
        }
        if (photo == null) {
            setStatus(R.string.report_photo_required);
            return;
        }

        EditText description = view.findViewById(R.id.report_description);
        Spinner severity = view.findViewById(R.id.report_severity);
        Button submit = view.findViewById(R.id.report_submit);
        FirebaseFirestore db = FirebaseFirestore.getInstance();
        HazardReport report = new HazardReport();
        report.setReporterId(user.getUid());
        report.setType(TYPES[selectedType]);
        report.setSeverity(SEVERITIES[severity.getSelectedItemPosition()]);
        report.setLatitude(location.getLatitude());
        report.setLongitude(location.getLongitude());
        report.setDescription(description.getText().toString().trim());

        submit.setEnabled(false);
        setStatus(R.string.report_uploading);
        Uri source = photo;
        ContentResolver resolver = requireContext().getContentResolver();
        new Thread(() -> {
            byte[] jpeg;
            try {
                jpeg = compressPhoto(resolver, source);
            } catch (IOException | RuntimeException error) {
                view.post(() -> {
                    if (getView() != view) return;
                    submit.setEnabled(true);
                    setStatus(R.string.report_failed);
                });
                return;
            }
            new HazardStore(db).submit(report, jpeg)
                    .addOnCompleteListener(result -> {
                        if (getView() != view) return;
                        submit.setEnabled(true);
                        if (result.isSuccessful()) {
                            photo = null;
                            location = null;
                            showLocationSelection();
                            description.setText("");
                            ImageView preview = view.findViewById(R.id.report_preview);
                            preview.setImageDrawable(null);
                            preview.setVisibility(View.GONE);
                        }
                        setStatus(result.isSuccessful() ? R.string.report_sent : R.string.report_failed);
                    });
        }, "hazard-photo-encoder").start();
    }

    private byte[] compressPhoto(ContentResolver resolver, Uri uri) throws IOException {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        try (InputStream stream = resolver.openInputStream(uri)) {
            BitmapFactory.decodeStream(stream, null, options);
        }
        options.inJustDecodeBounds = false;
        options.inSampleSize = 1;
        while (Math.max(options.outWidth, options.outHeight) / options.inSampleSize > 1024) {
            options.inSampleSize *= 2;
        }
        try (InputStream stream = resolver.openInputStream(uri)) {
            Bitmap bitmap = BitmapFactory.decodeStream(stream, null, options);
            if (bitmap == null) throw new IOException("Could not decode hazard photo");
            try {
                ByteArrayOutputStream jpeg = new ByteArrayOutputStream();
                for (int quality = 85; quality >= 25; quality -= 15) {
                    jpeg.reset();
                    if (bitmap.compress(Bitmap.CompressFormat.JPEG, quality, jpeg) && jpeg.size() <= 400000) {
                        return jpeg.toByteArray();
                    }
                }
            } finally {
                bitmap.recycle();
            }
            throw new IOException("Could not compress hazard photo");
        }
    }

    private void setStatus(int message) {
        View view = getView();
        if (view != null) ((TextView) view.findViewById(R.id.report_status)).setText(message);
    }

    @Override
    public void onDestroyView() {
        cancelLocationRequest();
        if (classification != null) classification.cancel(true);
        super.onDestroyView();
    }
}

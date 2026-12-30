package com.um.payung.ui;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.WindowManager;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import android.widget.EditText;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.Lifecycle;
import androidx.fragment.app.Fragment;
import androidx.navigation.fragment.NavHostFragment;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.CollectionReference;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.GeoPoint;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.MetadataChanges;
import com.google.android.material.snackbar.Snackbar;
import com.um.payung.CampusGraphParser;
import com.um.payung.HazardStore;
import com.um.payung.R;
import com.um.payung.SavedRoute;
import com.um.payung.UmAccount;
import com.um.payung.models.CampusNode;
import com.um.payung.models.HazardReport;

import org.json.JSONException;

import java.io.IOException;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class HomeFragment extends Fragment {
    private ListenerRegistration hazards;
    private ListenerRegistration pendingFloods;
    private ListenerRegistration ownReports;
    private boolean savingRoute;
    private ListenerRegistration environment;
    private WalkingNavigation navigation;
    private final ActivityResultLauncher<String[]> navigationPermission = registerForActivityResult(
            new ActivityResultContracts.RequestMultiplePermissions(), permissions -> {
                if (navigation == null) return;
                if (Boolean.TRUE.equals(permissions.get(Manifest.permission.ACCESS_FINE_LOCATION))) {
                    if (getViewLifecycleOwner().getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.STARTED)) {
                        navigation.start();
                    }
                } else {
                    navigation.message(R.string.map_navigation_permission);
                }
            });

    public HomeFragment() {
        super(R.layout.fragment_home);
    }

    @Override
    public void onViewCreated(@NonNull View view, Bundle state) {
        CampusMapView map = view.findViewById(R.id.campus_map);
        navigation = new WalkingNavigation(view, map);
        view.findViewById(R.id.map_navigation).setOnClickListener(button -> {
            if (navigation.isTracking()) {
                navigation.stop();
            } else if (ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.ACCESS_FINE_LOCATION)
                    == PackageManager.PERMISSION_GRANTED) {
                navigation.start();
            } else {
                navigationPermission.launch(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION});
            }
        });
        TextView freshness = view.findViewById(R.id.map_freshness);
        TextView route = view.findViewById(R.id.map_route_status);
        TextView placeName = view.findViewById(R.id.map_place_name);
        View choosePlace = view.findViewById(R.id.map_places);
        View actions = view.findViewById(R.id.map_actions);
        View confirmedFloodLegend = view.findViewById(R.id.map_confirmed_flood_legend);
        View pendingFloodLegend = view.findViewById(R.id.map_pending_flood_legend);
        View pendingHazardLegend = view.findViewById(R.id.map_pending_hazard_legend);
        Runnable updatePendingLegends = () -> {
            pendingFloodLegend.setVisibility(map.hasPendingFloodAreas() ? View.VISIBLE : View.GONE);
            pendingHazardLegend.setVisibility(map.hasPendingHazardMarkers() ? View.VISIBLE : View.GONE);
        };
        TextView detourTitle = view.findViewById(R.id.map_detour_title);
        map.setHazardSelectionListener(reports -> {
            if (getView() == view) FrontendPanels.showMapHazards(this, reports);
        });
        map.setRouteStatusListener(message -> {
            route.setText(message);
            boolean savedRoute = map.isShowingSavedRoute();
            detourTitle.setText(savedRoute ? R.string.saved_route_title : R.string.payung_route_title);
            detourTitle.setVisibility(savedRoute || !map.currentRoute().isEmpty() ? View.VISIBLE : View.GONE);
            if (navigation != null) navigation.onRouteChanged();
        });
        map.setPlaceSelectionListener((start, destination) -> {
            List<String> endpoints = new ArrayList<>(2);
            if (start != null) endpoints.add(getString(R.string.map_selected_start, placeLabel(start)));
            if (destination != null) endpoints.add(getString(R.string.map_selected_destination, placeLabel(destination)));
            placeName.setText(String.join("\n", endpoints));
            placeName.setVisibility(endpoints.isEmpty() ? View.GONE : View.VISIBLE);
        });
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        boolean verified = UmAccount.isVerified(user);
        FirebaseFirestore db = FirebaseFirestore.getInstance();
        Runnable openSavedRoute = () -> FrontendPanels.openSavedRoute(this, view, user,
                map::showSavedRoute, () -> choosePlace.performClick());
        new Thread(() -> {
            android.content.Context context = view.getContext().getApplicationContext();
            CampusGraphParser.GraphData graph = CampusGraphParser.loadUMGraph(context);
            map.post(() -> {
                if (getView() == view) map.setGraph(graph);
            });
            try {
                CampusBasemap basemap = CampusBasemap.load(context);
                map.post(() -> {
                    if (getView() != view) return;
                    map.setBasemap(basemap);
                    choosePlace.setEnabled(true);
                    choosePlace.setOnClickListener(button -> showPlaces(map, basemap));
                    if (getArguments() != null && getArguments().getBoolean("chooseCampusPlace")) {
                        getArguments().remove("chooseCampusPlace");
                        showPlaces(map, basemap);
                    }
                    if (getArguments() != null) {
                        if (getArguments().getBoolean(SavedRoute.OPEN_ON_MAP)) {
                            List<GeoPoint> points = verified
                                    ? FrontendPanels.savedRoutePoints(getArguments(), user.getUid())
                                    : java.util.Collections.emptyList();
                            if (points.isEmpty()) openSavedRoute.run();
                            else map.showSavedRoute(points);
                        }
                        String savedNode = getArguments().getString("savedCampusNode");
                        if (savedNode != null) map.selectSavedPoint(savedNode);
                        if (getArguments().containsKey("reportLatitude")) {
                            map.showLocation(getArguments().getDouble("reportLatitude"),
                                    getArguments().getDouble("reportLongitude"));
                        }
                    }
                });
            } catch (IOException | JSONException error) {
                Log.e("CampusMap", "Could not read the bundled basemap", error);
            }
        }, "campus-map-loader").start();
        view.findViewById(R.id.map_zoom_in).setOnClickListener(button -> map.zoomIn());
        view.findViewById(R.id.map_zoom_out).setOnClickListener(button -> map.zoomOut());
        view.findViewById(R.id.map_fit).setOnClickListener(button -> map.fitCampus());
        view.findViewById(R.id.map_attribution).setOnClickListener(button ->
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.openstreetmap.org/copyright"))));
        Map<Integer, Runnable> accountActions = new HashMap<>();
        actions.setOnClickListener(button -> {
            List<Integer> labels = new ArrayList<>();
            List<Runnable> commands = new ArrayList<>();
            addAction(labels, commands, R.string.payung_where, () -> {
                if (!choosePlace.performClick()) route.setText(R.string.map_select_start);
            });
            if (map.selectedPoint() != null || map.isShowingSavedRoute()) {
                addAction(labels, commands, R.string.map_clear_route, map::resetSelection);
            }
            addAction(labels, commands, R.string.report_choose_hazard_point, () -> {
                Bundle args = new Bundle();
                args.putBoolean(ReportFragment.OPEN_MAP_PICKER, true);
                CampusNode point = map.selectedPoint();
                if (point != null) {
                    args.putDouble(ReportMapPicker.LATITUDE, point.getLatitude());
                    args.putDouble(ReportMapPicker.LONGITUDE, point.getLongitude());
                }
                NavHostFragment.findNavController(this).navigate(R.id.navigation_report, args);
            });
            if (verified) {
                addAction(labels, commands, R.string.saved_places, accountActions.get(R.string.saved_places));
                if (map.selectedPoint() != null) {
                    addAction(labels, commands, R.string.save_map_point, accountActions.get(R.string.save_map_point));
                }
                if (!map.currentRoute().isEmpty()) {
                    addAction(labels, commands, R.string.map_save_route, accountActions.get(R.string.map_save_route));
                }
            }
            CharSequence[] options = labels.stream().map(this::getText).toArray(CharSequence[]::new);
            new AlertDialog.Builder(requireContext()).setTitle(R.string.payung_route_and_places)
                    .setItems(options, (dialog, which) -> commands.get(which).run())
                    .setNegativeButton(android.R.string.cancel, null).show();
        });
        TextView environmentStatus = view.findViewById(R.id.map_environment);
        view.findViewById(R.id.map_weather).setOnClickListener(button ->
                new AlertDialog.Builder(requireContext()).setTitle(R.string.payung_alerts)
                        .setMessage(environmentStatus.getText())
                        .setPositiveButton("MET Malaysia", (dialog, which) -> openPage("https://www.met.gov.my/"))
                        .setNeutralButton("DOE APIMS", (dialog, which) -> openPage("https://eqms.doe.gov.my/APIMS/main"))
                        .setNegativeButton(android.R.string.cancel, null).show());
        environment = db.collection("environment").document("campus").addSnapshotListener((snapshot, error) -> {
            if (getView() != view) return;
            if (error != null || snapshot == null || !snapshot.exists()) {
                environmentStatus.setText(R.string.environment_unavailable);
                return;
            }
            Long checked = snapshot.getLong("checkedAt");
            long now = System.currentTimeMillis();
            if (checked == null || now - checked > 30 * 60 * 1000L) {
                environmentStatus.setText(R.string.environment_unavailable);
                return;
            }
            Long api = snapshot.getLong("airApi");
            Long observed = snapshot.getLong("airObservedAt");
            String air = api == null || observed == null || now - observed > 2 * 60 * 60 * 1000L
                    ? getString(R.string.environment_api_unavailable)
                    : getString(R.string.environment_api, api, snapshot.getString("airStation"));
            Object warnings = snapshot.get("storms");
            String weather = getString(R.string.environment_met_unavailable);
            if (Boolean.TRUE.equals(snapshot.getBoolean("metAvailable")) && warnings instanceof List) {
                weather = getString(R.string.environment_no_warning);
                for (Object item : (List<?>) warnings) {
                    if (!(item instanceof Map)) continue;
                    Map<?, ?> warning = (Map<?, ?>) item;
                    Object expiry = warning.get("expiresAt");
                    Object label = warning.get("label");
                    if (expiry instanceof Number && ((Number) expiry).longValue() > now && label instanceof String) {
                        weather = (String) label;
                        break;
                    }
                }
            }
            environmentStatus.setText(getString(R.string.environment_summary, weather, air));
        });
        if (!verified) {
            freshness.setText(R.string.map_sign_in);
            return;
        }
        CollectionReference places = db.collection("users").document(user.getUid()).collection("savedPlaces");
        accountActions.put(R.string.map_save_route, () -> {
            List<CampusNode> nodes = map.currentRoute();
            if (nodes.size() < 2 || nodes.size() > 1000) {
                route.setText(R.string.map_route_save_error);
                return;
            }
            List<GeoPoint> points = new ArrayList<>();
            for (CampusNode node : nodes) {
                points.add(new GeoPoint(node.getLatitude(), node.getLongitude()));
            }
            if (savingRoute) return;
            savingRoute = true;
            Snackbar saving = Snackbar.make(view, R.string.map_route_saving, Snackbar.LENGTH_INDEFINITE);
            saving.show();
            SavedRoute.save(db, user.getUid(), points).addOnCompleteListener(write -> {
                saving.dismiss();
                if (getView() != view) return;
                savingRoute = false;
                Snackbar.make(view, write.isSuccessful() ? R.string.map_route_saved
                        : R.string.map_route_save_error, Snackbar.LENGTH_LONG).show();
            });
        });
        accountActions.put(R.string.save_map_point, () -> {
            CampusNode point = map.selectedPoint();
            if (point == null) {
                route.setText(R.string.map_select_start);
                return;
            }
            EditText name = new EditText(requireContext());
            name.setSingleLine(true);
            name.setHint(R.string.place_name);
            new AlertDialog.Builder(requireContext()).setTitle(R.string.save_map_point).setView(name)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                        String label = name.getText().toString().trim();
                        if (label.isEmpty() || label.length() > 80) {
                            route.setText(R.string.place_error);
                            return;
                        }
                        Map<String, Object> data = new HashMap<>();
                        data.put("name", label);
                        data.put("nodeId", point.getId());
                        places.document(point.getId()).set(data).addOnCompleteListener(result -> {
                            if (getView() == view) route.setText(result.isSuccessful()
                                    ? R.string.place_saved : R.string.place_error);
                        });
                    }).show();
        });
        accountActions.put(R.string.saved_places,
                () -> FrontendPanels.showSavedPlaces(this, view, user, map::selectSavedPoint,
                        () -> choosePlace.performClick()));
        HazardStore store = new HazardStore(db);
        ownReports = store.reportsByUser(user.getUid()).addSnapshotListener((snapshot, error) -> {
            if (getView() != view) return;
            Map<String, HazardReport> pending = new HashMap<>();
            if (error == null && snapshot != null) {
                for (var document : snapshot.getDocuments()) {
                    if (!"Reported".equals(document.getString("status"))) continue;
                    HazardReport report = document.toObject(HazardReport.class);
                    if (report != null) pending.put(document.getId(), report);
                }
            }
            map.setOwnPendingReports(pending);
            updatePendingLegends.run();
        });
        pendingFloods = db.collection("pendingFloodAreas").addSnapshotListener(MetadataChanges.INCLUDE,
                (snapshot, error) -> {
                    if (getView() != view) return;
                    Map<String, GeoPoint> areas = new HashMap<>();
                    if (error == null && snapshot != null && !snapshot.getMetadata().isFromCache()) {
                        for (var document : snapshot.getDocuments()) {
                            GeoPoint location = document.getGeoPoint("location");
                            if (location != null) areas.put(document.getId(), location);
                        }
                    }
                    map.setPendingFloodAreas(areas);
                    updatePendingLegends.run();
                });
        hazards = store.activeHazards()
                .addSnapshotListener(MetadataChanges.INCLUDE, (snapshot, error) -> {
                    if (getView() != view) return;
                    if (error != null || snapshot == null) {
                        map.setHazards(null, false);
                        updatePendingLegends.run();
                        confirmedFloodLegend.setVisibility(View.GONE);
                        view.findViewById(R.id.map_hazard_count).setVisibility(View.GONE);
                        freshness.setText(R.string.map_unavailable);
                        return;
                    }
                    boolean cached = snapshot.getMetadata().isFromCache();
                    List<HazardReport> reports = snapshot.toObjects(HazardReport.class);
                    map.setHazards(reports, !cached);
                    updatePendingLegends.run();
                    boolean hasFloods = reports.stream().anyMatch(report -> "Flood".equals(report.getType()));
                    confirmedFloodLegend.setVisibility(hasFloods ? View.VISIBLE : View.GONE);
                    TextView count = view.findViewById(R.id.map_hazard_count);
                    count.setVisibility(cached ? View.GONE : View.VISIBLE);
                    count.setText(getString(R.string.payung_verified_count, snapshot.size()));
                    freshness.setText(cached ? getString(R.string.map_unavailable) :
                            getString(R.string.map_updated, DateFormat.getTimeInstance().format(new Date())));
                });
    }

    private void addAction(List<Integer> labels, List<Runnable> commands, int label, Runnable command) {
        labels.add(label);
        commands.add(command);
    }

    private void openPage(String url) {
        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
    }

    private String placeLabel(CampusBasemap.Place place) {
        return getString(place.isOffCampus() ? R.string.map_off_campus_college : R.string.map_place_label,
                place.code, place.name);
    }

    private void showPlaces(CampusMapView map, CampusBasemap basemap) {
        List<CampusBasemap.Place> destinations = new ArrayList<>(basemap.gates);
        destinations.addAll(basemap.colleges);
        destinations.addAll(basemap.faculties);
        Map<String, CampusBasemap.Place> byLabel = new LinkedHashMap<>();
        for (CampusBasemap.Place place : destinations) byLabel.put(placeLabel(place), place);

        View content = getLayoutInflater().inflate(R.layout.dialog_campus_places, null);
        EditText search = content.findViewById(R.id.campus_place_search);
        ListView list = content.findViewById(R.id.campus_place_list);
        list.getLayoutParams().height = Math.min(list.getLayoutParams().height,
                getResources().getDisplayMetrics().heightPixels / 2);
        list.setEmptyView(content.findViewById(R.id.campus_place_empty));
        ArrayAdapter<String> adapter = new ArrayAdapter<>(requireContext(),
                android.R.layout.simple_list_item_1, new ArrayList<>(byLabel.keySet()));
        list.setAdapter(adapter);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence value, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence value, int start, int before, int count) {
                adapter.getFilter().filter(value.toString().trim());
            }
            @Override public void afterTextChanged(Editable value) {}
        });
        AlertDialog dialog = new AlertDialog.Builder(requireContext()).setTitle(R.string.map_places)
                .setView(content)
                .setNeutralButton(R.string.map_official, (panel, which) ->
                        openPage("https://www.um.edu.my/campus-map"))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
                | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        list.setOnItemClickListener((parent, row, position, id) -> {
            CampusBasemap.Place place = byLabel.get(adapter.getItem(position));
            dialog.dismiss();
            map.selectPlace(place);
        });
    }

    @Override
    public void onStop() {
        if (navigation != null) navigation.stop();
        super.onStop();
    }

    @Override
    public void onDestroyView() {
        if (navigation != null) navigation.stop();
        navigation = null;
        savingRoute = false;
        if (hazards != null) hazards.remove();
        if (pendingFloods != null) pendingFloods.remove();
        if (ownReports != null) ownReports.remove();
        if (environment != null) environment.remove();
        super.onDestroyView();
    }
}

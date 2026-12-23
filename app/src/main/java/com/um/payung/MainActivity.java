package com.um.payung;

import android.content.Intent;
import android.os.Bundle;
import android.util.Log;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.navigation.NavController;
import androidx.navigation.NavOptions;
import androidx.navigation.fragment.NavHostFragment;
import androidx.navigation.ui.NavigationUI;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.um.payung.alerts.SavedRouteMonitor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends AppCompatActivity {

    private CampusGraphParser.GraphData campusGraph;
    private SavedRouteMonitor savedRouteMonitor;
    private NavController navController;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_main);
        savedRouteMonitor = new SavedRouteMonitor(this);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.container), (view, insets) -> {
            Insets safe = insets.getInsets(WindowInsetsCompat.Type.statusBars() | WindowInsetsCompat.Type.displayCutout());
            view.setPadding(safe.left, safe.top, safe.right, 0);
            return insets;
        });

        // Set up Bottom Navigation with Navigation Controller
        NavHostFragment navHostFragment = (NavHostFragment) getSupportFragmentManager()
                .findFragmentById(R.id.nav_host_fragment);
        if (navHostFragment != null) {
            navController = navHostFragment.getNavController();
            BottomNavigationView bottomNav = findViewById(R.id.bottom_navigation);
            NavigationUI.setupWithNavController(bottomNav, navController);
            if (savedInstanceState == null) openSavedRouteFromIntent(getIntent());
        }

        // Load the 14,000+ node graph asynchronously on a worker thread
        ExecutorService executor = Executors.newSingleThreadExecutor();
        executor.execute(() -> {
            CampusGraphParser.GraphData graph = CampusGraphParser.loadUMGraph(MainActivity.this);

            // Switch back to Main Thread once loading is done
            runOnUiThread(() -> {
                campusGraph = graph;
                Log.d("UM_GRAPH", "Successfully loaded into memory: " +
                        campusGraph.nodes.size() + " nodes, " +
                        campusGraph.edges.size() + " edges.");

                // Ready to initialize Google Maps or pass to CampusRouter here
            });
        });
    }

    @Override
    protected void onStart() {
        super.onStart();
        savedRouteMonitor.start();
    }

    @Override
    protected void onResume() {
        super.onResume();
        savedRouteMonitor.recheck();
    }

    @Override
    protected void onStop() {
        savedRouteMonitor.stop();
        super.onStop();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        openSavedRouteFromIntent(intent);
    }

    private void openSavedRouteFromIntent(Intent intent) {
        if (navController == null || !intent.getBooleanExtra(SavedRoute.OPEN_ON_MAP, false)) return;
        intent.removeExtra(SavedRoute.OPEN_ON_MAP);
        Bundle args = new Bundle();
        args.putBoolean(SavedRoute.OPEN_ON_MAP, true);
        navController.navigate(R.id.navigation_home, args,
                new NavOptions.Builder().setPopUpTo(R.id.navigation_home, true).build());
    }

    public CampusGraphParser.GraphData getCampusGraph() {
        return campusGraph;
    }
}

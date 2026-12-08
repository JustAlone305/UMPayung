package com.um.payung.network;

import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.work.Constraints;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.um.payung.models.WeatherAlert;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.TimeUnit;

public class WeatherSyncWorker extends Worker {

    private static final String TAG = "WeatherSync";
    private static final String WORK_NAME = "weather_sync";

    public WeatherSyncWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    @NonNull
    @Override
    public Result doWork() {
        try {
            WeatherApiClient client = new WeatherApiClient();

            List<WeatherAlert> warnings = client.fetchWeatherWarnings();
            WeatherAlert air = client.fetchAirQuality();

            Log.d(TAG, "MET warnings: " + warnings.size() + ", AQI: " + air.getApiValue());

            return Result.success();
        } catch (IOException e) {
            Log.e(TAG, "Fetch failed, will retry", e);
            return Result.retry();
        }
    }

    public static void schedule(Context ctx) {
        Constraints constraints = new Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build();

        PeriodicWorkRequest request = new PeriodicWorkRequest.Builder(
                WeatherSyncWorker.class, 30, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .build();

        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(
                WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request);
    }
}

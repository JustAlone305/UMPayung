package com.um.payung.alerts;

import android.annotation.SuppressLint;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import androidx.core.app.NotificationCompat;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.GeoPoint;
import com.um.payung.MainActivity;
import com.um.payung.R;
import com.um.payung.SavedRoute;
import com.um.payung.UmAccount;
import com.um.payung.models.HazardReport;

import java.util.List;

public final class SavedRouteAlerts {
    private static final String CHANNEL = "um_payung_saved_route";
    private static final int JOB_ID = 7401;
    private static final int NOTIFICATION_ID = 7402;

    private SavedRouteAlerts() {}

    static void schedule(Context context) {
        JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        if (scheduler.getPendingJob(JOB_ID) == null) {
            scheduler.schedule(new JobInfo.Builder(JOB_ID, new ComponentName(context, SavedRouteJob.class))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPersisted(true)
                    .setPeriodic(JobInfo.getMinPeriodMillis())
                    .build());
        }
    }

    static void stop(Context context) {
        context.getSystemService(JobScheduler.class).cancel(JOB_ID);
        clearNotification(context);
    }

    static void clearNotification(Context context) {
        context.getSystemService(NotificationManager.class).cancel(NOTIFICATION_ID);
    }

    static boolean canNotify(Context context) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (!manager.areNotificationsEnabled()) return false;
        NotificationChannel channel = manager.getNotificationChannel(CHANNEL);
        return channel == null || channel.getImportance() != NotificationManager.IMPORTANCE_NONE;
    }

    @SuppressLint("MissingPermission")
    static void check(Context context, String userId, List<GeoPoint> points, List<HazardReport> reports) {
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (!UmAccount.isVerified(user) || !userId.equals(user.getUid()) || !canNotify(context)) return;
        boolean interrupted = SavedRoute.isInterrupted(points, reports);
        SharedPreferences state = context.getSharedPreferences("saved_route_alerts", Context.MODE_PRIVATE);
        boolean sameRoute = userId.equals(state.getString("user", null))
                && points.hashCode() == state.getInt("route", 0);
        boolean wasInterrupted = sameRoute && state.getBoolean("interrupted", false);
        if (!sameRoute) clearNotification(context);
        if (interrupted != wasInterrupted) {
            NotificationManager manager = context.getSystemService(NotificationManager.class);
            manager.createNotificationChannel(new NotificationChannel(CHANNEL,
                    context.getString(R.string.saved_route_alert_channel), NotificationManager.IMPORTANCE_HIGH));
            Intent intent = new Intent(context, MainActivity.class).putExtra(SavedRoute.OPEN_ON_MAP, true)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            PendingIntent open = PendingIntent.getActivity(context, NOTIFICATION_ID, intent,
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            String message = context.getString(interrupted ? R.string.saved_route_interrupted : R.string.saved_route_clear);
            manager.notify(NOTIFICATION_ID, new NotificationCompat.Builder(context, CHANNEL)
                    .setSmallIcon(android.R.drawable.ic_dialog_alert)
                    .setContentTitle(context.getString(R.string.saved_route_title))
                    .setContentText(message)
                    .setStyle(new NotificationCompat.BigTextStyle().bigText(message))
                    .setContentIntent(open)
                    .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                    .setAutoCancel(true)
                    .build());
        }
        if (!sameRoute || interrupted != wasInterrupted) {
            state.edit().putString("user", userId).putInt("route", points.hashCode())
                    .putBoolean("interrupted", interrupted).apply();
        }
    }
}

package com.um.payung.firebase;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.messaging.FirebaseMessaging;
import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;

import java.util.Map;


public class UMMessagingService extends FirebaseMessagingService {

    public static final String CHANNEL_ALERTS = "um_payung_alerts";
    public static final String TOPIC_STORM = "storm_alerts";
    public static final String TOPIC_HAZE = "haze_alerts";

    @Override
    public void onNewToken(@NonNull String token) {
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user == null) return;

        FirestoreManager.getInstance().updateFcmToken(user.getUid(), token,
                new FirestoreManager.Callback<Void>() {
                    @Override public void onSuccess(Void r) { }
                    @Override public void onError(Exception e) { }
                });
    }

    @Override
    public void onMessageReceived(@NonNull RemoteMessage msg) {
        Map<String, String> data = msg.getData();
        String title = data.get("title");
        String body = data.get("body");

        if (msg.getNotification() != null) {
            if (title == null) title = msg.getNotification().getTitle();
            if (body == null) body = msg.getNotification().getBody();
        }
        if (title == null) title = "UM Payung";
        if (body == null) body = "";

        showNotification(this, title, body);
    }

    public static void showNotification(android.content.Context ctx, String title, String body) {
        createChannel(ctx);

        Intent intent = ctx.getPackageManager().getLaunchIntentForPackage(ctx.getPackageName());
        PendingIntent pi = PendingIntent.getActivity(ctx, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        NotificationCompat.Builder b = new NotificationCompat.Builder(ctx, CHANNEL_ALERTS)
                .setSmallIcon(android.R.drawable.ic_dialog_alert)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(pi);

        if (!NotificationManagerCompat.from(ctx).areNotificationsEnabled()) return;

        NotificationManagerCompat.from(ctx)
                .notify((int) System.currentTimeMillis(), b.build());
    }

    private static void createChannel(android.content.Context ctx) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ALERTS, "Campus alerts", NotificationManager.IMPORTANCE_HIGH);
            ch.setDescription("Storm, flood, haze and route alerts");
            ctx.getSystemService(NotificationManager.class).createNotificationChannel(ch);
        }
    }

    public static void subscribeToTopics() {
        FirebaseMessaging.getInstance().subscribeToTopic(TOPIC_STORM);
        FirebaseMessaging.getInstance().subscribeToTopic(TOPIC_HAZE);
    }
}

package com.um.payung.alerts;

import android.Manifest;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;

import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.um.payung.MainActivity;
import com.um.payung.R;
import com.um.payung.UmAccount;

public class CampusMessagingService extends FirebaseMessagingService {
    public static final String CAMPUS_TOPIC = "um_payung_public_weather";

    @Override
    public void onMessageReceived(@NonNull RemoteMessage message) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(
                this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return;

        String title = message.getData().get("title");
        String body = message.getData().get("body");
        String recipient = message.getData().get("recipient");
        if (recipient != null) {
            FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
            if (!UmAccount.isVerified(user) || !recipient.equals(user.getUid())) return;
        }
        if (title == null || body == null || body.trim().isEmpty()) return;
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (!manager.areNotificationsEnabled()) return;
        String channel = "um_payung_weather";
        manager.createNotificationChannel(new NotificationChannel(
                channel, getString(R.string.alert_channel), NotificationManager.IMPORTANCE_HIGH));
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        String alertId = message.getData().get("id");
        manager.notify(alertId == null ? body.hashCode() : alertId.hashCode(),
                new NotificationCompat.Builder(this, channel)
                        .setSmallIcon(android.R.drawable.ic_dialog_alert)
                        .setContentTitle(title)
                        .setContentText(body)
                        .setStyle(new NotificationCompat.BigTextStyle().bigText(body))
                        .setContentIntent(open)
                        .setAutoCancel(true)
                        .build());
    }
}

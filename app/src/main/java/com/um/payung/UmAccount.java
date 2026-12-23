package com.um.payung;

import android.content.Context;
import android.content.SharedPreferences;

import com.google.firebase.auth.FirebaseUser;
import java.util.Locale;

public final class UmAccount {
    private UmAccount() {}

    public static boolean isCampusEmail(String email) {
        if (email == null) return false;
        return email.toLowerCase(Locale.ROOT).matches("[^@\\s]+@(um\\.edu\\.my|siswa\\.um\\.edu\\.my)");
    }

    public static boolean isVerified(FirebaseUser user) {
        return user != null && user.isEmailVerified() && isCampusEmail(user.getEmail());
    }

    public static boolean isDispatcherView(Context context, FirebaseUser user) {
        return isVerified(user) && demoPreferences(context).getBoolean(user.getUid(), true);
    }

    public static void setDispatcherView(Context context, FirebaseUser user, boolean enabled) {
        demoPreferences(context).edit().putBoolean(user.getUid(), enabled).apply();
    }

    private static SharedPreferences demoPreferences(Context context) {
        return context.getSharedPreferences("dispatcher_demo_view", Context.MODE_PRIVATE);
    }
}

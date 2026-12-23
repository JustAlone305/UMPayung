package com.um.payung.ui;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.os.LocaleListCompat;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.navigation.fragment.NavHostFragment;

import com.google.android.gms.tasks.Task;
import com.google.firebase.auth.AuthResult;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.messaging.FirebaseMessaging;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.um.payung.R;
import com.um.payung.UmAccount;
import com.um.payung.alerts.CampusMessagingService;

public class ProfileFragment extends Fragment {
    private final ActivityResultLauncher<String> notificationPermission = registerForActivityResult(
            new ActivityResultContracts.RequestPermission(), granted -> {
                if (granted && getView() != null) subscribeToAlerts(getView());
            });
    public ProfileFragment() {
        super(R.layout.fragment_profile);
    }

    @Override
    public void onViewCreated(@NonNull View view, Bundle state) {
        FirebaseAuth auth = FirebaseAuth.getInstance();
        EditText email = view.findViewById(R.id.account_email);
        EditText password = view.findViewById(R.id.account_password);
        TextView status = view.findViewById(R.id.account_status);
        TextView identity = view.findViewById(R.id.account_identity);
        View signIn = view.findViewById(R.id.account_sign_in);
        View register = view.findViewById(R.id.account_register);
        View verify = view.findViewById(R.id.account_verify);
        View signOut = view.findViewById(R.id.account_sign_out);
        View admin = view.findViewById(R.id.account_admin);
        MaterialSwitch dispatcherMode = view.findViewById(R.id.account_dispatcher_mode);
        admin.setOnClickListener(button -> startActivity(new Intent(requireContext(), AdminActivity.class)));
        view.findViewById(R.id.account_places).setOnClickListener(button ->
                FrontendPanels.showSavedPlaces(this, view, auth.getCurrentUser()));
        view.findViewById(R.id.account_saved_route).setOnClickListener(button -> {
            FirebaseUser user = auth.getCurrentUser();
            FrontendPanels.openSavedRoute(this, view, user, points ->
                    NavHostFragment.findNavController(this).navigate(R.id.navigation_home,
                            FrontendPanels.savedRouteArguments(user.getUid(), points)), () -> {
                Bundle args = new Bundle();
                args.putBoolean("chooseCampusPlace", true);
                NavHostFragment.findNavController(this).navigate(R.id.navigation_home, args);
            });
        });
        view.findViewById(R.id.account_reports).setOnClickListener(button ->
                FrontendPanels.showReports(this, view, auth.getCurrentUser()));
        view.findViewById(R.id.account_offline).setOnClickListener(button ->
                new AlertDialog.Builder(requireContext()).setTitle(R.string.payung_offline)
                        .setMessage(R.string.payung_offline_info)
                        .setPositiveButton(android.R.string.ok, null).show());
        view.findViewById(R.id.account_alerts).setOnClickListener(button -> {
            if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(requireContext(),
                    Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS);
            } else {
                subscribeToAlerts(view);
            }
        });

        Runnable refresh = () -> {
            FirebaseUser user = auth.getCurrentUser();
            boolean signedIn = user != null;
            boolean verified = UmAccount.isVerified(user);
            view.findViewById(R.id.account_signed_out_panel).setVisibility(signedIn ? View.GONE : View.VISIBLE);
            view.findViewById(R.id.account_signed_in_card).setVisibility(signedIn ? View.VISIBLE : View.GONE);
            view.findViewById(R.id.account_signed_in_actions).setVisibility(verified ? View.VISIBLE : View.GONE);
            ((TextView) view.findViewById(R.id.profile_header_title)).setText(signedIn ? R.string.payung_profile : R.string.app_name);
            identity.setText(signedIn ? user.getEmail() : "");
            status.setText(signedIn && !verified ? getString(R.string.verify_email) : "");
            status.setVisibility(signedIn && !verified ? View.VISIBLE : View.GONE);
            verify.setVisibility(signedIn && !verified ? View.VISIBLE : View.GONE);
            signOut.setVisibility(signedIn ? View.VISIBLE : View.GONE);
            admin.setVisibility(View.GONE);
            dispatcherMode.setOnCheckedChangeListener(null);
            dispatcherMode.setVisibility(View.GONE);
            if (verified) {
                user.getIdToken(true).addOnSuccessListener(token -> {
                    if (getView() == view && auth.getCurrentUser() == user
                            && Boolean.TRUE.equals(token.getClaims().get("dispatcher"))) {
                        boolean enabled = UmAccount.isDispatcherView(view.getContext(), user);
                        dispatcherMode.setChecked(enabled);
                        showDispatcherView(dispatcherMode, admin, enabled);
                        dispatcherMode.setVisibility(View.VISIBLE);
                        dispatcherMode.setOnCheckedChangeListener((button, checked) -> {
                            if (auth.getCurrentUser() != user) return;
                            UmAccount.setDispatcherView(view.getContext(), user, checked);
                            showDispatcherView(dispatcherMode, admin, checked);
                        });
                    }
                });
            }
        };
        refresh.run();

        View.OnClickListener authenticate = button -> {
            String address = email.getText().toString().trim();
            String secret = password.getText().toString();
            if (!UmAccount.isCampusEmail(address)) {
                email.setError(getString(R.string.invalid_um_email));
                return;
            }
            if (secret.isEmpty()) {
                password.setError(getString(R.string.password));
                return;
            }
            boolean create = button == register;
            signIn.setEnabled(false);
            register.setEnabled(false);
            Task<AuthResult> request = create ? auth.createUserWithEmailAndPassword(address, secret)
                    : auth.signInWithEmailAndPassword(address, secret);
            request.addOnCompleteListener(result -> {
                if (getView() != view) return;
                signIn.setEnabled(true);
                register.setEnabled(true);
                if (!result.isSuccessful()) {
                    showStatus(status, R.string.account_error);
                    return;
                }
                password.setText("");
                refresh.run();
                FirebaseUser user = auth.getCurrentUser();
                if (user != null && !user.isEmailVerified()) {
                    user.sendEmailVerification().addOnFailureListener(error -> {
                        if (getView() == view) showStatus(status, R.string.verification_send_error);
                    });
                }
            });
        };
        signIn.setOnClickListener(authenticate);
        register.setOnClickListener(authenticate);
        signOut.setOnClickListener(button -> {
            auth.signOut();
            refresh.run();
        });
        verify.setOnClickListener(button -> {
            FirebaseUser user = auth.getCurrentUser();
            if (user == null) return;
            user.reload().continueWithTask(result -> {
                if (!result.isSuccessful()) throw result.getException();
                return user.getIdToken(true);
            }).addOnCompleteListener(result -> {
                if (getView() != view) return;
                refresh.run();
                if (!result.isSuccessful()) showStatus(status, R.string.account_error);
            });
        });
        String locale = getResources().getConfiguration().getLocales().get(0).getLanguage();
        int[] languageButtons = {R.id.account_language_en, R.id.account_language_ms, R.id.account_language_zh};
        String[] tags = {"en", "ms", "zh-CN"};
        for (int i = 0; i < tags.length; i++) {
            String tag = tags[i];
            android.widget.Button language = view.findViewById(languageButtons[i]);
            boolean selected = tag.equals(locale) || tag.startsWith(locale + "-");
            language.setSelected(selected);
            language.setBackgroundTintList(ContextCompat.getColorStateList(requireContext(),
                    selected ? R.color.payung_primary_container : R.color.payung_surface));
            language.setOnClickListener(button ->
                    AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tag)));
        }
    }

    private void showDispatcherView(MaterialSwitch toggle, View admin, boolean enabled) {
        toggle.setText(enabled ? R.string.demo_dispatcher_view : R.string.demo_student_view);
        admin.setVisibility(enabled ? View.VISIBLE : View.GONE);
    }

    private void showStatus(TextView status, int message) {
        status.setText(message);
        status.setVisibility(View.VISIBLE);
    }

    private void subscribeToAlerts(View view) {
        FirebaseMessaging.getInstance().subscribeToTopic(CampusMessagingService.CAMPUS_TOPIC)
                .addOnCompleteListener(result -> {
                    if (getView() != view) return;
                    showStatus(view.findViewById(R.id.account_status),
                            result.isSuccessful() ? R.string.alerts_ready : R.string.alerts_error);
                });
    }
}

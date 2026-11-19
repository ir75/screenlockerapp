package com.screenlocker.poc;

import android.app.Activity;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

/**
 * Entry point, redesigned around real device/app state rather than a wizard
 * step counter — the stage below is recomputed every time the Activity
 * resumes, so it always matches reality even after a kill, a permission
 * revoked from system settings, or a factory reset from either admin panel.
 *
 *   !permissionsOk                -> PERMISSIONS (onboarding)
 *   permissionsOk && !passwordSet -> SETUP (first-time configuration)
 *   permissionsOk && passwordSet  -> HOME (steady state)
 */
public class MainActivity extends Activity {

    private enum Stage { PERMISSIONS, SETUP, HOME }

    private DevicePolicyManager dpm;
    private ComponentName adminComponent;
    private SettingsStore store;
    private Stage currentStage;

    // HOME screen's live status line, refreshed on resume without rebuilding the screen.
    private TextView homeStatusText;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        dpm = (DevicePolicyManager) getSystemService(DEVICE_POLICY_SERVICE);
        adminComponent = new ComponentName(this, LockDeviceAdminReceiver.class);
        store = new SettingsStore(this);
    }

    @Override
    protected void onResume() {
        super.onResume();
        Stage stage = computeStage();
        if (stage != currentStage) {
            currentStage = stage;
            switch (stage) {
                case PERMISSIONS: showPermissionsScreen(); break;
                case SETUP: showSetupScreen(); break;
                case HOME: showHomeScreen(); break;
            }
        } else if (stage == Stage.HOME) {
            refreshHomeStatus();
        }
    }

    private Stage computeStage() {
        if (!permissionsOk()) return Stage.PERMISSIONS;
        if (!store.isPasswordSet()) return Stage.SETUP;
        return Stage.HOME;
    }

    private boolean permissionsOk() {
        boolean adminActive = dpm.isAdminActive(adminComponent);
        boolean canOverlay = Build.VERSION.SDK_INT < Build.VERSION_CODES.M
                || Settings.canDrawOverlays(this);
        return adminActive && canOverlay;
    }

    private boolean notificationAccessGranted() {
        return NotificationManagerCompat.getEnabledListenerPackages(this)
                .contains(getPackageName());
    }

    // ---- Screen: Permissions (onboarding) ----

    private void showPermissionsScreen() {
        LinearLayout root = column();

        root.addView(heading("Set up Screen Locker"));
        root.addView(muted("This takes about a minute. Screen Locker needs two permissions "
                + "to be able to lock the tablet."));

        root.addView(permissionRow("Device Admin (required)",
                dpm.isAdminActive(adminComponent), this::requestDeviceAdmin));
        root.addView(permissionRow("Display over other apps (required)",
                Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this),
                this::requestOverlayPermission));
        root.addView(permissionRow("Notification access (optional — pauses video/audio on lock)",
                notificationAccessGranted(),
                () -> startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))));

        root.addView(muted("Moves on automatically once both required permissions are granted."));

        setContentView(scrollable(root));
    }

    private LinearLayout permissionRow(String label, boolean granted, Runnable onGrant) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, 16, 0, 16);

        TextView text = new TextView(this);
        text.setText(label + (granted ? "  ✓" : ""));
        text.setTextColor(granted ? Color.parseColor("#3C8558") : Color.BLACK);
        LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        row.addView(text, textParams);

        if (!granted) {
            Button grant = new Button(this);
            grant.setText("Grant");
            grant.setOnClickListener(v -> onGrant.run());
            row.addView(grant);
        }
        return row;
    }

    private void requestDeviceAdmin() {
        if (!dpm.isAdminActive(adminComponent)) {
            Intent intent = new Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN);
            intent.putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, adminComponent);
            intent.putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                    "Lets Screen Locker lock the tablet and survive an uninstall attempt.");
            startActivity(intent);
        }
    }

    private void requestOverlayPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName()));
            startActivity(intent);
        }
    }

    // ---- Screen: Setup (first-time configuration) ----

    private void showSetupScreen() {
        LinearLayout root = column();

        root.addView(heading("Create your admin password"));

        EditText password = labeledInput(root, "Password", InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        EditText confirm = labeledInput(root, "Confirm password", InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PASSWORD);

        root.addView(fieldLabel("Lock screen language"));
        Spinner langSpinner = new Spinner(this);
        String[] langLabels = {"Russian", "English", "Portuguese"};
        String[] langValues = {"ru", "en", "pt"};
        langSpinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, langLabels));
        root.addView(langSpinner);

        EditText childAge = labeledInput(root, "Child's age (sets math-challenge difficulty)",
                InputType.TYPE_CLASS_NUMBER);
        childAge.setText("8");

        root.addView(fieldLabel(" "));
        TextView emailIntro = muted("Optional but recommended — lets you recover a forgotten "
                + "password and get alerted about lockouts. Use a Gmail account created just for "
                + "this, not your personal one: turn on 2-Step Verification, generate an app "
                + "password at myaccount.google.com/apppasswords, then in that account's Gmail "
                + "settings disable IMAP and POP access so even a leaked app password can only "
                + "send mail, not read it. (You can also set this up later from the web admin panel.)");
        root.addView(emailIntro);
        EditText email = labeledInput(root, "Gmail address (optional)", InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        EditText appPassword = labeledInput(root, "Gmail app password (optional)",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);

        TextView error = muted("");
        error.setTextColor(Color.parseColor("#B6392B"));
        root.addView(error);

        Button finish = new Button(this);
        finish.setText("Finish setup");
        finish.setOnClickListener(v -> {
            String pw = password.getText().toString();
            String pwConfirm = confirm.getText().toString();
            if (pw.length() < 4) {
                error.setText("Password must be at least 4 characters.");
                return;
            }
            if (!pw.equals(pwConfirm)) {
                error.setText("Passwords do not match.");
                return;
            }

            String salt = PasswordUtil.randomSalt();
            store.setPassword(PasswordUtil.hash(pw, salt), salt);
            store.setLockLanguage(langValues[langSpinner.getSelectedItemPosition()]);

            int age;
            try {
                age = Integer.parseInt(childAge.getText().toString().trim());
            } catch (NumberFormatException e) {
                age = 8;
            }
            store.setChildAge(Math.max(3, Math.min(age, 17)));

            String emailVal = email.getText().toString().trim();
            String appPwVal = appPassword.getText().toString().trim();
            if (!emailVal.isEmpty() && !appPwVal.isEmpty()) {
                store.setEmailCredentials(emailVal, appPwVal);
                EmailSender.sendInitialSecretRecoveryPassword(this);
            }

            ContextCompat.startForegroundService(this, new Intent(this, WebServerService.class));
            currentStage = null; // force onResume to rebuild into HOME
            onResume();
        });
        root.addView(finish);

        setContentView(scrollable(root));
    }

    // ---- Screen: Home (steady state) ----

    private void showHomeScreen() {
        LinearLayout root = column();

        root.addView(heading("Screen Locker"));

        homeStatusText = muted("");
        root.addView(homeStatusText);

        Button lockNow = new Button(this);
        lockNow.setText("Lock tablet now");
        lockNow.setBackgroundColor(Color.parseColor("#B6392B"));
        lockNow.setTextColor(Color.WHITE);
        lockNow.setOnClickListener(v -> {
            store.setForcedLock(true);
            ScheduleEnforcer.enforceNow(this);
            refreshHomeStatus();
        });
        root.addView(lockNow);

        root.addView(muted("Everything else — schedule, appearance, recovery email — lives "
                + "in the web admin panel above."));

        setContentView(scrollable(root));
        refreshHomeStatus();
    }

    private void refreshHomeStatus() {
        if (homeStatusText == null) return;
        String addr = WebServerService.getBoundAddress();
        if (addr == null) {
            // Covers the case where boot already happened but the server didn't
            // come up yet (e.g. Wi-Fi wasn't ready) — the other half of this
            // safety net is BootReceiver starting it directly on BOOT_COMPLETED.
            ContextCompat.startForegroundService(this, new Intent(this, WebServerService.class));
            homeStatusText.postDelayed(this::refreshHomeStatus, 800);
            homeStatusText.setText("Status: active\nStarting web admin panel…");
            return;
        }
        homeStatusText.setText("Status: active\nWeb admin panel: http://" + addr);
    }

    // ---- Small view-building helpers (programmatic UI, no XML layouts in this app) ----

    private LinearLayout column() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = 48;
        root.setPadding(pad, pad, pad, pad);
        return root;
    }

    private View scrollable(LinearLayout root) {
        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        return scroll;
    }

    private TextView heading(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(22);
        tv.setPadding(0, 0, 0, 16);
        return tv;
    }

    private TextView muted(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(Color.DKGRAY);
        tv.setPadding(0, 8, 0, 16);
        return tv;
    }

    private TextView fieldLabel(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(13);
        tv.setPadding(0, 12, 0, 2);
        return tv;
    }

    private EditText labeledInput(LinearLayout parent, String label, int inputType) {
        parent.addView(fieldLabel(label));
        EditText input = new EditText(this);
        input.setInputType(inputType);
        parent.addView(input);
        return input;
    }
}

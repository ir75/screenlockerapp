package com.screenlocker.poc;

import android.app.Activity;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

/**
 * Entry point, redesigned around real device/app state rather than a wizard
 * step counter — the stage below is recomputed every time the Activity
 * resumes, so it always matches reality even after a kill, a permission
 * revoked from system settings, or a factory reset from either admin panel.
 *
 *   !tourSeen && !permissionsOk   -> INTRO (first run only, skippable)
 *   !permissionsOk                -> PERMISSIONS (onboarding)
 *   permissionsOk && !passwordSet -> CONNECT (finish setup from a browser)
 *   permissionsOk && passwordSet  -> HOME (steady state)
 */
public class MainActivity extends Activity {

    private enum Stage { INTRO, PERMISSIONS, CONNECT, HOME }

    private DevicePolicyManager dpm;
    private ComponentName adminComponent;
    private SettingsStore store;
    private Stage currentStage;

    // HOME screen's live status line, refreshed on resume without rebuilding the screen.
    private TextView homeStatusText;
    // CONNECT screen polls for the parent finishing web setup; cancelled on pause/stage
    // change, restarted on resume if still on this stage (see onResume/onPause).
    private final Handler connectPoll = new Handler(Looper.getMainLooper());
    private TextView connectAddressText;
    private int introPage;

    /** Launch extra: reopen the Permissions screen on demand after onboarding
     * (e.g. from the local Admin panel) — for granting the optional
     * Notification access permission, which onboarding auto-advances past the
     * moment both required ones are granted, or re-granting one revoked later
     * from system Settings. */
    public static final String EXTRA_REVIEW_PERMISSIONS = "review_permissions";
    private boolean reviewingPermissions;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        dpm = (DevicePolicyManager) getSystemService(DEVICE_POLICY_SERVICE);
        adminComponent = new ComponentName(this, LockDeviceAdminReceiver.class);
        store = new SettingsStore(this);
        reviewingPermissions = getIntent().getBooleanExtra(EXTRA_REVIEW_PERMISSIONS, false);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (reviewingPermissions) {
            // Deliberately bypasses computeStage(): the parent asked to come
            // back here, so don't auto-advance away just because the required
            // permissions already happen to be satisfied from before.
            showPermissionsScreen();
            return;
        }
        Stage stage = computeStage();
        if (stage != currentStage) {
            currentStage = stage;
            connectPoll.removeCallbacksAndMessages(null);
            switch (stage) {
                case INTRO: introPage = 0; showIntroPage(); break;
                case PERMISSIONS: showPermissionsScreen(); break;
                case CONNECT: showConnectScreen(); break;
                case HOME: showHomeScreen(); break;
            }
        } else if (stage == Stage.HOME) {
            refreshHomeStatus();
        } else if (stage == Stage.CONNECT) {
            pollConnectScreen(connectAddressText);
        } else if (stage == Stage.PERMISSIONS) {
            // Granting just one of several permissions (e.g. Device Admin,
            // then going back to also grant Overlay) doesn't change the
            // overall stage by itself, so the branch above never fires —
            // without this, the row you just granted would keep showing a
            // stale "Grant" button until some other stage change rebuilt it.
            showPermissionsScreen();
        }
    }

    private Stage computeStage() {
        if (!permissionsOk() && !store.isTourSeen()) return Stage.INTRO;
        if (!permissionsOk()) return Stage.PERMISSIONS;
        if (!store.isPasswordSet()) return Stage.CONNECT;
        return Stage.HOME;
    }

    private void finishTour() {
        store.setTourSeen(true);
        currentStage = null; // force onResume to recompute into Permissions
        onResume();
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

        if (reviewingPermissions) {
            root.addView(heading("App permissions"));
            root.addView(muted("Review or re-grant what Screen Locker needs. Nothing here affects "
                    + "the schedule or any other setting."));
        } else {
            root.addView(heading("Set up Screen Locker"));
            root.addView(muted("This takes about a minute. Screen Locker needs two permissions "
                    + "to be able to lock the tablet."));
        }

        root.addView(permissionRow("Device Admin (required)",
                dpm.isAdminActive(adminComponent), this::requestDeviceAdmin,
                R.drawable.hint_device_admin,
                "A system screen like this will appear — tap \"Activate this device admin app.\""));
        root.addView(permissionRow("Display over other apps (required)",
                Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this),
                this::requestOverlayPermission,
                R.drawable.hint_overlay,
                "A system screen like this will appear — turn on \"Allow display over other apps.\""));
        root.addView(permissionRow("Notification access (optional — pauses video/audio on lock)",
                notificationAccessGranted(),
                () -> startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)),
                R.drawable.hint_notification,
                "A system screen like this will appear — turn on \"Allow notification access.\""));

        if (reviewingPermissions) {
            Button done = new Button(this);
            done.setText("Done");
            done.setOnClickListener(v -> {
                reviewingPermissions = false;
                currentStage = null; // force onResume to recompute the real stage
                onResume();
            });
            root.addView(done);
        } else {
            root.addView(muted("Moves on automatically once both required permissions are granted."));
        }

        setContentView(scrollable(root));
    }

    private LinearLayout permissionRow(String label, boolean granted, Runnable onGrant,
            int hintImageRes, String hintCaption) {
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(0, 16, 0, 16);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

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
        container.addView(row);

        if (!granted) {
            container.addView(collapsibleHint(hintImageRes, hintCaption));
        }
        return container;
    }

    /** Collapsed by default — a "Show me how" toggle that reveals a real
     * screenshot of the system screen the parent is about to see. */
    private LinearLayout collapsibleHint(int imageRes, String caption) {
        LinearLayout hintBlock = new LinearLayout(this);
        hintBlock.setOrientation(LinearLayout.VERTICAL);

        TextView toggle = new TextView(this);
        toggle.setText("Show me how  ▾");
        toggle.setTextColor(Color.parseColor("#2563EB"));
        toggle.setPadding(0, 4, 0, 4);
        hintBlock.addView(toggle);

        ImageView image = new ImageView(this);
        image.setImageResource(imageRes);
        image.setAdjustViewBounds(true);
        image.setVisibility(View.GONE);
        LinearLayout.LayoutParams imageParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        imageParams.topMargin = 8;
        hintBlock.addView(image, imageParams);

        TextView captionText = new TextView(this);
        captionText.setText(caption);
        captionText.setTextColor(Color.DKGRAY);
        captionText.setTextSize(13);
        captionText.setPadding(0, 8, 0, 0);
        captionText.setVisibility(View.GONE);
        hintBlock.addView(captionText);

        toggle.setOnClickListener(v -> {
            boolean expanding = image.getVisibility() == View.GONE;
            image.setVisibility(expanding ? View.VISIBLE : View.GONE);
            captionText.setVisibility(expanding ? View.VISIBLE : View.GONE);
            toggle.setText(expanding ? "Hide  ▴" : "Show me how  ▾");
        });
        return hintBlock;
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

    // ---- Screen: Intro tour (first run only, skippable) ----

    private static final int[] INTRO_ICONS = {
            R.drawable.ic_intro_welcome, R.drawable.ic_intro_permissions,
            R.drawable.ic_intro_webadmin, R.drawable.ic_intro_done,
    };
    private static final String[] INTRO_HEADINGS = {
            "Welcome to Screen Locker", "Two steps on this tablet",
            "Finish on the web", "You're all set",
    };
    private static final String[] INTRO_BODIES = {
            "Set healthy screen-time limits for a kid's tablet — a daily schedule, "
                    + "quick manual locks, and a way back in if a password gets forgotten.",
            "Next, grant Device Admin and \"display over other apps\" — that's what lets "
                    + "the lock screen actually take over the tablet.",
            "Everything else — the schedule, how the lock screen looks, recovery email, "
                    + "the admin password — gets set up from a browser on your phone or "
                    + "computer, once this tablet shows you an address to open.",
            "That's the whole tour. Let's grant those two permissions.",
    };

    private void showIntroPage() {
        LinearLayout root = column();

        Button skip = new Button(this);
        skip.setText("Skip");
        LinearLayout.LayoutParams skipParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        skipParams.gravity = Gravity.END;
        skip.setOnClickListener(v -> finishTour());
        root.addView(skip, skipParams);

        ImageView icon = new ImageView(this);
        icon.setImageResource(INTRO_ICONS[introPage]);
        LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(dp(120), dp(120));
        iconParams.gravity = Gravity.CENTER_HORIZONTAL;
        iconParams.topMargin = dp(16);
        iconParams.bottomMargin = dp(24);
        root.addView(icon, iconParams);

        TextView heading = heading(INTRO_HEADINGS[introPage]);
        heading.setGravity(Gravity.CENTER);
        root.addView(heading);

        TextView body = muted(INTRO_BODIES[introPage]);
        body.setGravity(Gravity.CENTER);
        root.addView(body);

        LinearLayout dots = new LinearLayout(this);
        dots.setOrientation(LinearLayout.HORIZONTAL);
        dots.setGravity(Gravity.CENTER_HORIZONTAL);
        for (int i = 0; i < INTRO_HEADINGS.length; i++) {
            View dot = new View(this);
            dot.setBackgroundColor(i == introPage ? Color.parseColor("#2563EB") : Color.LTGRAY);
            LinearLayout.LayoutParams dotParams = new LinearLayout.LayoutParams(dp(8), dp(8));
            dotParams.setMargins(dp(4), dp(16), dp(4), dp(16));
            dots.addView(dot, dotParams);
        }
        LinearLayout.LayoutParams dotsParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        dotsParams.gravity = Gravity.CENTER_HORIZONTAL;
        root.addView(dots, dotsParams);

        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        if (introPage > 0) {
            Button back = new Button(this);
            back.setText("Back");
            back.setOnClickListener(v -> {
                introPage--;
                showIntroPage();
            });
            nav.addView(back);
        }
        Button next = new Button(this);
        boolean lastPage = introPage == INTRO_HEADINGS.length - 1;
        next.setText(lastPage ? "Get Started" : "Next");
        next.setOnClickListener(v -> {
            if (lastPage) {
                finishTour();
            } else {
                introPage++;
                showIntroPage();
            }
        });
        nav.addView(next);
        LinearLayout.LayoutParams navParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        navParams.gravity = Gravity.CENTER_HORIZONTAL;
        root.addView(nav, navParams);

        setContentView(scrollable(root));
    }

    private int dp(int value) {
        float density = getResources().getDisplayMetrics().density;
        return Math.round(value * density);
    }

    // ---- Screen: Connect (finish setup from a browser) ----

    private void showConnectScreen() {
        ContextCompat.startForegroundService(this, new Intent(this, WebServerService.class));

        // One-time setup code (P2 #20/2.6): without this, whoever is first to
        // open the tablet's IP on the Wi-Fi network gets to set the admin
        // password, not necessarily the parent holding the tablet.
        if (store.getSetupCode() == null) {
            store.setSetupCode(String.format(java.util.Locale.US, "%06d",
                    new java.security.SecureRandom().nextInt(1_000_000)));
        }

        LinearLayout root = column();

        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.ic_intro_webadmin);
        LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(dp(120), dp(120));
        iconParams.gravity = Gravity.CENTER_HORIZONTAL;
        iconParams.bottomMargin = dp(24);
        root.addView(icon, iconParams);

        TextView heading = heading("Finish setup on the web");
        heading.setGravity(Gravity.CENTER);
        root.addView(heading);

        root.addView(muted("Open this address from a phone, tablet, or computer on the "
                + "same Wi-Fi network to set the admin password and finish setup. This "
                + "screen will move on by itself the moment that's done."));

        connectAddressText = new TextView(this);
        connectAddressText.setTextSize(18);
        connectAddressText.setGravity(Gravity.CENTER);
        connectAddressText.setPadding(0, 16, 0, 16);
        root.addView(connectAddressText);

        root.addView(muted("The page will ask for this one-time setup code:"));
        TextView codeText = new TextView(this);
        codeText.setText(store.getSetupCode());
        codeText.setTextSize(28);
        codeText.setTypeface(android.graphics.Typeface.MONOSPACE);
        codeText.setGravity(Gravity.CENTER);
        codeText.setPadding(0, 8, 0, 16);
        root.addView(codeText);

        setContentView(scrollable(root));
        pollConnectScreen(connectAddressText);
    }

    private void pollConnectScreen(TextView addressText) {
        if (currentStage != Stage.CONNECT || addressText == null) return;
        if (store.isPasswordSet()) {
            currentStage = null; // force onResume to rebuild into Home
            onResume();
            return;
        }
        String addr = WebServerService.getBoundAddress();
        addressText.setText(addr != null ? WebServerService.formatAddresses() : "Starting web admin panel…");
        connectPoll.postDelayed(() -> pollConnectScreen(addressText), 1500);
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
            // Indefinite (minutes=0) — matches the web dashboard/local Admin
            // panel's "Lock now" with no duration, not whatever timer (if
            // any) was left over from a previous lock. Keeps whatever quick
            // lock text was last set (null here), same as before.
            LockController.lockNow(this, null, 0);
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
        if (store.isWebServerDisabled()) {
            // 3.9: parent turned it off on purpose — don't loop forever trying
            // to "fix" a null address that's never coming back on its own.
            homeStatusText.setText("Status: active\nWeb admin panel: disabled "
                    + "(turn back on from the Admin panel on this tablet)");
            return;
        }
        String addr = WebServerService.getBoundAddress();
        if (addr == null) {
            // Covers the case where boot already happened but the server didn't
            // come up yet (e.g. Wi-Fi wasn't ready) — the other half of this
            // safety net is SystemEventReceiver starting it directly on BOOT_COMPLETED.
            ContextCompat.startForegroundService(this, new Intent(this, WebServerService.class));
            homeStatusText.postDelayed(this::refreshHomeStatus, 800);
            homeStatusText.setText("Status: active\nStarting web admin panel…");
            return;
        }
        homeStatusText.setText("Status: active\nWeb admin panel: " + WebServerService.formatAddresses());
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

    @Override
    protected void onPause() {
        super.onPause();
        connectPoll.removeCallbacksAndMessages(null);
    }
}

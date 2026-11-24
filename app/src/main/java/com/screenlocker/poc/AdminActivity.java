package com.screenlocker.poc;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Local admin panel (spec 4.3) — reachable only via the hidden recovery
 * gesture + math challenge, no separate PIN. Same core actions as the web
 * dashboard, but calls SettingsStore/ScheduleEnforcer directly since it runs
 * in-process (no HTTP involved at all, independent of WebServerService —
 * this is what keeps it working even when the web panel is disabled, spec 3.9).
 */
public class AdminActivity extends Activity {

    private static final int[] BG_COLORS =
            {android.graphics.Color.BLACK, 0xFF0D1B2A, 0xFF1A1A2E};
    private static final String[] BG_NAMES = {"Black", "Navy", "Midnight"};
    private static final int[] TEXT_COLORS =
            {android.graphics.Color.WHITE, android.graphics.Color.LTGRAY, android.graphics.Color.YELLOW};
    private static final String[] TEXT_NAMES = {"White", "Light gray", "Yellow"};
    private static final String[] FONTS = {"default", "sans", "serif", "monospace"};
    private static final String[] FONT_NAMES = {"Default", "Sans", "Serif", "Monospace"};

    private SettingsStore store;
    private TextView statusText;
    private EditText quickLockInput;
    private EditText quickLockMinutesInput;
    private EditText bonusInput;
    private Button bgButton;
    private Button textColorButton;
    private Button fontButton;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        store = new SettingsStore(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = 32;
        root.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(this);
        title.setText("Admin panel");
        title.setTextSize(22);
        root.addView(title);

        statusText = new TextView(this);
        statusText.setPadding(0, 16, 0, 16);
        root.addView(statusText);

        root.addView(sectionLabel("Quick lock"));
        quickLockInput = new EditText(this);
        quickLockInput.setHint("Message shown on the lock screen");
        quickLockInput.setText(store.getQuickLockText());
        root.addView(quickLockInput);
        quickLockMinutesInput = new EditText(this);
        quickLockMinutesInput.setHint("Duration in minutes (optional — blank = until next scheduled time)");
        root.addView(quickLockMinutesInput);
        LinearLayout quickLockRow = new LinearLayout(this);
        Button lockNow = new Button(this);
        lockNow.setText("Lock now");
        lockNow.setOnClickListener(v -> {
            String text = quickLockInput.getText().toString();
            if (!text.trim().isEmpty()) store.setQuickLockText(text);
            store.setForcedLock(true);
            int minutes;
            try {
                minutes = Integer.parseInt(quickLockMinutesInput.getText().toString().trim());
            } catch (NumberFormatException e) {
                minutes = 0;
            }
            minutes = Math.max(0, Math.min(minutes, 24 * 60));
            // See AdminWebServer.handleQuickLock for why this isn't just 0.
            Long nextWindowStart = ScheduleChecker.computeNextAllowedWindowStartMillis(this);
            store.setForcedLockUntil(minutes > 0 ? System.currentTimeMillis() + minutes * 60_000L
                    : (nextWindowStart != null ? nextWindowStart : 0));
            ScheduleEnforcer.enforceNow(this);
            refreshStatus();
        });
        Button unlock = new Button(this);
        unlock.setText("Unlock");
        unlock.setOnClickListener(v -> {
            store.setForcedLock(false);
            store.setForcedLockUntil(0);
            ScheduleEnforcer.enforceNow(this);
            refreshStatus();
        });
        LinearLayout templatesRow = new LinearLayout(this);
        for (String template : store.getQuickLockTemplates()) {
            Button templateBtn = new Button(this);
            templateBtn.setText(template);
            templateBtn.setOnClickListener(v -> quickLockInput.setText(template));
            templatesRow.addView(templateBtn);
        }
        root.addView(templatesRow);
        quickLockRow.addView(lockNow);
        quickLockRow.addView(unlock);
        root.addView(quickLockRow);

        root.addView(sectionLabel("Lock screen appearance"));
        bgButton = new Button(this);
        bgButton.setOnClickListener(v -> {
            int next = (indexOf(BG_COLORS, store.getLockBgColor()) + 1) % BG_COLORS.length;
            store.setLockAppearance(BG_COLORS[next], store.getLockTextColor(), store.getLockFont());
            refreshAppearanceButtons();
        });
        root.addView(bgButton);
        textColorButton = new Button(this);
        textColorButton.setOnClickListener(v -> {
            int next = (indexOf(TEXT_COLORS, store.getLockTextColor()) + 1) % TEXT_COLORS.length;
            store.setLockAppearance(store.getLockBgColor(), TEXT_COLORS[next], store.getLockFont());
            refreshAppearanceButtons();
        });
        root.addView(textColorButton);
        fontButton = new Button(this);
        fontButton.setOnClickListener(v -> {
            int next = (indexOf(FONTS, store.getLockFont()) + 1) % FONTS.length;
            store.setLockAppearance(store.getLockBgColor(), store.getLockTextColor(), FONTS[next]);
            refreshAppearanceButtons();
        });
        root.addView(fontButton);

        root.addView(sectionLabel("Bonus time"));
        bonusInput = new EditText(this);
        bonusInput.setText("30");
        bonusInput.setHint("minutes");
        root.addView(bonusInput);
        Button grantBonus = new Button(this);
        grantBonus.setText("Grant bonus time");
        grantBonus.setOnClickListener(v -> {
            int minutes;
            try {
                minutes = Integer.parseInt(bonusInput.getText().toString().trim());
            } catch (NumberFormatException e) {
                minutes = 0;
            }
            minutes = Math.max(0, Math.min(minutes, 24 * 60));
            store.setBonusUntil(System.currentTimeMillis() + minutes * 60_000L);
            if (minutes > 0) {
                // Bonus time means "let them in right now" — release an active
                // forced/quick lock (3.3) too, not just the schedule.
                store.setForcedLock(false);
                store.setForcedLockUntil(0);
            }
            ScheduleEnforcer.enforceNow(this);
            refreshStatus();
        });
        root.addView(grantBonus);

        root.addView(sectionLabel("App permissions"));
        Button reviewPermissionsBtn = new Button(this);
        reviewPermissionsBtn.setText("Review app permissions");
        reviewPermissionsBtn.setOnClickListener(v -> {
            Intent intent = new Intent(this, MainActivity.class);
            intent.putExtra(MainActivity.EXTRA_REVIEW_PERMISSIONS, true);
            intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            startActivity(intent);
            finish();
        });
        root.addView(reviewPermissionsBtn);

        root.addView(sectionLabel("Hand off to someone else"));
        Button disableAllBtn = new Button(this);
        disableAllBtn.setOnClickListener(v -> {
            boolean disable = !store.isDisabledAll();
            store.setDisabledAll(disable);
            if (disable) {
                // "Disable everything" (3.8) promises to lift every restriction,
                // including an active forced/quick lock (3.3), not just the schedule.
                store.setForcedLock(false);
                store.setForcedLockUntil(0);
            }
            ScheduleEnforcer.enforceNow(this);
            refreshStatus();
        });
        root.addView(disableAllBtn);
        this.disableAllButton = disableAllBtn;

        root.addView(sectionLabel("Web admin panel (network access)"));
        TextView webAddr = new TextView(this);
        root.addView(webAddr);
        this.webAddressText = webAddr;
        LinearLayout webRow = new LinearLayout(this);
        Button startWeb = new Button(this);
        startWeb.setText("Start web server");
        startWeb.setOnClickListener(v -> {
            store.setWebServerDisabled(false);
            startService(new Intent(this, WebServerService.class));
            root.postDelayed(this::refreshStatus, 800);
        });
        Button stopWeb = new Button(this);
        stopWeb.setText("Stop web server");
        stopWeb.setOnClickListener(v -> {
            store.setWebServerDisabled(true);
            stopService(new Intent(this, WebServerService.class));
            refreshStatus();
        });
        webRow.addView(startWeb);
        webRow.addView(stopWeb);
        root.addView(webRow);

        root.addView(sectionLabel("Danger zone"));
        Button factoryResetBtn = new Button(this);
        factoryResetBtn.setText("Factory reset");
        factoryResetBtn.setTextColor(android.graphics.Color.WHITE);
        factoryResetBtn.setBackgroundColor(0xFFDC2626);
        factoryResetBtn.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("Factory reset?")
                .setMessage("Wipes every setting this app has stored — password, schedule, templates, "
                        + "appearance, recovery email, everything — and returns to first-time setup. "
                        + "Device Admin and overlay permissions are not affected. This cannot be undone.")
                .setPositiveButton("Reset", (dialog, which) -> {
                    store.factoryReset();
                    ScheduleEnforcer.enforceNow(this);
                    finish();
                })
                .setNegativeButton("Cancel", null)
                .show());
        root.addView(factoryResetBtn);

        Button close = new Button(this);
        close.setText("Close admin panel");
        close.setOnClickListener(v -> finish());
        LinearLayout.LayoutParams closeParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        closeParams.topMargin = 32;
        closeParams.gravity = Gravity.CENTER;
        root.addView(close, closeParams);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);

        refreshStatus();
    }

    private Button disableAllButton;
    private TextView webAddressText;

    private TextView sectionLabel(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(16);
        tv.setPadding(0, 24, 0, 4);
        return tv;
    }

    private void refreshAppearanceButtons() {
        int bgIdx = indexOf(BG_COLORS, store.getLockBgColor());
        int textIdx = indexOf(TEXT_COLORS, store.getLockTextColor());
        bgButton.setText("Background: " + (bgIdx >= 0 ? BG_NAMES[bgIdx] : "Custom") + " (tap to change)");
        textColorButton.setText("Text color: " + (textIdx >= 0 ? TEXT_NAMES[textIdx] : "Custom") + " (tap to change)");
        fontButton.setText("Font: " + FONT_NAMES[indexOf(FONTS, store.getLockFont())] + " (tap to change)");
    }

    /** -1 means "not one of the presets" — e.g. set via the web UI's free color picker. */
    private static int indexOf(int[] arr, int value) {
        for (int i = 0; i < arr.length; i++) if (arr[i] == value) return i;
        return -1;
    }

    private static int indexOf(String[] arr, String value) {
        for (int i = 0; i < arr.length; i++) if (arr[i].equals(value)) return i;
        return 0;
    }

    private void refreshStatus() {
        boolean disabled = store.isDisabledAll();
        boolean forced = store.isForcedLock();
        boolean scheduleLocked = ScheduleChecker.isLockedNow(this);
        long forcedLockUntil = store.getForcedLockUntil();
        String quickLockStatus = !forced ? "none"
                : (forcedLockUntil > System.currentTimeMillis()
                        ? "until " + new java.util.Date(forcedLockUntil)
                        : "until next scheduled time");
        statusText.setText("Restrictions: " + (disabled ? "DISABLED" : "active")
                + "\nCurrently locked: " + (scheduleLocked || forced)
                + "\nQuick lock: " + quickLockStatus
                + "\nBonus until: " + (store.getBonusUntil() > System.currentTimeMillis()
                ? new java.util.Date(store.getBonusUntil()) : "none"));
        disableAllButton.setText(disabled ? "Re-enable restrictions" : "Disable everything");
        String addr = WebServerService.getBoundAddress();
        webAddressText.setText(addr != null ? "Currently running at " + WebServerService.formatAddresses() : "Currently stopped");
        refreshAppearanceButtons();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStatus();
    }

    @Override
    protected void onStop() {
        super.onStop();
        // Leaving this screen at all — the explicit "Close admin panel"
        // button, but just as much Home or Recents — must restore the
        // overlay if still needed. onDestroy() alone missed this: Home/
        // Recents only triggers onStop(), and an Activity backgrounded that
        // way can sit there for a long time (or outlive the whole session)
        // without onDestroy() ever running, leaving the tablet unlocked.
        ScheduleEnforcer.enforceNow(this);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        // Belt and suspenders — onStop() already re-evaluated lock state;
        // this just covers it again on the rarer path that destroys without
        // a preceding stop.
        ScheduleEnforcer.enforceNow(this);
    }
}

package com.screenlocker.poc;

import android.app.Activity;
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
    private SettingsStore store;
    private TextView statusText;
    private EditText quickLockInput;
    private EditText bonusInput;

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
        LinearLayout quickLockRow = new LinearLayout(this);
        Button lockNow = new Button(this);
        lockNow.setText("Lock now");
        lockNow.setOnClickListener(v -> {
            String text = quickLockInput.getText().toString();
            if (!text.trim().isEmpty()) store.setQuickLockText(text);
            store.setForcedLock(true);
            ScheduleEnforcer.enforceNow(this);
            refreshStatus();
        });
        Button unlock = new Button(this);
        unlock.setText("Unlock");
        unlock.setOnClickListener(v -> {
            store.setForcedLock(false);
            ScheduleEnforcer.enforceNow(this);
            refreshStatus();
        });
        quickLockRow.addView(lockNow);
        quickLockRow.addView(unlock);
        root.addView(quickLockRow);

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
            ScheduleEnforcer.enforceNow(this);
            refreshStatus();
        });
        root.addView(grantBonus);

        root.addView(sectionLabel("Hand off to someone else"));
        Button disableAllBtn = new Button(this);
        disableAllBtn.setOnClickListener(v -> {
            store.setDisabledAll(!store.isDisabledAll());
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
            startService(new Intent(this, WebServerService.class));
            root.postDelayed(this::refreshStatus, 800);
        });
        Button stopWeb = new Button(this);
        stopWeb.setText("Stop web server");
        stopWeb.setOnClickListener(v -> {
            stopService(new Intent(this, WebServerService.class));
            refreshStatus();
        });
        webRow.addView(startWeb);
        webRow.addView(stopWeb);
        root.addView(webRow);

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

    private void refreshStatus() {
        boolean disabled = store.isDisabledAll();
        boolean forced = store.isForcedLock();
        boolean scheduleLocked = ScheduleChecker.isLockedNow(this);
        statusText.setText("Restrictions: " + (disabled ? "DISABLED" : "active")
                + "\nCurrently locked: " + (scheduleLocked || forced)
                + "\nBonus until: " + (store.getBonusUntil() > System.currentTimeMillis()
                ? new java.util.Date(store.getBonusUntil()) : "none"));
        disableAllButton.setText(disabled ? "Re-enable restrictions" : "Disable everything");
        String addr = WebServerService.getBoundAddress();
        webAddressText.setText(addr != null ? "Currently running at http://" + addr : "Currently stopped");
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStatus();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        // Re-evaluate lock state on the way out — restores the overlay if
        // still needed, or leaves it off if this session changed that.
        ScheduleEnforcer.enforceNow(this);
    }
}

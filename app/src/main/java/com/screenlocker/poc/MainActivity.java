package com.screenlocker.poc;

import android.app.Activity;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.app.NotificationManagerCompat;

public class MainActivity extends Activity {

    private DevicePolicyManager dpm;
    private ComponentName adminComponent;
    private TextView statusText;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        dpm = (DevicePolicyManager) getSystemService(DEVICE_POLICY_SERVICE);
        adminComponent = new ComponentName(this, LockDeviceAdminReceiver.class);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        int pad = 32;
        root.setPadding(pad, pad, pad, pad);

        statusText = new TextView(this);
        root.addView(statusText);

        root.addView(makeButton("1. Request Device Admin", v -> requestDeviceAdmin()));
        root.addView(makeButton("2. Request Overlay Permission", v -> requestOverlayPermission()));
        root.addView(makeButton("2b. Request Notification Access (for media pause)", v ->
                startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))));
        root.addView(makeButton("3. Start Lock Overlay + Audio Focus", v ->
                startService(new Intent(this, OverlayService.class))));
        root.addView(makeButton("4. Stop Lock Overlay", v ->
                stopService(new Intent(this, OverlayService.class))));
        root.addView(makeButton("5. Start Web Server", v -> {
            startService(new Intent(this, WebServerService.class));
            root.postDelayed(this::updateStatus, 500);
        }));
        root.addView(makeButton("6. Stop Web Server", v -> {
            stopService(new Intent(this, WebServerService.class));
            updateStatus();
        }));
        root.addView(makeButton("Refresh status", v -> updateStatus()));

        setContentView(root);
        updateStatus();
    }

    private Button makeButton(String label, android.view.View.OnClickListener listener) {
        Button b = new Button(this);
        b.setText(label);
        b.setOnClickListener(listener);
        return b;
    }

    private void requestDeviceAdmin() {
        if (!dpm.isAdminActive(adminComponent)) {
            Intent intent = new Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN);
            intent.putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, adminComponent);
            intent.putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                    "PoC: test Device Admin activation on this OS/device.");
            startActivity(intent);
        } else {
            updateStatus();
        }
    }

    private void requestOverlayPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                && !Settings.canDrawOverlays(this)) {
            Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName()));
            startActivity(intent);
        } else {
            updateStatus();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateStatus();
    }

    private void updateStatus() {
        boolean adminActive = dpm.isAdminActive(adminComponent);
        boolean canOverlay = Build.VERSION.SDK_INT < Build.VERSION_CODES.M
                || Settings.canDrawOverlays(this);
        boolean notifAccess = NotificationManagerCompat.getEnabledListenerPackages(this)
                .contains(getPackageName());
        String webAddress = WebServerService.getBoundAddress();
        statusText.setText("Device Admin active: " + adminActive
                + "\nOverlay permission: " + canOverlay
                + "\nNotification access: " + notifAccess
                + "\nWeb server: " + (webAddress != null ? "http://" + webAddress : "stopped"));
    }
}

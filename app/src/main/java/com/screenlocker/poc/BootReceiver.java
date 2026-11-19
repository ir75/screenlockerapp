package com.screenlocker.poc;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import androidx.core.content.ContextCompat;

/**
 * Restores schedule-correct lock state after a reboot (closes the "just
 * reboot to escape" gap), and brings the web admin panel back up on its own
 * — without this, remote access was dead until someone opened the app and
 * tapped a button. Gated on isPasswordSet() so an unconfigured install never
 * exposes a passwordless server.
 */
public class BootReceiver extends BroadcastReceiver {
    private static final String TAG = "BootReceiver";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) {
            Log.i(TAG, "BOOT_COMPLETED received — evaluating schedule");
            ScheduleEnforcer.enforceNow(context);

            if (new SettingsStore(context).isPasswordSet()) {
                Log.i(TAG, "Starting web server after boot");
                ContextCompat.startForegroundService(context, new Intent(context, WebServerService.class));
            }
        }
    }
}

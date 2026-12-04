package com.screenlocker.poc;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import androidx.core.content.ContextCompat;

/**
 * Restores schedule-correct lock state (and brings the web admin panel back
 * up) after any event that could otherwise leave the pending schedule alarm
 * stale or the lock state wrong until the next unrelated action:
 * - BOOT_COMPLETED: closes the "just reboot to escape" gap.
 * - MY_PACKAGE_REPLACED: an app update kills the running web server the same
 *   way a reboot does, and ScheduleAlarmReceiver's old PendingIntent no
 *   longer matches anything the OS will actually fire.
 * - TIME_SET / TIMEZONE_CHANGED: the clock the schedule alarm was computed
 *   against just moved (manually, or by travel/DST), so the previously
 *   scheduled boundary may now be hours wrong in either direction — e.g. the
 *   tablet would stay locked/unlocked past its real boundary until the next
 *   incidental enforceNow() call.
 * All four funnel into the same enforceNow(), which both re-evaluates lock
 * state against the current clock and reschedules the next alarm from it —
 * exactly the fix each of these cases needs.
 */
public class SystemEventReceiver extends BroadcastReceiver {
    private static final String TAG = "SystemEventReceiver";

    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        Log.i(TAG, "Received " + action + " — evaluating schedule");
        ScheduleEnforcer.enforceNow(context);

        boolean mayNeedWebServerRestart = Intent.ACTION_BOOT_COMPLETED.equals(action)
                || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action);
        if (mayNeedWebServerRestart && new SettingsStore(context).isPasswordSet()) {
            Log.i(TAG, "Starting web server after " + action);
            ContextCompat.startForegroundService(context, new Intent(context, WebServerService.class));
        }

        // Same two events kill UsageTrackingService's registered receiver the
        // same way they kill the web server — restart it too, if the parent
        // has it turned on.
        if (mayNeedWebServerRestart && new SettingsStore(context).isUsageTrackingEnabled()) {
            Log.i(TAG, "Starting usage tracking after " + action);
            ContextCompat.startForegroundService(context, new Intent(context, UsageTrackingService.class));
        }

        // An app update (MY_PACKAGE_REPLACED) resets every <activity-alias>
        // back to its manifest-declared enabled state, which would silently
        // revert a parent's chosen launcher icon back to the default on every
        // update unless re-applied here from the saved preference.
        if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
            IconManager.setIcon(context, new SettingsStore(context).getAppIcon());
        }
    }
}

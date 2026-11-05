package com.screenlocker.poc;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import androidx.core.content.ContextCompat;

/**
 * PoC only: unconditionally restarts the lock overlay after boot, to prove
 * the mechanism survives a reboot. A production build would instead check
 * the current schedule (via DevicePolicyManager-independent persisted state)
 * and only start OverlayService if "now" falls outside the allowed window.
 */
public class BootReceiver extends BroadcastReceiver {
    private static final String TAG = "BootReceiver";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) {
            Log.i(TAG, "BOOT_COMPLETED received — restarting OverlayService (PoC: unconditional)");
            ContextCompat.startForegroundService(context, new Intent(context, OverlayService.class));
        }
    }
}

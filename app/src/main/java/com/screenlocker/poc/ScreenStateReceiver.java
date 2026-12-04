package com.screenlocker.poc;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Feeds SettingsStore's usage-tracking accumulator from the screen's real
 * on/off state — deliberately not UsageStatsManager, since what was asked
 * for is "screen lit", not "user tapped something", and that avoids a
 * separate permission the parent would otherwise have to grant by hand.
 * ACTION_SCREEN_ON/OFF are implicit broadcasts Android 8+ only delivers to a
 * receiver registered at runtime (Context.registerReceiver), never one
 * declared in AndroidManifest.xml — see UsageTrackingService, which is what
 * actually registers this.
 */
public class ScreenStateReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        SettingsStore store = new SettingsStore(context);
        long now = System.currentTimeMillis();
        String action = intent.getAction();
        if (Intent.ACTION_SCREEN_ON.equals(action)) {
            store.recordScreenOn(now);
        } else if (Intent.ACTION_SCREEN_OFF.equals(action)) {
            store.recordScreenOff(now);
        }
    }
}

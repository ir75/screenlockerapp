package com.screenlocker.poc;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/**
 * Schedules a one-shot retry for the pending-email queue (spec 4.1-4.3:
 * send immediately if there's internet, otherwise as soon as connectivity
 * returns). Not time-critical, so a plain inexact alarm is enough — no
 * SCHEDULE_EXACT_ALARM concerns, lower battery impact than polling.
 */
public class EmailRetryScheduler {
    private static final int REQUEST_CODE = 200;
    private static final long RETRY_DELAY_MS = 2 * 60_000L;

    public static void scheduleRetry(Context context) {
        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;

        Intent intent = new Intent(context, EmailRetryReceiver.class);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT
                | (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ? PendingIntent.FLAG_IMMUTABLE : 0);
        PendingIntent pi = PendingIntent.getBroadcast(context, REQUEST_CODE, intent, flags);

        long triggerAt = System.currentTimeMillis() + RETRY_DELAY_MS;
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi);
    }
}

package com.screenlocker.poc;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.util.Log;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

import androidx.core.content.ContextCompat;

/**
 * Single source of truth for "should the tablet be locked right now".
 * Called from: SystemEventReceiver, ScheduleAlarmReceiver, and the web UI's
 * quick-lock/unlock/bonus actions — so every entry point agrees, and the
 * next alarm always gets rescheduled no matter who triggered the change.
 */
public class ScheduleEnforcer {
    private static final String TAG = "ScheduleEnforcer";
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm");

    public static void enforceNow(Context context) {
        SettingsStore store = new SettingsStore(context);
        // NOTE: releasing an active forced lock when "Disable everything" (3.8) or
        // bonus time (3.2) is granted happens at the call sites that grant those
        // (handleDisableAll/handleBonus and their AdminActivity equivalents), not
        // here — doing it here would also fire on every later enforceNow() call
        // (e.g. a fresh "Lock tablet now" while a bonus window is still open) and
        // immediately undo a forced lock the parent just explicitly set.
        // A timed quick-lock (3.3 extension) releases itself here once its
        // own timer runs out — unlike disable-all/bonus above, this isn't
        // triggered by an unrelated action, just the lock's own expiry, so
        // it's safe to check on every enforceNow() call without re-clearing
        // a lock the parent only just set.
        long forcedLockUntil = store.getForcedLockUntil();
        if (store.isForcedLock() && forcedLockUntil > 0 && System.currentTimeMillis() >= forcedLockUntil) {
            store.setForcedLock(false);
            store.setForcedLockUntil(0);
        }

        boolean scheduleLocked = ScheduleChecker.isLockedNow(context);
        boolean forced = store.isForcedLock();

        if (scheduleLocked || forced) {
            String forcedMessage = forced ? store.getQuickLockText() : null;
            String standardMessage = forced
                    ? describeForcedLockFollowUp(context, store, forcedLockUntil)
                    : store.getScheduleLockText() + "\n" + describeUnlockTime(context,
                            ScheduleChecker.computeNextScheduleBoundaryMillis(context, LocalDateTime.now()));
            Intent intent = new Intent(context, OverlayService.class);
            if (forcedMessage != null) intent.putExtra(OverlayService.EXTRA_FORCED_MESSAGE, forcedMessage);
            intent.putExtra(OverlayService.EXTRA_STANDARD_MESSAGE, standardMessage);
            ContextCompat.startForegroundService(context, intent);
            Log.i(TAG, "enforceNow: LOCKED (schedule=" + scheduleLocked + ", forced=" + forced + ")");
        } else {
            context.stopService(new Intent(context, OverlayService.class));
            Log.i(TAG, "enforceNow: unlocked");
        }

        scheduleNextAlarm(context);
    }

    private static String describeUnlockTime(Context context, long boundaryMillis) {
        String time = Instant.ofEpochMilli(boundaryMillis).atZone(ZoneId.systemDefault())
                .format(TIME_FMT);
        return Localization.tr(context, R.string.lock_back_at, time);
    }

    /**
     * What (if anything) to say about the schedule while a quick/forced lock
     * is showing. A quick lock's own countdown already covers "how much
     * longer" — the schedule-text line underneath should only add real
     * information: if the schedule will ALSO be locked the moment this
     * quick lock ends, preview that (same "Screen is locked / Back at
     * HH:MM" a plain schedule lock would show); if the tablet would
     * actually be free once this quick lock ends, saying "back at X" about
     * some unrelated future schedule boundary would just be misleading, so
     * say nothing (OverlayService falls back to a generic "LOCKED" line).
     */
    static String describeForcedLockFollowUp(Context context, SettingsStore store, long forcedLockUntil) {
        if (forcedLockUntil <= 0) {
            // No known end (no schedule to resolve "until next scheduled
            // unlock" against, LockController.lockNow) — nothing to preview.
            return "";
        }
        LocalDateTime forcedEnd = Instant.ofEpochMilli(forcedLockUntil)
                .atZone(ZoneId.systemDefault()).toLocalDateTime();
        if (!ScheduleChecker.isLockedAt(context, forcedEnd)) {
            return "";
        }
        long boundary = ScheduleChecker.computeNextScheduleBoundaryMillis(context, forcedEnd);
        return store.getScheduleLockText() + "\n" + describeUnlockTime(context, boundary);
    }

    public static void scheduleNextAlarm(Context context) {
        long nextBoundary = ScheduleChecker.computeNextBoundaryMillis(context);
        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;

        Intent intent = new Intent(context, ScheduleAlarmReceiver.class);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT
                | (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ? PendingIntent.FLAG_IMMUTABLE : 0);
        PendingIntent pi = PendingIntent.getBroadcast(context, AppIds.REQUEST_CODE_SCHEDULE_ALARM, intent, flags);

        // +1s so we land just after the boundary, not exactly on/before it.
        long triggerAt = nextBoundary + 1000;
        boolean canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S
                || am.canScheduleExactAlarms();
        if (canExact) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi);
        } else {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi);
        }
        Log.i(TAG, "Next schedule alarm at " + Instant.ofEpochMilli(triggerAt)
                .atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))
                + " (exact=" + canExact + ")");
    }
}

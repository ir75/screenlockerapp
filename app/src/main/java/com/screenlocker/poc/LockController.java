package com.screenlocker.poc;

import android.content.Context;

/**
 * Shared quick-lock (spec 3.3) state changes — previously duplicated across
 * the web dashboard, the local Admin panel, and the tablet's Home screen,
 * which is exactly how the forcedLockUntil-computation bug (SPEC 5.26) could
 * have been fixed in one of the three and left stale in the other two.
 *
 * Callers are still responsible for calling ScheduleEnforcer.enforceNow()
 * afterward — these methods only change persisted state, matching every
 * other action in this codebase (quicklock/bonus/disable-all/schedule-save),
 * none of which hide that call inside a shared helper.
 */
public class LockController {
    private LockController() {
    }

    /**
     * minutes <= 0 means "until the next scheduled unlock" (spec 3.3),
     * resolved to a real timestamp now so the existing timed auto-release in
     * ScheduleEnforcer.enforceNow() can clear it — not a bare flag nothing
     * could ever safely auto-clear. Stays manual-only (0) if no day has a
     * schedule at all, i.e. there's no scheduled unlock to wait for.
     */
    public static void lockNow(Context context, String text, int minutesRaw) {
        SettingsStore store = new SettingsStore(context);
        if (text != null && !text.trim().isEmpty()) {
            store.setQuickLockText(text);
        }
        // A quick lock is an explicit, immediate "lock the tablet now" — any
        // bonus time still running would otherwise keep ScheduleEnforcer from
        // actually locking (bonus overrides schedule, same mechanism
        // unlockOverridingSchedule() grants below), so it must be cleared too,
        // mirroring how granting bonus already clears a forced lock.
        store.setBonusUntil(0);
        store.setForcedLock(true);
        int minutes = Math.max(0, Math.min(minutesRaw, 24 * 60));
        Long nextWindowStart = ScheduleChecker.computeNextAllowedWindowStartMillis(context);
        store.setForcedLockUntil(minutes > 0
                ? System.currentTimeMillis() + minutes * 60_000L
                : (nextWindowStart != null ? nextWindowStart : 0));
    }

    /** Releases an active quick lock — both the explicit "Unlock" buttons and
     * "Grant bonus time"/"Disable everything", which promise to lift it too. */
    public static void unlock(Context context) {
        SettingsStore store = new SettingsStore(context);
        store.setForcedLock(false);
        store.setForcedLockUntil(0);
    }

    /**
     * Same as {@link #unlock(Context)}, but also overrides the schedule
     * itself (like bonus time, until the schedule's own next boundary) if
     * the schedule — not a forced lock — is what's actually keeping the
     * tablet locked right now. Plain unlock() only ever clears the forced
     * flag, so pressing "Unlock" while the schedule says "locked" was a
     * no-op: ScheduleEnforcer.enforceNow() re-locks it again immediately
     * afterward. That's exactly the case the local Admin panel's "Unlock"
     * button hits whenever a child reaches it through the recovery flow
     * (4.3) specifically *because* it's outside the allowed window — the
     * whole point of solving that challenge is to actually get in, not to
     * watch the screen re-lock itself a moment later. Reuses the existing
     * bonus mechanism (already visible and cancelable from the web
     * dashboard with its own live countdown) rather than inventing a new
     * override flag — so a parent can still take it back from the web at
     * any time, same as any other bonus grant.
     */
    public static void unlockOverridingSchedule(Context context) {
        unlock(context);
        if (ScheduleChecker.isLockedNow(context)) {
            long boundary = ScheduleChecker.computeNextScheduleBoundaryMillis(
                    context, java.time.LocalDateTime.now());
            new SettingsStore(context).setBonusUntil(boundary);
        }
    }
}

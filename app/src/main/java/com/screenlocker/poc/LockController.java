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
}

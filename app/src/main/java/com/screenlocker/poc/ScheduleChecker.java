package com.screenlocker.poc;

import android.content.Context;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;

/**
 * Pure schedule logic (spec 3.1 + 3.2 bonus time). Day index convention:
 * 0=Sunday .. 6=Saturday (matches java.util.Calendar.DAY_OF_WEEK - 1).
 * No overnight windows — start must be before end within the same day;
 * that's an intentional MVP simplification (documented in SPEC.md).
 */
public class ScheduleChecker {

    public static int dayIndexOf(DayOfWeek dow) {
        // DayOfWeek: MONDAY=1 .. SUNDAY=7. We want 0=Sunday..6=Saturday.
        return dow == DayOfWeek.SUNDAY ? 0 : dow.getValue();
    }

    public static boolean isLockedNow(Context context) {
        return isLockedAt(context, LocalDateTime.now());
    }

    public static boolean isLockedAt(Context context, LocalDateTime now) {
        SettingsStore store = new SettingsStore(context);
        if (store.isDisabledAll()) return false;

        long nowMillis = now.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        if (nowMillis < store.getBonusUntil()) return false;

        int dayIndex = dayIndexOf(now.getDayOfWeek());
        if (!store.isDayRestricted(dayIndex)) return false;

        int nowMinutes = now.getHour() * 60 + now.getMinute();
        int start = store.getDayStartMinutes(dayIndex);
        int end = store.getDayEndMinutes(dayIndex);
        boolean withinAllowedWindow = nowMinutes >= start && nowMinutes < end;
        return !withinAllowedWindow;
    }

    /** Next moment the locked/unlocked state could change — for scheduling the next alarm. */
    public static long computeNextBoundaryMillis(Context context) {
        SettingsStore store = new SettingsStore(context);
        LocalDateTime now = LocalDateTime.now();
        ZoneId zone = ZoneId.systemDefault();

        // Timed overrides (bonus, timed quick-lock) each resolve at a known
        // instant — whichever is active and soonest wins over the regular
        // schedule/midnight candidates below.
        Long overrideUntil = null;
        long bonusUntil = store.getBonusUntil();
        if (System.currentTimeMillis() < bonusUntil) {
            overrideUntil = bonusUntil;
        }
        long forcedLockUntil = store.getForcedLockUntil();
        if (store.isForcedLock() && forcedLockUntil > System.currentTimeMillis()) {
            overrideUntil = (overrideUntil == null) ? forcedLockUntil : Math.min(overrideUntil, forcedLockUntil);
        }
        if (overrideUntil != null) {
            return overrideUntil;
        }

        int dayIndex = dayIndexOf(now.getDayOfWeek());
        LocalDate today = now.toLocalDate();

        Long candidate = null;
        if (store.isDayRestricted(dayIndex)) {
            int nowMinutes = now.getHour() * 60 + now.getMinute();
            int start = store.getDayStartMinutes(dayIndex);
            int end = store.getDayEndMinutes(dayIndex);
            if (nowMinutes < start) {
                candidate = toMillis(today, start, zone);
            } else if (nowMinutes < end) {
                candidate = toMillis(today, end, zone);
            }
        }

        // Midnight rollover is always a potential boundary (tomorrow's schedule may differ).
        long midnight = toMillis(today.plusDays(1), 0, zone);
        if (candidate == null || midnight < candidate) {
            candidate = midnight;
        }
        return candidate;
    }

    /**
     * First moment, strictly after now, that a restricted day's allowed
     * window begins — looking up to 7 days ahead. Null if no day has a
     * schedule at all, i.e. there is no "next scheduled unlock" to wait for.
     *
     * Used to resolve an untimed quick lock (3.3, "holds until the next
     * scheduled unlock") into a concrete expiry at the moment it's set,
     * rather than a bare flag that nothing could ever safely auto-clear —
     * that flag-only approach left indefinite locks stuck forever once the
     * schedule's allowed window had already come and gone (see SPEC 5.26).
     */
    public static Long computeNextAllowedWindowStartMillis(Context context) {
        SettingsStore store = new SettingsStore(context);
        ZoneId zone = ZoneId.systemDefault();
        LocalDateTime now = LocalDateTime.now();
        long nowMillis = now.atZone(zone).toInstant().toEpochMilli();

        // 0..6: a full week of distinct weekdays. Not <= 7 — offset 7 falls
        // on the same weekday as today and would wrongly re-check (and could
        // return) *today's* window a second time, a week further out, when
        // it should instead mean "no restricted day found at all".
        for (int dayOffset = 0; dayOffset < 7; dayOffset++) {
            LocalDate date = now.toLocalDate().plusDays(dayOffset);
            int dayIndex = dayIndexOf(date.getDayOfWeek());
            if (!store.isDayRestricted(dayIndex)) continue;
            long startMillis = toMillis(date, store.getDayStartMinutes(dayIndex), zone);
            if (startMillis > nowMillis) {
                return startMillis;
            }
            // Today's window already started (or is already over) — keep looking.
        }
        return null;
    }

    private static long toMillis(LocalDate date, int minutesSinceMidnight, ZoneId zone) {
        LocalTime time = LocalTime.of(minutesSinceMidnight / 60, minutesSinceMidnight % 60);
        return ZonedDateTime.of(date, time, zone).toInstant().toEpochMilli();
    }
}

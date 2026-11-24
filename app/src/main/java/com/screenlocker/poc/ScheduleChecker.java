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

    private static long toMillis(LocalDate date, int minutesSinceMidnight, ZoneId zone) {
        LocalTime time = LocalTime.of(minutesSinceMidnight / 60, minutesSinceMidnight % 60);
        return ZonedDateTime.of(date, time, zone).toInstant().toEpochMilli();
    }
}

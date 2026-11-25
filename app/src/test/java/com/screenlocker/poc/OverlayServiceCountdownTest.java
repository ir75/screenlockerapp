package com.screenlocker.poc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import android.content.Context;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import java.time.LocalDateTime;
import java.time.ZoneId;

/**
 * Tests OverlayService.computeCountdownMillis — the pure "should the lock
 * screen show a countdown, and for how long" logic, pulled out specifically
 * so it's testable without a real overlay window.
 */
@RunWith(RobolectricTestRunner.class)
public class OverlayServiceCountdownTest {

    private Context context;
    private SettingsStore store;

    private static final int MONDAY = 1;
    private static final int TUESDAY = 2;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        store = new SettingsStore(context);
    }

    private static long toMillis(LocalDateTime dateTime) {
        return dateTime.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }

    @Test
    public void forcedLockWithKnownEnd_countsDownToIt() {
        LocalDateTime now = LocalDateTime.of(2026, 11, 23, 12, 0);
        long forcedUntil = toMillis(now) + 10 * 60_000L;
        store.setForcedLock(true);
        store.setForcedLockUntil(forcedUntil);

        Long remaining = OverlayService.computeCountdownMillis(context, now);
        assertEquals(10 * 60_000L, remaining.longValue());
    }

    @Test
    public void forcedLockWithNoKnownEnd_showsNoCountdown() {
        LocalDateTime now = LocalDateTime.of(2026, 11, 23, 12, 0);
        store.setForcedLock(true);
        store.setForcedLockUntil(0);

        assertNull(OverlayService.computeCountdownMillis(context, now));
    }

    @Test
    public void scheduleLock_moreThanAnHourLeft_showsNoCountdown() {
        store.setDaySchedule(MONDAY, true, 9 * 60, 17 * 60);
        LocalDateTime now = LocalDateTime.of(2026, 11, 23, 20, 0); // locked, next window far off (another day)
        assertNull(OverlayService.computeCountdownMillis(context, now));
    }

    @Test
    public void scheduleLock_withinLastHour_countsDownToNextWindow() {
        store.setDaySchedule(MONDAY, true, 9 * 60, 17 * 60);
        store.setDaySchedule(TUESDAY, true, 9 * 60, 17 * 60);
        // Locked overnight, between Monday's window closing and Tuesday's
        // opening — 30 minutes before Tuesday's window starts.
        LocalDateTime now = LocalDateTime.of(2026, 11, 24, 8, 30);
        Long remaining = OverlayService.computeCountdownMillis(context, now);
        assertEquals(30 * 60_000L, remaining.longValue());
    }

    @Test
    public void notLockedAtAll_showsNoCountdown() {
        LocalDateTime now = LocalDateTime.of(2026, 11, 23, 12, 0);
        assertNull(OverlayService.computeCountdownMillis(context, now));
    }

    @Test
    public void forcedAndScheduleBothLocked_forcedCountdownWins() {
        // Forced lock message already takes visual priority over the
        // schedule message (OverlayService.showLockContent) — the countdown
        // should follow the same priority, not the schedule's own boundary.
        store.setDaySchedule(MONDAY, true, 9 * 60, 17 * 60);
        LocalDateTime now = LocalDateTime.of(2026, 11, 23, 20, 0); // outside the allowed window
        long forcedUntil = toMillis(now) + 5 * 60_000L;
        store.setForcedLock(true);
        store.setForcedLockUntil(forcedUntil);

        Long remaining = OverlayService.computeCountdownMillis(context, now);
        assertEquals(5 * 60_000L, remaining.longValue());
    }
}

package com.screenlocker.poc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import java.time.LocalDateTime;
import java.time.ZoneId;

@RunWith(RobolectricTestRunner.class)
public class ScheduleCheckerTest {

    private Context context;
    private SettingsStore store;

    // Known weekdays (see SPEC 5.x real-device entries for the matching
    // real-world dates): 2026-11-23 Monday, 11-25 Wednesday, 11-26 Thursday.
    private static final int MONDAY = 1;
    private static final int WEDNESDAY = 3;
    private static final int THURSDAY = 4;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        store = new SettingsStore(context);
    }

    private static long toMillis(LocalDateTime dateTime) {
        return dateTime.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }

    // ---- isLockedAt ----

    @Test
    public void noScheduleAtAll_neverLocks() {
        LocalDateTime now = LocalDateTime.of(2026, 11, 23, 22, 0);
        assertFalse(ScheduleChecker.isLockedAt(context, now));
    }

    @Test
    public void restrictedDay_insideWindow_isUnlocked() {
        store.setDaySchedule(MONDAY, true, 9 * 60, 17 * 60);
        LocalDateTime insideWindow = LocalDateTime.of(2026, 11, 23, 12, 0);
        assertFalse(ScheduleChecker.isLockedAt(context, insideWindow));
    }

    @Test
    public void restrictedDay_outsideWindow_isLocked() {
        store.setDaySchedule(MONDAY, true, 9 * 60, 17 * 60);
        LocalDateTime afterWindow = LocalDateTime.of(2026, 11, 23, 20, 0);
        assertTrue(ScheduleChecker.isLockedAt(context, afterWindow));
    }

    @Test
    public void disableAll_overridesAnEvenOtherwiseLockedSchedule() {
        store.setDaySchedule(MONDAY, true, 9 * 60, 17 * 60);
        store.setDisabledAll(true);
        LocalDateTime afterWindow = LocalDateTime.of(2026, 11, 23, 20, 0);
        assertFalse(ScheduleChecker.isLockedAt(context, afterWindow));
    }

    @Test
    public void activeBonus_overridesAnEvenOtherwiseLockedSchedule() {
        store.setDaySchedule(MONDAY, true, 9 * 60, 17 * 60);
        LocalDateTime afterWindow = LocalDateTime.of(2026, 11, 23, 20, 0);
        store.setBonusUntil(toMillis(afterWindow) + 60_000);
        assertFalse(ScheduleChecker.isLockedAt(context, afterWindow));
    }

    // ---- computeNextAllowedWindowStartMillis ----

    @Test
    public void nextWindowStart_beforeTodaysWindow_returnsTodaysStart() {
        store.setDaySchedule(MONDAY, true, 9 * 60, 17 * 60);
        LocalDateTime beforeWindow = LocalDateTime.of(2026, 11, 23, 6, 0);
        Long next = ScheduleChecker.computeNextAllowedWindowStartMillis(context, beforeWindow);
        assertEquals(toMillis(LocalDateTime.of(2026, 11, 23, 9, 0)), next.longValue());
    }

    /**
     * Regression test for the off-by-one bug fixed in this file (see the
     * "Not <= 7" comment on the loop below): when the only restricted day is
     * today and its window has already passed, this must mean "nothing else
     * restricts you" (null) — not wrap around to the SAME weekday next week
     * and return a timestamp 7 days out. The original `dayOffset <= 7` loop
     * bound did exactly that, which turned an indefinite quick-lock into a
     * lock that silently held for nearly a week instead of releasing at the
     * next real opportunity (SPEC 5.26).
     */
    @Test
    public void nextWindowStart_onlyTodayRestrictedAndWindowAlreadyPassed_returnsNullNotNextWeek() {
        store.setDaySchedule(MONDAY, true, 9 * 60, 17 * 60);
        LocalDateTime afterWindow = LocalDateTime.of(2026, 11, 23, 20, 0);
        assertNull(ScheduleChecker.computeNextAllowedWindowStartMillis(context, afterWindow));
    }

    @Test
    public void nextWindowStart_looksAheadToALaterRestrictedDayInTheSameWeek() {
        store.setDaySchedule(MONDAY, true, 9 * 60, 17 * 60);
        store.setDaySchedule(WEDNESDAY, true, 9 * 60, 17 * 60);
        LocalDateTime afterMondaysWindow = LocalDateTime.of(2026, 11, 23, 20, 0);
        Long next = ScheduleChecker.computeNextAllowedWindowStartMillis(context, afterMondaysWindow);
        assertEquals(toMillis(LocalDateTime.of(2026, 11, 25, 9, 0)), next.longValue());
    }

    @Test
    public void nextWindowStart_noDayRestrictedAtAll_returnsNull() {
        LocalDateTime now = LocalDateTime.of(2026, 11, 23, 20, 0);
        assertNull(ScheduleChecker.computeNextAllowedWindowStartMillis(context, now));
    }

    // ---- computeNextBoundaryMillis ----

    @Test
    public void nextBoundary_insideTodaysWindow_isTodaysWindowEnd() {
        store.setDaySchedule(MONDAY, true, 9 * 60, 17 * 60);
        LocalDateTime insideWindow = LocalDateTime.of(2026, 11, 23, 12, 0);
        long boundary = ScheduleChecker.computeNextBoundaryMillis(context, insideWindow);
        assertEquals(toMillis(LocalDateTime.of(2026, 11, 23, 17, 0)), boundary);
    }

    @Test
    public void nextBoundary_outsideWindow_matchesTheNextAllowedWindowStart() {
        store.setDaySchedule(MONDAY, true, 9 * 60, 17 * 60);
        store.setDaySchedule(THURSDAY, true, 9 * 60, 17 * 60);
        LocalDateTime afterMondaysWindow = LocalDateTime.of(2026, 11, 23, 20, 0);
        long boundary = ScheduleChecker.computeNextBoundaryMillis(context, afterMondaysWindow);
        assertEquals(toMillis(LocalDateTime.of(2026, 11, 26, 9, 0)), boundary);
    }

    @Test
    public void nextBoundary_noScheduleAtAll_fallsBackToTomorrowMidnight() {
        LocalDateTime now = LocalDateTime.of(2026, 11, 23, 15, 0);
        long boundary = ScheduleChecker.computeNextBoundaryMillis(context, now);
        assertEquals(toMillis(LocalDateTime.of(2026, 11, 24, 0, 0)), boundary);
    }

    @Test
    public void nextBoundary_activeBonus_returnsTheBonusExpiryInstead() {
        long bonusUntil = System.currentTimeMillis() + 5 * 60_000L;
        store.setBonusUntil(bonusUntil);
        LocalDateTime now = LocalDateTime.of(2026, 11, 23, 15, 0);
        assertEquals(bonusUntil, ScheduleChecker.computeNextBoundaryMillis(context, now));
    }

    // ---- computeNextScheduleBoundaryMillis ----

    @Test
    public void nextScheduleBoundary_ignoresAnActiveForcedLock_unlikeNextBoundary() {
        // A quick/forced lock makes computeNextBoundaryMillis (used for
        // alarm scheduling) return the forced lock's own end time — but
        // computeNextScheduleBoundaryMillis (used to describe "what does
        // the schedule alone say", independent of any quick lock in effect)
        // must still return the schedule's real boundary. The forced-lock
        // override check compares against the real wall clock (not the
        // test's "now" parameter), so forcedLockUntil must be a genuine
        // future instant for the override to engage.
        store.setDaySchedule(MONDAY, true, 9 * 60, 17 * 60);
        LocalDateTime insideWindow = LocalDateTime.of(2026, 11, 23, 12, 0);
        long forcedUntil = System.currentTimeMillis() + 5 * 60_000L;
        store.setForcedLock(true);
        store.setForcedLockUntil(forcedUntil);

        long scheduleBoundary = ScheduleChecker.computeNextScheduleBoundaryMillis(context, insideWindow);
        assertEquals(toMillis(LocalDateTime.of(2026, 11, 23, 17, 0)), scheduleBoundary);
        // Confirm this really does differ from computeNextBoundaryMillis
        // while the forced lock is active — otherwise the two methods
        // would be indistinguishable and this test wouldn't prove anything.
        assertEquals(forcedUntil, ScheduleChecker.computeNextBoundaryMillis(context, insideWindow));
    }

    @Test
    public void nextScheduleBoundary_noForcedLock_matchesNextBoundary() {
        store.setDaySchedule(MONDAY, true, 9 * 60, 17 * 60);
        store.setDaySchedule(THURSDAY, true, 9 * 60, 17 * 60);
        LocalDateTime afterMondaysWindow = LocalDateTime.of(2026, 11, 23, 20, 0);
        assertEquals(ScheduleChecker.computeNextBoundaryMillis(context, afterMondaysWindow),
                ScheduleChecker.computeNextScheduleBoundaryMillis(context, afterMondaysWindow));
    }
}

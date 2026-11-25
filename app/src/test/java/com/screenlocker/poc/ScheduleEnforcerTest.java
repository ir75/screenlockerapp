package com.screenlocker.poc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import java.time.LocalDateTime;
import java.time.ZoneId;

/**
 * Tests ScheduleEnforcer.describeForcedLockFollowUp — the decision of
 * whether the lock screen should preview an upcoming schedule lock
 * underneath a quick/forced lock's own message, or say nothing because the
 * tablet will actually be free once the quick lock ends.
 */
@RunWith(RobolectricTestRunner.class)
public class ScheduleEnforcerTest {

    private Context context;
    private SettingsStore store;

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

    @Test
    public void noKnownEnd_omitsScheduleMessage() {
        // forcedLockUntil <= 0 means "no schedule to resolve an end against"
        // (LockController.lockNow) — nothing sensible to preview.
        String result = ScheduleEnforcer.describeForcedLockFollowUp(context, store, 0);
        assertEquals("", result);
    }

    @Test
    public void scheduleWontLockWhenForcedLockEnds_omitsScheduleMessage() {
        // Quick lock ends right in the middle of Thursday's own allowed
        // window — the tablet will actually be free, so no "back at X"
        // preview should show (it would be misleading).
        store.setDaySchedule(THURSDAY, true, 8 * 60, 20 * 60);
        long forcedUntil = toMillis(LocalDateTime.of(2026, 11, 26, 9, 0)); // Thursday 09:00

        String result = ScheduleEnforcer.describeForcedLockFollowUp(context, store, forcedUntil);
        assertEquals("", result);
    }

    @Test
    public void scheduleWillLockWhenForcedLockEnds_showsSchedulePreview() {
        // Quick lock ends after Wednesday's window has already closed —
        // the schedule takes over the moment it ends, so the preview
        // should show, naming the real next schedule boundary.
        store.setDaySchedule(WEDNESDAY, true, 8 * 60, 16 * 60);
        long forcedUntil = toMillis(LocalDateTime.of(2026, 11, 25, 17, 0)); // after the window closed

        String result = ScheduleEnforcer.describeForcedLockFollowUp(context, store, forcedUntil);
        assertTrue("expected the schedule message, got: " + result,
                result.startsWith(store.getScheduleLockText()));
        assertTrue("expected an unlock-time line, got: " + result, result.contains("\n"));
    }
}

package com.screenlocker.poc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

@RunWith(RobolectricTestRunner.class)
public class LockControllerTest {

    private Context context;
    private SettingsStore store;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        store = new SettingsStore(context);
    }

    @Test
    public void lockNow_clearsAnyActiveBonus() {
        store.setBonusUntil(System.currentTimeMillis() + 30 * 60_000L);

        LockController.lockNow(context, "Time's up", 15);

        assertEquals(0, store.getBonusUntil());
        assertTrue(store.isForcedLock());
    }

    @Test
    public void lockNow_withNoActiveBonus_leavesBonusAtZero() {
        LockController.lockNow(context, "Time's up", 15);

        assertEquals(0, store.getBonusUntil());
    }

    @Test
    public void unlock_clearsForcedLockButNotBonus() {
        store.setBonusUntil(System.currentTimeMillis() + 30 * 60_000L);
        LockController.lockNow(context, "Time's up", 15);
        store.setBonusUntil(System.currentTimeMillis() + 30 * 60_000L);

        LockController.unlock(context);

        assertFalse(store.isForcedLock());
        assertTrue(store.getBonusUntil() > 0);
    }
}

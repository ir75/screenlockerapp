package com.screenlocker.poc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import java.util.HashMap;
import java.util.Map;

@RunWith(RobolectricTestRunner.class)
public class AdminHandlersTest {

    private Context context;
    private SettingsStore store;
    private AdminHandlers handlers;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        store = new SettingsStore(context);
        handlers = new AdminHandlers(context, store, new AdminTemplates(context, store));
    }

    @Test
    public void handleQuickLock_presetMinutes_locksForThatManyMinutes() {
        long before = System.currentTimeMillis();
        Map<String, String> params = new HashMap<>();
        params.put("text", "Homework time");
        params.put("minutes", "30");

        handlers.handleQuickLock(params);

        assertTrue(store.isForcedLock());
        long expected = before + 30 * 60_000L;
        assertTrue(Math.abs(store.getForcedLockUntil() - expected) < 5_000L);
    }

    @Test
    public void handleQuickLock_customMinutes_readsTheCustomField() {
        long before = System.currentTimeMillis();
        Map<String, String> params = new HashMap<>();
        params.put("text", "Homework time");
        params.put("minutes", "custom");
        params.put("minutes_custom", "45");

        handlers.handleQuickLock(params);

        assertTrue(store.isForcedLock());
        long expected = before + 45 * 60_000L;
        assertTrue(Math.abs(store.getForcedLockUntil() - expected) < 5_000L);
    }

    @Test
    public void handleQuickLock_zeroMinutes_clearsAnyActiveBonus() {
        store.setBonusUntil(System.currentTimeMillis() + 30 * 60_000L);
        Map<String, String> params = new HashMap<>();
        params.put("text", "Homework time");
        params.put("minutes", "0");

        handlers.handleQuickLock(params);

        assertEquals(0, store.getBonusUntil());
    }

    @Test
    public void handleSetIcon_validKey_savesIt() {
        Map<String, String> params = new HashMap<>();
        params.put("icon", "purple");

        handlers.handleSetIcon(params);

        assertEquals("purple", store.getAppIcon());
    }

    @Test
    public void handleSetIcon_unknownKey_leavesStoredIconUnchanged() {
        Map<String, String> params = new HashMap<>();
        params.put("icon", "rainbow");

        handlers.handleSetIcon(params);

        assertEquals("default", store.getAppIcon());
    }
}

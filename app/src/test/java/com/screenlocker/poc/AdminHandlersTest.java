package com.screenlocker.poc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

import fi.iki.elonen.NanoHTTPD.Response;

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

    @Test
    public void handleUsageTrackingToggle_persistsEnabledState() {
        Map<String, String> params = new HashMap<>();
        params.put("enabled", "1");

        handlers.handleUsageTrackingToggle(params);

        assertTrue(store.isUsageTrackingEnabled());
    }

    @Test
    public void handleUsageApi_whenFeatureDisabled_returnsNotFound() {
        Response resp = handlers.handleUsageApi(new HashMap<>(), null);

        assertEquals(Response.Status.NOT_FOUND, resp.getStatus());
    }

    @Test
    public void handleUsageApi_withoutToken_returnsUnauthorized() {
        store.setUsageTrackingEnabled(true);

        Response resp = handlers.handleUsageApi(new HashMap<>(), null);

        assertEquals(Response.Status.UNAUTHORIZED, resp.getStatus());
    }

    @Test
    public void handleUsageApi_withWrongToken_returnsUnauthorized() {
        store.setUsageTrackingEnabled(true);
        Map<String, String> params = new HashMap<>();
        params.put("token", "not-the-real-token");

        Response resp = handlers.handleUsageApi(params, null);

        assertEquals(Response.Status.UNAUTHORIZED, resp.getStatus());
    }

    @Test
    public void handleUsageApi_withCorrectQueryToken_returnsJson() throws Exception {
        store.setUsageTrackingEnabled(true);
        Map<String, String> params = new HashMap<>();
        params.put("token", store.getUsageApiToken());

        Response resp = handlers.handleUsageApi(params, null);

        assertEquals(Response.Status.OK, resp.getStatus());
        String body = new String(resp.getData().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(body.contains("seconds_today"));
        assertTrue(body.contains("screen_on"));
    }

    @Test
    public void handleUsageApi_withCorrectBearerHeader_returnsJson() {
        store.setUsageTrackingEnabled(true);

        Response resp = handlers.handleUsageApi(new HashMap<>(), "Bearer " + store.getUsageApiToken());

        assertEquals(Response.Status.OK, resp.getStatus());
    }
}

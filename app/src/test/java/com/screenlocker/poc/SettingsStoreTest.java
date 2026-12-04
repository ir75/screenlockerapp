package com.screenlocker.poc;

import static org.junit.Assert.assertEquals;

import android.content.Context;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import java.util.Arrays;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
public class SettingsStoreTest {

    private SettingsStore store;

    @Before
    public void setUp() {
        Context context = RuntimeEnvironment.getApplication();
        store = new SettingsStore(context);
        // Defaults below are language-dependent (the "standard" template
        // array for the current lock language, see AdminHandlers'
        // migrateStandardTemplates) — pin English explicitly so these
        // assertions don't depend on SettingsStore's own default language.
        store.setLockLanguage("en");
    }

    @Test
    public void scheduleLockText_hasASensibleDefault() {
        assertEquals("Screen is locked", store.getScheduleLockText());
    }

    @Test
    public void scheduleLockText_roundTrips() {
        store.setScheduleLockText("Пора спать по расписанию");
        assertEquals("Пора спать по расписанию", store.getScheduleLockText());
    }

    @Test
    public void scheduleLockTemplates_hasASensibleDefault() {
        assertEquals(Arrays.asList("Screen is locked", "Come back later"), store.getScheduleLockTemplates());
    }

    @Test
    public void scheduleLockTemplates_roundTrips() {
        List<String> templates = Arrays.asList("Template one", "Template two", "Template three");
        store.setScheduleLockTemplates(templates);
        assertEquals(templates, store.getScheduleLockTemplates());
    }

    @Test
    public void scheduleLockTemplates_dropsBlankLines() {
        store.setScheduleLockTemplates(Arrays.asList("Real template", ""));
        assertEquals(Arrays.asList("Real template"), store.getScheduleLockTemplates());
    }

    @Test
    public void quickLockText_hasASensibleDefault() {
        assertEquals("Time to sleep", store.getQuickLockText());
    }

    @Test
    public void quickLockTemplates_hasASensibleDefault() {
        assertEquals(Arrays.asList("Time to sleep", "Homework time"), store.getQuickLockTemplates());
    }

    @Test
    public void untouchedDefaults_followTheCurrentLockLanguage() {
        store.setLockLanguage("ru");
        assertEquals("Пора спать", store.getQuickLockText());
        assertEquals("Экран заблокирован", store.getScheduleLockText());

        store.setLockLanguage("pt");
        assertEquals("Hora de dormir", store.getQuickLockText());
        assertEquals("A tela está bloqueada", store.getScheduleLockText());
    }

    @Test
    public void usageTracking_offByDefault() {
        assertEquals(false, store.isUsageTrackingEnabled());
    }

    @Test
    public void usageApiToken_isStableAcrossReads() {
        String first = store.getUsageApiToken();
        String second = store.getUsageApiToken();
        assertEquals(first, second);
        assertEquals(48, first.length()); // 24 bytes, hex-encoded
    }

    @Test
    public void usageApiToken_regenerateProducesADifferentValue() {
        String before = store.getUsageApiToken();
        store.regenerateUsageApiToken();
        String after = store.getUsageApiToken();
        org.junit.Assert.assertNotEquals(before, after);
    }

    @Test
    public void usageTracking_screenOnThenOffAccumulatesSeconds() {
        long t0 = 1_700_000_000_000L; // fixed instant, same local day regardless of machine TZ
        store.recordScreenOn(t0);
        store.recordScreenOff(t0 + 90_000); // 90s later

        assertEquals(90, store.getUsageSecondsToday(t0 + 90_000));
    }

    @Test
    public void usageTracking_includesTheOpenIntervalWhileScreenIsStillOn() {
        long t0 = 1_700_000_000_000L;
        store.recordScreenOn(t0);

        assertEquals(true, store.isScreenOnRightNow());
        assertEquals(30, store.getUsageSecondsToday(t0 + 30_000));
    }

    @Test
    public void usageTracking_repeatedReadsDoNotDoubleCount() {
        long t0 = 1_700_000_000_000L;
        store.recordScreenOn(t0);
        store.recordScreenOff(t0 + 10_000);

        store.getUsageSecondsToday(t0 + 10_000);
        store.getUsageSecondsToday(t0 + 10_000);

        assertEquals(10, store.getUsageSecondsToday(t0 + 10_000));
    }

    @Test
    public void usageTracking_resetsOnANewCalendarDay() {
        long day1Noon = java.time.LocalDate.of(2026, 1, 1)
                .atTime(12, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli();
        long day2Noon = java.time.LocalDate.of(2026, 1, 2)
                .atTime(12, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli();

        store.recordScreenOn(day1Noon);
        store.recordScreenOff(day1Noon + 60_000);
        assertEquals(60, store.getUsageSecondsToday(day1Noon + 60_000));

        assertEquals(0, store.getUsageSecondsToday(day2Noon));
    }
}

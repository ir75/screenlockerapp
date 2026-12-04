package com.screenlocker.poc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

@RunWith(RobolectricTestRunner.class)
public class IconManagerTest {

    private Context context;
    private PackageManager pm;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        pm = context.getPackageManager();
    }

    private boolean isEnabled(String alias) {
        ComponentName cn = new ComponentName(context, "com.screenlocker.poc." + alias);
        int state = pm.getComponentEnabledSetting(cn);
        return state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                || state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT;
    }

    @Test
    public void setIcon_enablesChosenAliasAndDisablesOthers() {
        IconManager.setIcon(context, "red");

        assertTrue(isEnabled("LauncherRed"));
        assertFalse(isEnabled("LauncherDefault"));
        assertFalse(isEnabled("LauncherGreen"));
        assertFalse(isEnabled("LauncherPurple"));
        assertFalse(isEnabled("LauncherOrange"));
    }

    @Test
    public void setIcon_switchingAgainMovesTheEnabledAlias() {
        IconManager.setIcon(context, "purple");
        IconManager.setIcon(context, "orange");

        assertTrue(isEnabled("LauncherOrange"));
        assertFalse(isEnabled("LauncherPurple"));
    }

    @Test
    public void isValidKey_rejectsUnknownKeys() {
        assertTrue(IconManager.isValidKey("default"));
        assertTrue(IconManager.isValidKey("red"));
        assertFalse(IconManager.isValidKey("rainbow"));
        assertFalse(IconManager.isValidKey(null));
    }

    @Test
    public void settingsStore_appIconRoundTripsAndDefaultsToDefault() {
        SettingsStore store = new SettingsStore(context);
        assertEquals("default", store.getAppIcon());

        store.setAppIcon("green");
        assertEquals("green", store.getAppIcon());
    }
}

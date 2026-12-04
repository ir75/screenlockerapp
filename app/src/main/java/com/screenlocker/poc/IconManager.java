package com.screenlocker.poc;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Switches the home-screen launcher icon between a fixed, pre-baked set of
 * designs (dashboard "App icon" card) — Android has no API for an app to
 * generate its own launcher icon at runtime from an arbitrary image, but it
 * does let an app expose several <activity-alias> entries, each with its own
 * icon, all targeting the same real activity, and toggle which one is
 * enabled. Exactly one alias is ever enabled at a time; the real
 * MainActivity itself carries no LAUNCHER intent-filter of its own anymore,
 * so there's never a risk of two icons showing up at once.
 */
public class IconManager {
    private IconManager() {
    }

    private static final Map<String, String> ALIAS_BY_KEY = new LinkedHashMap<>();

    static {
        ALIAS_BY_KEY.put("default", "LauncherDefault");
        ALIAS_BY_KEY.put("red", "LauncherRed");
        ALIAS_BY_KEY.put("green", "LauncherGreen");
        ALIAS_BY_KEY.put("purple", "LauncherPurple");
        ALIAS_BY_KEY.put("orange", "LauncherOrange");
    }

    public static boolean isValidKey(String key) {
        return ALIAS_BY_KEY.containsKey(key);
    }

    /** Enables the alias for {@code key} and disables every other one. */
    public static void setIcon(Context context, String key) {
        String targetAlias = ALIAS_BY_KEY.get(key);
        if (targetAlias == null) return;

        PackageManager pm = context.getPackageManager();
        for (String alias : ALIAS_BY_KEY.values()) {
            ComponentName component = new ComponentName(context, "com.screenlocker.poc." + alias);
            int state = alias.equals(targetAlias)
                    ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                    : PackageManager.COMPONENT_ENABLED_STATE_DISABLED;
            pm.setComponentEnabledSetting(component, state, PackageManager.DONT_KILL_APP);
        }
    }
}

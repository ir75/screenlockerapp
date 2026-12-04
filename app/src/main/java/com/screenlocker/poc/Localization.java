package com.screenlocker.poc;

import android.content.Context;
import android.content.res.Configuration;

import java.util.Locale;

/**
 * Lock screen language (spec 3.7): chosen manually by the parent, independent
 * of the device's system locale — NOT auto-detected. Builds a Context whose
 * resources resolve against that chosen Locale regardless of what the system
 * locale actually is.
 */
public class Localization {

    public static Context localizedContext(Context base) {
        return contextForLanguage(base, new SettingsStore(base).getLockLanguage());
    }

    /**
     * Same idea as {@link #localizedContext(Context)}, but for an explicit
     * language code rather than whatever is currently stored — used to read
     * a *specific* language's resources (e.g. the old and new language's
     * "standard" quick-lock/schedule-lock templates during a language
     * change) independent of the current setting.
     */
    public static Context contextForLanguage(Context base, String lang) {
        Locale locale = new Locale(lang);
        Configuration config = new Configuration(base.getResources().getConfiguration());
        config.setLocale(locale);
        return base.createConfigurationContext(config);
    }

    public static String tr(Context context, int resId, Object... args) {
        Context localized = localizedContext(context);
        return args.length == 0 ? localized.getString(resId) : localized.getString(resId, args);
    }
}

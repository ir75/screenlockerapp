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
        String lang = new SettingsStore(base).getLockLanguage();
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

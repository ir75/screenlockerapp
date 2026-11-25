package com.screenlocker.poc;

/** Multiplication-challenge factor range by child's age (spec 4.3). */
public class MathDifficulty {

    // Single source of truth for the valid age domain (P2 #14) — previously
    // the 3/17 clamp and the 8 default were separate literals in
    // AdminWebServer's parseAge/HTML and SettingsStore.getChildAge(), which
    // could silently drift apart.
    public static final int MIN_AGE = 3;
    public static final int MAX_AGE = 17;
    public static final int DEFAULT_AGE = 8;

    /**
     * Each bracket was previously exactly what that age is taught in school
     * (e.g. 8-year-olds got 2-9, the standard times table) — meaning the
     * challenge was, by design, something the target child could already
     * reliably solve (P2 #19/2.5). Each range now matches what the *next*
     * bracket up used to get, so it's noticeably harder than what's
     * developmentally expected at that age, while a parent (unbound by this
     * age mapping at all) is still unaffected.
     */
    public static int[] factorRangeForAge(int age) {
        if (age <= 6) return new int[]{2, 9};
        if (age <= 8) return new int[]{4, 12};
        if (age <= 10) return new int[]{6, 15};
        return new int[]{8, 20};
    }
}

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

    public static int[] factorRangeForAge(int age) {
        if (age <= 6) return new int[]{2, 5};
        if (age <= 8) return new int[]{2, 9};
        if (age <= 10) return new int[]{4, 12};
        return new int[]{6, 15};
    }
}

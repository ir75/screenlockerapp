package com.screenlocker.poc;

/** Multiplication-challenge factor range by child's age (spec 4.3). */
public class MathDifficulty {

    public static int[] factorRangeForAge(int age) {
        if (age <= 6) return new int[]{2, 5};
        if (age <= 8) return new int[]{2, 9};
        if (age <= 10) return new int[]{4, 12};
        return new int[]{6, 15};
    }
}

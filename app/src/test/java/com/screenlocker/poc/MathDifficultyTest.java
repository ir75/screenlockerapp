package com.screenlocker.poc;

import static org.junit.Assert.assertArrayEquals;

import org.junit.Test;

public class MathDifficultyTest {

    @Test
    public void age6AndBelow_usesEasiestRange() {
        assertArrayEquals(new int[]{2, 9}, MathDifficulty.factorRangeForAge(3));
        assertArrayEquals(new int[]{2, 9}, MathDifficulty.factorRangeForAge(6));
    }

    @Test
    public void age7To8_usesSecondRange() {
        assertArrayEquals(new int[]{4, 12}, MathDifficulty.factorRangeForAge(7));
        assertArrayEquals(new int[]{4, 12}, MathDifficulty.factorRangeForAge(8));
    }

    @Test
    public void age9To10_usesThirdRange() {
        assertArrayEquals(new int[]{6, 15}, MathDifficulty.factorRangeForAge(9));
        assertArrayEquals(new int[]{6, 15}, MathDifficulty.factorRangeForAge(10));
    }

    @Test
    public void age11AndAbove_usesHardestRange() {
        assertArrayEquals(new int[]{8, 20}, MathDifficulty.factorRangeForAge(11));
        assertArrayEquals(new int[]{8, 20}, MathDifficulty.factorRangeForAge(17));
    }
}

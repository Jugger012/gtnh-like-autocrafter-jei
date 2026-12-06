package com.gtnhautocrafter.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CraftAmountMathTest {

    @Test
    void parsesPlainPositiveIntegersAndClampsUpperBound() {
        assertEquals(1, CraftAmountMath.parseAmount("1"));
        assertEquals(64, CraftAmountMath.parseAmount(" 64 "));
        assertEquals(CraftAmountMath.MAX_AMOUNT, CraftAmountMath.parseAmount("50000"));
        assertEquals(-1, CraftAmountMath.parseAmount("0"));
        assertEquals(-1, CraftAmountMath.parseAmount("-5"));
        assertEquals(-1, CraftAmountMath.parseAmount(""));
        assertEquals(-1, CraftAmountMath.parseAmount("abc"));
    }

    @Test
    void parsesSimpleStackExpressions() {
        assertEquals(128, CraftAmountMath.parseAmount("2*64"));
        assertEquals(48, CraftAmountMath.parseAmount("3x16"));
        assertEquals(96, CraftAmountMath.parseAmount("64 + 32"));
        assertEquals(144, CraftAmountMath.parseAmount("2*64 + 16"));
        assertEquals(-1, CraftAmountMath.parseAmount("2*"));
        assertEquals(-1, CraftAmountMath.parseAmount("+10"));
    }

    @Test
    void adjustsErgonomicallyFromOneAndClamps() {
        assertEquals(10, CraftAmountMath.adjustAmount(1, 10));
        assertEquals(64, CraftAmountMath.adjustAmount(1, 64));
        assertEquals(2, CraftAmountMath.adjustAmount(1, 1));
        assertEquals(74, CraftAmountMath.adjustAmount(64, 10));
        assertEquals(1, CraftAmountMath.adjustAmount(5, -64));
        assertEquals(CraftAmountMath.MAX_AMOUNT, CraftAmountMath.adjustAmount(9990, 64));
    }

    @Test
    void calculatesBatchesForMultiOutputRecipes() {
        assertEquals(1L, CraftAmountMath.batchesForItems(1, 4));
        assertEquals(1L, CraftAmountMath.batchesForItems(4, 4));
        assertEquals(2L, CraftAmountMath.batchesForItems(5, 4));
        assertEquals(16L, CraftAmountMath.batchesForItems(64, 4));
    }
}

package com.gtnhautocrafter.core;

/**
 * Pure parsing, adjustment, and batch-calculation utilities for the Craft Amount Picker.
 *
 * <p>Supports plain positive integers (e.g. {@code 32}) as well as simple GTNH/AE2-style
 * stack expressions such as {@code 2*64}, {@code 4x16}, or {@code 64+32}.
 */
public final class CraftAmountMath {

    public static final int MIN_AMOUNT = 1;
    public static final int MAX_AMOUNT = 9999;

    private CraftAmountMath() {
    }

    /**
     * Parses a user-entered amount string into a clamped positive integer, or returns
     * {@code -1} if the input cannot be parsed as a valid positive amount.
     */
    public static int parseAmount(String raw) {
        if (raw == null) {
            return -1;
        }
        String trimmed = raw.trim().replace(" ", "");
        if (trimmed.isEmpty()) {
            return -1;
        }

        try {
            long value = evaluateSimpleExpression(trimmed);
            if (value < MIN_AMOUNT) {
                return -1;
            }
            return (int) Math.min(MAX_AMOUNT, value);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /**
     * Adjusts {@code current} by {@code delta} and clamps to {@code [MIN_AMOUNT, MAX_AMOUNT]}.
     * Special ergonomic behavior (like AE2): adding {@code +10} or {@code +64} from {@code 1}
     * snaps cleanly to {@code 10} or {@code 64} instead of {@code 11} or {@code 65}.
     */
    public static int adjustAmount(int current, int delta) {
        int base = clamp(current);
        if (base == 1 && delta >= 10) {
            return clamp(delta);
        }
        long next = (long) base + delta;
        return clamp(next);
    }

    public static int clamp(long value) {
        if (value < MIN_AMOUNT) {
            return MIN_AMOUNT;
        }
        if (value > MAX_AMOUNT) {
            return MAX_AMOUNT;
        }
        return (int) value;
    }

    /**
     * Computes ceil(desiredItems / outputPerBatch), always at least 1.
     */
    public static long batchesForItems(int desiredItems, long outputPerBatch) {
        long items = Math.max(1L, desiredItems);
        long perBatch = Math.max(1L, outputPerBatch);
        return (items + perBatch - 1L) / perBatch;
    }

    private static long evaluateSimpleExpression(String expr) {
        // Split on '+' for additive terms (e.g. "64+32")
        String[] addParts = expr.split("\\+", -1);
        long sum = 0L;
        for (String addPart : addParts) {
            if (addPart.isEmpty()) {
                throw new NumberFormatException("Empty additive operand");
            }
            // Support '*' or 'x'/'X' for multiplication (e.g. "2*64", "4x16")
            String[] mulParts = addPart.split("[*xX]", -1);
            long product = 1L;
            for (String mulPart : mulParts) {
                if (mulPart.isEmpty()) {
                    throw new NumberFormatException("Empty multiplicative operand");
                }
                long n = Long.parseLong(mulPart);
                if (n < 0L) {
                    throw new NumberFormatException("Negative operand");
                }
                product = Math.min((long) MAX_AMOUNT + 1L, product * n);
            }
            sum = Math.min((long) MAX_AMOUNT + 1L, sum + product);
        }
        return sum;
    }
}

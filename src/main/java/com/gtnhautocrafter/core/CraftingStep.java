package com.gtnhautocrafter.core;

/**
 * A single aggregated crafting recipe step in bottom-up execution order.
 */
public final class CraftingStep<R, S> {
    private final R recipe;
    private final S outputItem;
    private final String outputName;
    private final long neededBatches;
    private final long neededAmount;
    private final int maxDepth;
    private final boolean craftableNow;

    public CraftingStep(
            R recipe,
            S outputItem,
            String outputName,
            long neededBatches,
            long neededAmount,
            int maxDepth,
            boolean craftableNow) {
        this.recipe = recipe;
        this.outputItem = outputItem;
        this.outputName = outputName;
        this.neededBatches = neededBatches;
        this.neededAmount = neededAmount;
        this.maxDepth = maxDepth;
        this.craftableNow = craftableNow;
    }

    public R getRecipe() {
        return recipe;
    }

    public S getOutputItem() {
        return outputItem;
    }

    public String getOutputName() {
        return outputName;
    }

    public long getNeededBatches() {
        return neededBatches;
    }

    public long getNeededAmount() {
        return neededAmount;
    }

    public int getMaxDepth() {
        return maxDepth;
    }

    public boolean isCraftableNow() {
        return craftableNow;
    }
}

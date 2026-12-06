package com.gtnhautocrafter.core;

import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Immutable snapshot of a single node in a crafting dependency tree,
 * decoupled from Minecraft/EMI runtime classes so planning logic can be
 * thoroughly unit-tested.
 *
 * @param <R> Recipe identifier/reference type (e.g. EMI's EmiRecipe)
 * @param <S> Stack/item display reference type (e.g. EMI's EmiIngredient)
 */
public final class CraftingNode<R, S> {
    private final S item;
    private final String itemName;
    private final R recipe;
    private final String categoryName;
    private final long neededAmount;
    private final long neededBatches;
    private final boolean catalyst;
    private final boolean supportedInCurrentScreen;
    private final boolean craftableNow;
    private final List<CraftingNode<R, S>> children;

    public CraftingNode(
            S item,
            String itemName,
            R recipe,
            String categoryName,
            long neededAmount,
            long neededBatches,
            boolean catalyst,
            boolean supportedInCurrentScreen,
            boolean craftableNow,
            List<CraftingNode<R, S>> children) {
        this.item = item;
        this.itemName = Objects.requireNonNullElse(itemName, "");
        this.recipe = recipe;
        this.categoryName = categoryName;
        this.neededAmount = Math.max(0L, neededAmount);
        this.neededBatches = Math.max(0L, neededBatches);
        this.catalyst = catalyst;
        this.supportedInCurrentScreen = supportedInCurrentScreen;
        this.craftableNow = craftableNow;
        this.children = children == null ? List.of() : Collections.unmodifiableList(children);
    }

    public S getItem() {
        return item;
    }

    public String getItemName() {
        return itemName;
    }

    public R getRecipe() {
        return recipe;
    }

    public String getCategoryName() {
        return categoryName;
    }

    public long getNeededAmount() {
        return neededAmount;
    }

    public long getNeededBatches() {
        return neededBatches;
    }

    public boolean isCatalyst() {
        return catalyst;
    }

    public boolean isSupportedInCurrentScreen() {
        return supportedInCurrentScreen;
    }

    public boolean isCraftableNow() {
        return craftableNow;
    }

    public List<CraftingNode<R, S>> getChildren() {
        return children;
    }

    public boolean isSatisfied() {
        return neededAmount <= 0L && neededBatches <= 0L;
    }

    public boolean hasRecipe() {
        return recipe != null;
    }
}

package com.gtnhautocrafter.core;

import javax.annotation.Nullable;

/**
 * Describes a missing raw ingredient or a machine-only intermediate step
 * that prevented the full crafting tree from completing in the current GUI.
 */
public final class MissingRequirement<S> {
    private final S item;
    private final String itemName;
    private final long amount;
    @Nullable
    private final String machineCategory;

    public MissingRequirement(S item, String itemName, long amount, @Nullable String machineCategory) {
        this.item = item;
        this.itemName = itemName;
        this.amount = amount;
        this.machineCategory = machineCategory;
    }

    public S getItem() {
        return item;
    }

    public String getItemName() {
        return itemName;
    }

    public long getAmount() {
        return amount;
    }

    @Nullable
    public String getMachineCategory() {
        return machineCategory;
    }

    public boolean isMachineStep() {
        return machineCategory != null && !machineCategory.isEmpty();
    }
}

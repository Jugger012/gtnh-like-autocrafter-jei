package com.gtnhautocrafter.jei;

import com.gtnhautocrafter.compat.ExternalStorageBridge;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.inventory.ResultSlot;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Reads live item counts from the currently open container screen (including player inventory,
 * Crafting Station adjacent chests / Sophisticated Storage barrels, Extended Crafting tables, etc.)
 * and maintains a mutable virtual inventory pool during recursive crafting-tree cost calculation.
 */
public final class InventoryPool {

    private static final class PoolEntry {
        final ItemStack template;
        long count;

        PoolEntry(ItemStack template, long count) {
            this.template = template.copyWithCount(1);
            this.count = count;
        }
    }

    private final List<PoolEntry> entries = new ArrayList<>();

    private InventoryPool() {
    }

    /**
     * Snapshots all takeable non-result, non-crafting-grid slots from {@code screen}.
     */
    public static InventoryPool fromScreen(AbstractContainerScreen<?> screen) {
        InventoryPool pool = new InventoryPool();
        Player player = Minecraft.getInstance().player;
        if (screen == null || player == null) {
            return pool;
        }

        AbstractContainerMenu menu = screen.getMenu();
        for (Slot slot : menu.slots) {
            if (slot instanceof ResultSlot || slot.container instanceof CraftingContainer) {
                continue;
            }
            if (!slot.hasItem() || !slot.mayPickup(player)) {
                continue;
            }
            pool.add(slot.getItem(), slot.getItem().getCount());
        }
        if (!menu.getCarried().isEmpty()) {
            pool.add(menu.getCarried(), menu.getCarried().getCount());
        }
        ExternalStorageBridge.populateFromExternalStorage(menu, pool);
        return pool;
    }

    public InventoryPool copy() {
        InventoryPool clone = new InventoryPool();
        for (PoolEntry entry : this.entries) {
            if (entry.count > 0L) {
                clone.entries.add(new PoolEntry(entry.template, entry.count));
            }
        }
        return clone;
    }

    public void add(ItemStack stack, long amount) {
        if (stack == null || stack.isEmpty() || amount <= 0L) {
            return;
        }
        for (PoolEntry entry : entries) {
            if (matchesForCrafting(entry.template, stack)) {
                entry.count += amount;
                return;
            }
        }
        entries.add(new PoolEntry(stack, amount));
    }

    /**
     * Counts how many items in this pool match {@code target}.
     */
    public long countMatching(ItemStack target) {
        if (target == null || target.isEmpty()) {
            return 0L;
        }
        long total = 0L;
        for (PoolEntry entry : entries) {
            if (entry.count > 0L && matchesForCrafting(entry.template, target)) {
                total += entry.count;
            }
        }
        return total;
    }

    /**
     * Counts how many items in this pool match any alternative in {@code alternatives}.
     */
    public long countMatchingAny(List<ItemStack> alternatives) {
        if (alternatives == null || alternatives.isEmpty()) {
            return 0L;
        }
        long total = 0L;
        for (PoolEntry entry : entries) {
            if (entry.count <= 0L) {
                continue;
            }
            for (ItemStack alt : alternatives) {
                if (matchesForCrafting(entry.template, alt)) {
                    total += entry.count;
                    break;
                }
            }
        }
        return total;
    }

    /**
     * Deducts up to {@code desired} items matching {@code target} (unless {@code catalyst} is true,
     * in which case availability is checked without consuming).
     *
     * @return how many items were satisfied from the pool
     */
    public long consumeMatching(ItemStack target, long desired, boolean catalyst) {
        if (target == null || target.isEmpty() || desired <= 0L) {
            return 0L;
        }
        return consumeMatchingAny(List.of(target), desired, catalyst);
    }

    /**
     * Deducts up to {@code desired} items matching any alternative in {@code alternatives}.
     *
     * @return how many items were satisfied from the pool
     */
    public long consumeMatchingAny(List<ItemStack> alternatives, long desired, boolean catalyst) {
        if (alternatives == null || alternatives.isEmpty() || desired <= 0L) {
            return 0L;
        }
        long remaining = desired;
        for (PoolEntry entry : entries) {
            if (remaining <= 0L || entry.count <= 0L) {
                continue;
            }
            boolean match = false;
            for (ItemStack alt : alternatives) {
                if (matchesForCrafting(entry.template, alt)) {
                    match = true;
                    break;
                }
            }
            if (match) {
                long take = Math.min(entry.count, remaining);
                if (!catalyst) {
                    entry.count -= take;
                }
                remaining -= take;
            }
        }
        return desired - remaining;
    }

    /**
     * Checks whether two ItemStacks match for crafting purposes, ignoring durability / damage
     * on unstackable tools, Mystical Agriculture infusion crystals, ProjectE Philosopher's Stones, etc.
     */
    public static boolean matchesForCrafting(ItemStack a, ItemStack b) {
        if (a == null || b == null || a.isEmpty() || b.isEmpty()) {
            return false;
        }
        Item item = a.getItem();
        if (item != b.getItem()) {
            return false;
        }
        if (ItemStack.isSameItemSameTags(a, b)) {
            return true;
        }
        // Damageable or unstackable items (tools, Infusion Crystals, Philosopher's Stone, Blood Orb, etc.)
        if (a.getMaxStackSize() == 1 || a.isDamageableItem() || b.isDamageableItem()) {
            CompoundTag strippedA = stripVolatileTags(a.getTag());
            CompoundTag strippedB = stripVolatileTags(b.getTag());
            return Objects.equals(strippedA, strippedB);
        }
        return false;
    }

    /**
     * Checks whether an item behaves as a reusable crafting container/catalyst (stays in grid
     * or returns a remainder item of the same type, such as Mystical Agriculture Infusion Crystals,
     * ProjectE Philosopher's Stone, Blood Magic Blood Orb, or crafting hammers/knives).
     */
    public static boolean isReusableCraftingItem(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        try {
            if (stack.hasCraftingRemainingItem()) {
                ItemStack rem = stack.getCraftingRemainingItem();
                if (!rem.isEmpty() && rem.getItem() == stack.getItem()) {
                    return true;
                }
            }
        } catch (Exception ignored) {
        }
        String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        return id.contains("infusion_crystal")
                || id.contains("philosophers_stone")
                || id.contains("blood_orb")
                || id.contains("artisan_hammer");
    }

    private static CompoundTag stripVolatileTags(CompoundTag tag) {
        if (tag == null || tag.isEmpty()) {
            return null;
        }
        CompoundTag copy = tag.copy();
        copy.remove("Damage");
        if (copy.contains("GT.Tool", CompoundTag.TAG_COMPOUND)) {
            CompoundTag gt = copy.getCompound("GT.Tool").copy();
            gt.remove("Damage");
            copy.put("GT.Tool", gt);
        }
        return copy.isEmpty() ? null : copy;
    }
}

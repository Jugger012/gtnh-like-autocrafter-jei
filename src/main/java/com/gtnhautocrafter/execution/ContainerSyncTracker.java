package com.gtnhautocrafter.execution;

import com.gtnhautocrafter.compat.ExternalStorageBridge;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * Captures a lightweight snapshot of a container's synchronization state
 * ({@link AbstractContainerMenu#getStateId()} + slot contents hash) so the
 * tick-driven autocrafter waits cleanly for server inventory sync between steps.
 */
public final class ContainerSyncTracker {

    private ContainerSyncTracker() {
    }

    public record Snapshot(int stateId, long contentFingerprint) {
        public boolean hasChangedComparedTo(Snapshot other) {
            if (other == null) {
                return true;
            }
            return this.stateId != other.stateId || this.contentFingerprint != other.contentFingerprint;
        }
    }

    public static Snapshot capture(AbstractContainerMenu menu) {
        if (menu == null) {
            return new Snapshot(-1, 0L);
        }
        long hash = 1469598103934665603L;
        for (int i = 0; i < menu.slots.size(); i++) {
            Slot slot = menu.slots.get(i);
            ItemStack stack = slot.getItem();
            hash = mixStack(hash, i, stack);
        }
        hash = mixStack(hash, -1, menu.getCarried());
        long externalHash = ExternalStorageBridge.computeExternalStorageFingerprint(menu);
        if (externalHash != 0L) {
            hash ^= externalHash;
            hash *= 1099511628211L;
        }
        return new Snapshot(menu.getStateId(), hash);
    }

    private static long mixStack(long hash, int slotIndex, ItemStack stack) {
        hash ^= slotIndex;
        hash *= 1099511628211L;
        if (stack == null || stack.isEmpty()) {
            hash ^= 0x9E3779B97F4A7C15L;
            return hash * 1099511628211L;
        }
        hash ^= Item.getId(stack.getItem());
        hash *= 1099511628211L;
        hash ^= stack.getCount();
        hash *= 1099511628211L;
        hash ^= stack.getDamageValue();
        hash *= 1099511628211L;
        CompoundTag tag = stack.getTag();
        if (tag != null) {
            hash ^= tag.hashCode();
            hash *= 1099511628211L;
        }
        return hash;
    }
}

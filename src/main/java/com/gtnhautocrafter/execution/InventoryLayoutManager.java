package com.gtnhautocrafter.execution;

import com.gtnhautocrafter.jei.InventoryPool;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.inventory.ResultSlot;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * GTNH-style inventory layout snapshot, crafting-grid clearing, and post-craft
 * tool/crystal/stone position restoration for Project Infinity 0.1.
 */
public final class InventoryLayoutManager {

    private InventoryLayoutManager() {
    }

    public static final class LayoutSnapshot {
        private final ItemStack[] expectedPlayerSlots;

        private LayoutSnapshot(ItemStack[] expectedPlayerSlots) {
            this.expectedPlayerSlots = expectedPlayerSlots;
        }

        public int size() {
            return expectedPlayerSlots.length;
        }

        public ItemStack getExpected(int slotIndex) {
            if (slotIndex < 0 || slotIndex >= expectedPlayerSlots.length) {
                return ItemStack.EMPTY;
            }
            return expectedPlayerSlots[slotIndex];
        }
    }

    public static LayoutSnapshot snapshot(AbstractContainerMenu menu) {
        if (menu == null) {
            return new LayoutSnapshot(new ItemStack[0]);
        }
        ItemStack[] layout = new ItemStack[menu.slots.size()];
        for (int i = 0; i < menu.slots.size(); i++) {
            Slot slot = menu.slots.get(i);
            if (slot.container instanceof Inventory && !(slot instanceof ResultSlot) && slot.hasItem()) {
                layout[i] = slot.getItem().copy();
            } else {
                layout[i] = ItemStack.EMPTY;
            }
        }
        return new LayoutSnapshot(layout);
    }

    /**
     * Moves any remaining items/tools/crystals out of crafting input slots back into inventory.
     */
    public static boolean clearCraftingGrid(AbstractContainerScreen<?> screen) {
        Minecraft mc = Minecraft.getInstance();
        MultiPlayerGameMode gameMode = mc.gameMode;
        Player player = mc.player;
        if (screen == null || gameMode == null || player == null) {
            return false;
        }

        AbstractContainerMenu menu = screen.getMenu();
        if (!menu.getCarried().isEmpty()) {
            return false;
        }

        Boolean tomsCleared = com.gtnhautocrafter.compat.ExternalStorageBridge.clearTomsCraftingGrid(screen);
        if (tomsCleared != null) {
            return tomsCleared;
        }

        boolean movedAny = false;
        for (Slot slot : menu.slots) {
            if (slot.container instanceof CraftingContainer && slot.hasItem() && slot.mayPickup(player)) {
                gameMode.handleInventoryMouseClick(menu.containerId, slot.index, 0, ClickType.QUICK_MOVE, player);
                movedAny = true;
            }
        }
        return movedAny;
    }

    /**
     * Restores misplaced tools/crystals/items in the player's inventory back to their pre-craft slots.
     */
    public static void restoreLayout(AbstractContainerScreen<?> screen, LayoutSnapshot snapshot) {
        Minecraft mc = Minecraft.getInstance();
        MultiPlayerGameMode gameMode = mc.gameMode;
        Player player = mc.player;
        if (screen == null || snapshot == null || gameMode == null || player == null) {
            return;
        }

        AbstractContainerMenu menu = screen.getMenu();
        if (menu.slots.size() != snapshot.size()) {
            return;
        }

        for (int index = 0; index < menu.slots.size(); index++) {
            if (!menu.getCarried().isEmpty() || mc.screen != screen) {
                break;
            }

            ItemStack expected = snapshot.getExpected(index);
            if (expected.isEmpty()) {
                continue;
            }

            Slot target = menu.slots.get(index);
            if (!(target.container instanceof Inventory) || target instanceof ResultSlot) {
                continue;
            }
            if (isInPlace(menu, snapshot, index)) {
                continue;
            }
            if (!target.mayPlace(expected) || (target.hasItem() && !target.mayPickup(player))) {
                continue;
            }

            Slot source = findMisplacedSource(menu, snapshot, expected, player);
            if (source == null) {
                continue;
            }

            gameMode.handleInventoryMouseClick(menu.containerId, source.index, 0, ClickType.PICKUP, player);
            gameMode.handleInventoryMouseClick(menu.containerId, target.index, 0, ClickType.PICKUP, player);
            if (!menu.getCarried().isEmpty()) {
                gameMode.handleInventoryMouseClick(menu.containerId, source.index, 0, ClickType.PICKUP, player);
            }
        }
    }

    private static boolean isInPlace(AbstractContainerMenu menu, LayoutSnapshot snapshot, int index) {
        ItemStack expected = snapshot.getExpected(index);
        if (expected.isEmpty()) {
            return false;
        }
        return InventoryPool.matchesForCrafting(expected, menu.slots.get(index).getItem());
    }

    private static Slot findMisplacedSource(
            AbstractContainerMenu menu,
            LayoutSnapshot snapshot,
            ItemStack expected,
            Player player) {
        for (int i = 0; i < menu.slots.size(); i++) {
            Slot slot = menu.slots.get(i);
            if (!(slot.container instanceof Inventory) || slot instanceof ResultSlot) {
                continue;
            }
            if (!slot.hasItem() || !slot.mayPickup(player)) {
                continue;
            }
            if (isInPlace(menu, snapshot, i)) {
                continue;
            }
            if (InventoryPool.matchesForCrafting(expected, slot.getItem())) {
                return slot;
            }
        }
        return null;
    }
}

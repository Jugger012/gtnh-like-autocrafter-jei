package com.gtnhautocrafter.compat;

import com.gtnhautocrafter.GtnhAutoCrafterMod;
import com.gtnhautocrafter.jei.InventoryPool;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collection;
import java.util.List;

/**
 * Reflection-based, zero-hard-dependency integration bridge for external storage terminals:
 * <ul>
 *   <li><b>Applied Energistics 2 (AE2)</b>: {@code MEStorageMenu} / {@code CraftingTermMenu} /
 *       {@code WirelessCraftingTermMenu} (reads live ME network inventory via {@code IClientRepo}
 *       and triggers {@code CraftingTermSlot} crafting via {@code InventoryActionPacket}).</li>
 *   <li><b>Tom's Simple Storage Mod</b>: {@code StorageTerminalMenu} / {@code CraftingTerminalMenu}
 *       (reads live connected chest/barrel network inventory via {@code itemListClient}).</li>
 * </ul>
 */
public final class ExternalStorageBridge {

    private static final String AE2_STORAGE_MENU = "appeng.menu.me.common.MEStorageMenu";
    private static final String AE2_ITEM_KEY = "appeng.api.stacks.AEItemKey";
    private static final String AE2_CRAFTING_TERM_SLOT = "appeng.menu.slot.CraftingTermSlot";
    private static final String AE2_INVENTORY_ACTION = "appeng.helpers.InventoryAction";
    private static final String AE2_INVENTORY_ACTION_PACKET = "appeng.core.sync.packets.InventoryActionPacket";
    private static final String AE2_NETWORK_HANDLER = "appeng.core.sync.network.NetworkHandler";

    private static final String TOMS_STORAGE_MENU = "com.tom.storagemod.gui.StorageTerminalMenu";

    private static boolean ae2Checked = false;
    private static boolean ae2Available = false;
    private static Class<?> ae2StorageMenuClass;
    private static Class<?> ae2ItemKeyClass;
    private static Method ae2GetClientRepo;
    private static Method ae2GetAllEntries;
    private static Method ae2EntryGetWhat;
    private static Method ae2EntryGetStoredAmount;
    private static Method ae2ItemKeyToStack;

    private static boolean ae2PacketChecked = false;
    private static boolean ae2PacketAvailable = false;
    private static Object ae2ActionCraftShift;
    private static Object ae2ActionCraftItem;
    private static Object ae2ActionEmptyItem;
    private static Constructor<?> ae2PacketCtor;
    private static Method ae2NetworkInstance;
    private static Method ae2NetworkSendToServer;

    private static boolean tomsChecked = false;
    private static boolean tomsAvailable = false;
    private static Class<?> tomsStorageMenuClass;
    private static Field tomsItemListClientField;
    private static Method tomsStoredGetStack;
    private static Method tomsStoredGetQuantity;

    private ExternalStorageBridge() {
    }

    /**
     * Adds all items stored in an open AE2 ME Network or Tom's Simple Storage network
     * into {@code pool} so recursive planning and hover tooltips see network contents.
     */
    public static void populateFromExternalStorage(AbstractContainerMenu menu, InventoryPool pool) {
        if (menu == null || pool == null) {
            return;
        }
        populateFromAe2(menu, pool);
        populateFromTomsStorage(menu, pool);
    }

    /**
     * Computes a lightweight fingerprint of external storage network contents (AE2 / Tom's Storage)
     * so {@link com.gtnhautocrafter.execution.ContainerSyncTracker} detects network inventory updates
     * even when {@code menu.getStateId()} does not change.
     */
    public static long computeExternalStorageFingerprint(AbstractContainerMenu menu) {
        if (menu == null) {
            return 0L;
        }
        long hash = 0L;
        hash ^= computeAe2Fingerprint(menu);
        hash ^= computeTomsFingerprint(menu);
        return hash;
    }

    /**
     * Returns {@code true} if {@code menu} is an AE2 {@code MEStorageMenu} / {@code CraftingTermMenu}.
     */
    public static boolean isAe2StorageMenu(AbstractContainerMenu menu) {
        ensureAe2Reflection();
        return menu != null && ae2Available && ae2StorageMenuClass.isInstance(menu);
    }

    /**
     * Returns {@code true} if {@code menu} is a Refined Storage {@code GridContainerMenu}.
     */
    public static boolean isRefinedStorageGridMenu(AbstractContainerMenu menu) {
        return menu != null && menu.getClass().getName().startsWith("com.refinedmods.refinedstorage.");
    }

    /**
     * Returns {@code true} if {@code slot} is an AE2 {@code CraftingTermSlot}.
     */
    public static boolean isAe2CraftingTermSlot(Slot slot) {
        return slot != null && AE2_CRAFTING_TERM_SLOT.equals(slot.getClass().getName());
    }

    /**
     * Sends AE2's {@code InventoryActionPacket(InventoryAction.CRAFT_SHIFT, slot.index, 0)}
     * to the server so AE2 Crafting Terminals craft 1 full stack into player inventory in a single packet.
     *
     * @return {@code true} if the AE2 packet was sent successfully, {@code false} otherwise.
     */
    public static boolean tryCraftAe2Output(Slot outputSlot) {
        if (!isAe2CraftingTermSlot(outputSlot)) {
            return false;
        }
        ensureAe2PacketReflection();
        if (!ae2PacketAvailable) {
            return false;
        }
        try {
            Object packet = ae2PacketCtor.newInstance(ae2ActionCraftShift, outputSlot.index, 0L);
            Object network = ae2NetworkInstance.invoke(null);
            if (network != null) {
                ae2NetworkSendToServer.invoke(network, packet);
                return true;
            }
        } catch (Throwable t) {
            GtnhAutoCrafterMod.LOGGER.debug("Failed to send AE2 InventoryActionPacket", t);
        }
        return false;
    }

    /**
     * Crafts an exact partial-stack count ({@code batches < maxStackBatches}) from an AE2 {@code CraftingTermSlot}
     * without overcrafting a full stack of 64, then stows the carried result into player inventory.
     */
    public static boolean tryCraftAe2ExactBatches(AbstractContainerMenu menu, Slot outputSlot, int batches) {
        if (batches <= 0 || menu == null || !isAe2CraftingTermSlot(outputSlot)) {
            return false;
        }
        ensureAe2PacketReflection();
        if (!ae2PacketAvailable || ae2ActionCraftItem == null) {
            return false;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.gameMode == null || mc.player == null) {
            return false;
        }
        try {
            Object network = ae2NetworkInstance.invoke(null);
            if (network == null) {
                return false;
            }
            ItemStack expected = outputSlot.getItem().copy();
            int perBatch = Math.max(1, expected.getCount());
            int maxCursorBatches = Math.max(1, expected.getMaxStackSize() / perBatch);
            int remaining = batches;

            while (remaining > 0) {
                int chunk = Math.min(remaining, maxCursorBatches);
                for (int i = 0; i < chunk; i++) {
                    Object packet = ae2PacketCtor.newInstance(ae2ActionCraftItem, outputSlot.index, 0L);
                    ae2NetworkSendToServer.invoke(network, packet);
                }
                remaining -= chunk;

                // Stow carried items into player inventory (or empty slot)
                Slot stowSlot = findAe2PlayerStowSlot(menu, expected);
                if (stowSlot != null) {
                    mc.gameMode.handleInventoryMouseClick(
                            menu.containerId, stowSlot.index, 0, net.minecraft.world.inventory.ClickType.PICKUP, mc.player);
                } else if (ae2ActionEmptyItem != null) {
                    Object emptyPkt = ae2PacketCtor.newInstance(ae2ActionEmptyItem, outputSlot.index, 0L);
                    ae2NetworkSendToServer.invoke(network, emptyPkt);
                }
            }
            return true;
        } catch (Throwable t) {
            GtnhAutoCrafterMod.LOGGER.debug("Failed to send exact AE2 CRAFT_ITEM packets", t);
            return false;
        }
    }

    private static Slot findAe2PlayerStowSlot(AbstractContainerMenu menu, ItemStack stackToStow) {
        for (int i = menu.slots.size() - 1; i >= 0; i--) {
            Slot s = menu.slots.get(i);
            if (s.container instanceof net.minecraft.world.entity.player.Inventory && s.hasItem() && s.mayPlace(stackToStow)) {
                ItemStack existing = s.getItem();
                if (ItemStack.isSameItemSameTags(existing, stackToStow)
                        && existing.getCount() < existing.getMaxStackSize()) {
                    return s;
                }
            }
        }
        for (int i = menu.slots.size() - 1; i >= 0; i--) {
            Slot s = menu.slots.get(i);
            if (s.container instanceof net.minecraft.world.entity.player.Inventory && !s.hasItem() && s.mayPlace(stackToStow)) {
                return s;
            }
        }
        return null;
    }

    // ---- AE2 Reflection ----

    private static void ensureAe2Reflection() {
        if (ae2Checked) {
            return;
        }
        ae2Checked = true;
        try {
            ae2StorageMenuClass = Class.forName(AE2_STORAGE_MENU);
            ae2ItemKeyClass = Class.forName(AE2_ITEM_KEY);
            Class<?> clientRepoClass = Class.forName("appeng.menu.me.common.IClientRepo");
            Class<?> gridEntryClass = Class.forName("appeng.menu.me.common.GridInventoryEntry");

            ae2GetClientRepo = ae2StorageMenuClass.getMethod("getClientRepo");
            ae2GetAllEntries = clientRepoClass.getMethod("getAllEntries");
            ae2EntryGetWhat = gridEntryClass.getMethod("getWhat");
            ae2EntryGetStoredAmount = gridEntryClass.getMethod("getStoredAmount");
            ae2ItemKeyToStack = ae2ItemKeyClass.getMethod("toStack", int.class);
            ae2Available = true;
        } catch (Throwable ignored) {
            ae2Available = false;
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void ensureAe2PacketReflection() {
        if (ae2PacketChecked) {
            return;
        }
        ae2PacketChecked = true;
        try {
            Class<?> actionEnum = Class.forName(AE2_INVENTORY_ACTION);
            ae2ActionCraftShift = Enum.valueOf((Class<? extends Enum>) actionEnum, "CRAFT_SHIFT");
            ae2ActionCraftItem = Enum.valueOf((Class<? extends Enum>) actionEnum, "CRAFT_ITEM");
            try {
                ae2ActionEmptyItem = Enum.valueOf((Class<? extends Enum>) actionEnum, "EMPTY_ITEM");
            } catch (IllegalArgumentException ignored) {
                ae2ActionEmptyItem = null;
            }

            Class<?> packetClass = Class.forName(AE2_INVENTORY_ACTION_PACKET);
            ae2PacketCtor = packetClass.getConstructor(actionEnum, int.class, long.class);

            Class<?> networkClass = Class.forName(AE2_NETWORK_HANDLER);
            ae2NetworkInstance = networkClass.getMethod("instance");
            Class<?> basePacketClass = Class.forName("appeng.core.sync.BasePacket");
            ae2NetworkSendToServer = networkClass.getMethod("sendToServer", basePacketClass);
            ae2PacketAvailable = true;
        } catch (Throwable ignored) {
            ae2PacketAvailable = false;
        }
    }

    private static void populateFromAe2(AbstractContainerMenu menu, InventoryPool pool) {
        ensureAe2Reflection();
        if (!ae2Available || !ae2StorageMenuClass.isInstance(menu)) {
            return;
        }
        try {
            Object repo = ae2GetClientRepo.invoke(menu);
            if (repo == null) {
                return;
            }
            Object entriesObj = ae2GetAllEntries.invoke(repo);
            if (!(entriesObj instanceof Collection<?> entries)) {
                return;
            }
            for (Object entry : entries) {
                if (entry == null) {
                    continue;
                }
                long amount = (long) ae2EntryGetStoredAmount.invoke(entry);
                if (amount <= 0L) {
                    continue;
                }
                Object what = ae2EntryGetWhat.invoke(entry);
                if (what != null && ae2ItemKeyClass.isInstance(what)) {
                    ItemStack stack = (ItemStack) ae2ItemKeyToStack.invoke(what, 1);
                    if (stack != null && !stack.isEmpty()) {
                        pool.add(stack, amount);
                    }
                }
            }
        } catch (Throwable t) {
            GtnhAutoCrafterMod.LOGGER.debug("Failed to read AE2 client repo", t);
        }
    }

    private static long computeAe2Fingerprint(AbstractContainerMenu menu) {
        ensureAe2Reflection();
        if (!ae2Available || !ae2StorageMenuClass.isInstance(menu)) {
            return 0L;
        }
        try {
            Object repo = ae2GetClientRepo.invoke(menu);
            if (repo == null) {
                return 0L;
            }
            Object entriesObj = ae2GetAllEntries.invoke(repo);
            if (!(entriesObj instanceof Collection<?> entries)) {
                return 0L;
            }
            long hash = 0x517CC1B727220A95L ^ entries.size();
            for (Object entry : entries) {
                if (entry == null) {
                    continue;
                }
                long amount = (long) ae2EntryGetStoredAmount.invoke(entry);
                if (amount <= 0L) {
                    continue;
                }
                hash += amount * 31L;
            }
            return hash;
        } catch (Throwable ignored) {
            return 0L;
        }
    }

    // ---- Tom's Simple Storage Reflection ----

    /**
     * Returns {@code true} if {@code menu} is Tom's Simple Storage {@code CraftingTerminalMenu}
     * (implements {@code com.tom.storagemod.util.IAutoFillTerminal}).
     */
    public static boolean isTomsCraftingTerminalMenu(AbstractContainerMenu menu) {
        if (menu == null) {
            return false;
        }
        Class<?> current = menu.getClass();
        while (current != null && current != Object.class) {
            String name = current.getName();
            if ("com.tom.storagemod.gui.CraftingTerminalMenu".equals(name)
                    || "com.tom.storagemod.menu.CraftingTerminalMenu".equals(name)) {
                return true;
            }
            for (Class<?> iface : current.getInterfaces()) {
                if ("com.tom.storagemod.util.IAutoFillTerminal".equals(iface.getName())) {
                    return true;
                }
            }
            current = current.getSuperclass();
        }
        return false;
    }

    /**
     * Checks whether any child {@link EditBox} widget on {@code screen} (including Tom's Simple Storage's
     * {@code PlatformEditBox searchField}, which calls {@code searchField.setFocused(true)} directly without
     * setting {@code Screen.getFocused()}) currently has keyboard focus and can consume text input.
     */
    public static boolean hasFocusedEditBox(Screen screen) {
        if (screen == null) {
            return false;
        }
        if (screen.getFocused() instanceof EditBox box && box.canConsumeInput()) {
            return true;
        }
        for (GuiEventListener child : screen.children()) {
            if (child instanceof EditBox box && box.canConsumeInput()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Sends Tom's Simple Storage's built-in "Clear Crafting Grid" button packet ({@code id = 0})
     * if any of the 3x3 crafting matrix slots (indices 1..9 in {@code CraftingTerminalMenu}) contain items.
     * This pushes leftover items directly back into the storage network instead of cluttering player inventory,
     * and handles {@code CraftingTerminalMenu.SlotCrafting} (whose container is {@code CraftingMatrix}).
     *
     * @return {@code Boolean.TRUE} if Tom's clear packet was sent, {@code Boolean.FALSE} if it is a Tom's
     *         Crafting Terminal whose grid is already empty, or {@code null} if not a Tom's Crafting Terminal.
     */
    public static Boolean clearTomsCraftingGrid(AbstractContainerScreen<?> screen) {
        if (screen == null) {
            return null;
        }
        AbstractContainerMenu menu = screen.getMenu();
        if (!isTomsCraftingTerminalMenu(menu)) {
            return null;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.gameMode == null || !menu.getCarried().isEmpty()) {
            return Boolean.FALSE;
        }
        boolean hasGridItems = false;
        int limit = Math.min(10, menu.slots.size());
        for (int i = 1; i < limit; i++) {
            if (menu.slots.get(i).hasItem()) {
                hasGridItems = true;
                break;
            }
        }
        if (!hasGridItems) {
            return Boolean.FALSE;
        }
        mc.gameMode.handleInventoryButtonClick(menu.containerId, 0);
        return Boolean.TRUE;
    }

    private static void ensureTomsReflection() {
        if (tomsChecked) {
            return;
        }
        tomsChecked = true;
        try {
            tomsStorageMenuClass = Class.forName(TOMS_STORAGE_MENU);
            try {
                tomsItemListClientField = tomsStorageMenuClass.getField("itemList");
            } catch (NoSuchFieldException e) {
                tomsItemListClientField = tomsStorageMenuClass.getField("itemListClient");
            }
            Class<?> storedStackClass = Class.forName("com.tom.storagemod.util.StoredItemStack");
            tomsStoredGetStack = storedStackClass.getMethod("getStack");
            tomsStoredGetQuantity = storedStackClass.getMethod("getQuantity");
            tomsAvailable = true;
        } catch (Throwable ignored) {
            tomsAvailable = false;
        }
    }

    private static List<?> extractTomsStoredList(AbstractContainerMenu menu) {
        ensureTomsReflection();
        if (tomsAvailable && tomsStorageMenuClass.isInstance(menu)) {
            try {
                Object listObj = tomsItemListClientField.get(menu);
                if (listObj instanceof List<?> list && !list.isEmpty()) {
                    return list;
                }
            } catch (Throwable ignored) {
            }
            try {
                Field clientField = tomsStorageMenuClass.getField("itemListClient");
                Object listObj = clientField.get(menu);
                if (listObj instanceof List<?> list) {
                    return list;
                }
            } catch (Throwable ignored) {
            }
        }
        // Package-agnostic fallback via IAutoFillTerminal.getStoredItems()
        if (menu.getClass().getName().startsWith("com.tom.storagemod.")) {
            try {
                Method m = menu.getClass().getMethod("getStoredItems");
                Object res = m.invoke(menu);
                if (res instanceof List<?> list) {
                    return list;
                }
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    private static void populateFromTomsStorage(AbstractContainerMenu menu, InventoryPool pool) {
        List<?> list = extractTomsStoredList(menu);
        if (list == null || list.isEmpty()) {
            return;
        }
        try {
            Method getStack = tomsStoredGetStack;
            Method getQty = tomsStoredGetQuantity;
            for (Object stored : list) {
                if (stored == null) {
                    continue;
                }
                if (getStack == null || getQty == null) {
                    getStack = stored.getClass().getMethod("getStack");
                    getQty = stored.getClass().getMethod("getQuantity");
                }
                long qty = ((Number) getQty.invoke(stored)).longValue();
                if (qty <= 0L) {
                    continue;
                }
                ItemStack stack = (ItemStack) getStack.invoke(stored);
                if (stack != null && !stack.isEmpty()) {
                    pool.add(stack, qty);
                }
            }
        } catch (Throwable t) {
            GtnhAutoCrafterMod.LOGGER.debug("Failed to read Tom's Simple Storage items", t);
        }
    }

    private static long computeTomsFingerprint(AbstractContainerMenu menu) {
        List<?> list = extractTomsStoredList(menu);
        if (list == null) {
            return 0L;
        }
        try {
            Method getStack = tomsStoredGetStack;
            Method getQty = tomsStoredGetQuantity;
            long hash = 0x9E3779B97F4A7C15L ^ list.size();
            for (Object stored : list) {
                if (stored == null) {
                    continue;
                }
                if (getStack == null || getQty == null) {
                    getStack = stored.getClass().getMethod("getStack");
                    getQty = stored.getClass().getMethod("getQuantity");
                }
                long qty = ((Number) getQty.invoke(stored)).longValue();
                if (qty <= 0L) {
                    continue;
                }
                ItemStack stack = (ItemStack) getStack.invoke(stored);
                int itemId = (stack != null && !stack.isEmpty()) ? Item.getId(stack.getItem()) : 0;
                hash += (qty * 31L) ^ itemId;
            }
            return hash;
        } catch (Throwable ignored) {
            return 0L;
        }
    }
}

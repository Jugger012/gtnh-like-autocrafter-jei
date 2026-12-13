package com.gtnhautocrafter.client;

import com.gtnhautocrafter.config.AutoCrafterConfig;
import com.gtnhautocrafter.core.CraftAmountMath;
import com.gtnhautocrafter.execution.AutoCraftManager;
import com.gtnhautocrafter.jei.AutoCrafterJeiPlugin;
import com.gtnhautocrafter.jei.InventoryPool;
import com.gtnhautocrafter.jei.JeiRecipeNode;
import com.gtnhautocrafter.jei.JeiRecipesGuiBridge;
import com.gtnhautocrafter.jei.JeiTreeBuilder;
import com.mojang.blaze3d.platform.InputConstants;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.gui.IRecipeLayoutDrawable;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import org.lwjgl.glfw.GLFW;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Optional;

/**
 * Handles GUI keybinds ({@code Shift+C}, {@code Ctrl+C}, {@code Alt+C}, {@code Shift+H}, {@code ESC})
 * across container screens and JEI's {@code RecipesGui}.
 */
public final class InputHandler {

    /** GLFW key code of the autocraft trigger key currently held down, or -1. Used to ignore key-repeat events. */
    private static int heldTriggerKey = -1;

    @SubscribeEvent
    public void onKeyReleased(ScreenEvent.KeyReleased.Pre event) {
        if (event.getKeyCode() == heldTriggerKey) {
            heldTriggerKey = -1;
        }
    }

    /** Called every client tick: forget the held key if it was released outside a screen. */
    public static void tickKeyState() {
        if (heldTriggerKey < 0) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (!InputConstants.isKeyDown(mc.getWindow().getWindow(), heldTriggerKey)) {
            heldTriggerKey = -1;
        }
    }

    @SubscribeEvent
    public void onKeyPressed(ScreenEvent.KeyPressed.Pre event) {
        Screen screen = event.getScreen();
        int keyCode = event.getKeyCode();
        int scanCode = event.getScanCode();

        AutoCraftManager manager = AutoCraftManager.getInstance();

        // Always allow Escape or the dedicated Cancel key to stop an active autocraft without closing the GUI
        if (manager.isRunning()) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE || KeyBindings.matchesKeyPress(KeyBindings.CANCEL_AUTOCRAFT, keyCode, scanCode)) {
                manager.cancelCurrentJob(true);
                event.setCanceled(true);
                return;
            }
        }

        // Heart / Set Default Autocraft Recipe inside JEI's RecipesGui (default Shift + H)
        if (JeiRecipesGuiBridge.isRecipesGui(screen)
                && KeyBindings.matchesKeyPress(KeyBindings.FAVORITE_RECIPE, keyCode, scanCode)) {
            if (!isTextInputFocused(screen) || hasAnyModifierDown()) {
                if (triggerHeartHoveredRecipe(screen)) {
                    event.setCanceled(true);
                }
                return;
            }
        }

        boolean amountKey = KeyBindings.matchesKeyPress(KeyBindings.AUTOCRAFT_AMOUNT, keyCode, scanCode);
        boolean bulkKey = KeyBindings.matchesKeyPress(KeyBindings.AUTOCRAFT_BULK, keyCode, scanCode);
        boolean craftKey = KeyBindings.matchesKeyPress(KeyBindings.AUTOCRAFT, keyCode, scanCode);

        if (!amountKey && !bulkKey && !craftKey) {
            return;
        }

        if (isTextInputFocused(screen) && !shouldAllowHotkeyOverSearch(screen, keyCode)) {
            return;
        }

        // Holding Shift+C slightly too long makes the OS send key-repeat events, which Minecraft forwards to
        // screens as extra key presses. Each one used to start a fresh job (or restart the running one with a
        // stale goal offset), so a single Shift+C crafted 2+ items. Only react to the initial press, and never
        // restart a job that is already running.
        if (heldTriggerKey == keyCode || manager.isRunning()) {
            event.setCanceled(true);
            return;
        }
        heldTriggerKey = keyCode;

        boolean bulkMode = bulkKey || (craftKey && Screen.hasControlDown());

        if (JeiRecipesGuiBridge.isRecipesGui(screen)) {
            if (triggerJeiRecipesGuiAutocraft(screen, bulkMode, amountKey)) {
                event.setCanceled(true);
            }
            return;
        }

        if (screen instanceof AbstractContainerScreen<?> containerScreen) {
            if (triggerContainerAutocraft(containerScreen, bulkMode, amountKey)) {
                event.setCanceled(true);
            }
        }
    }

    @SubscribeEvent
    public void onScreenClosing(ScreenEvent.Closing event) {
        AutoCraftManager manager = AutoCraftManager.getInstance();
        if (manager.isRunning() && manager.getActiveJob() != null
                && event.getScreen() == manager.getActiveJob().getScreen()) {
            manager.cancelCurrentJob(false);
        }
    }

    @SubscribeEvent
    public void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        AutoCraftManager.getInstance().cancelCurrentJob(false);
    }

    private boolean triggerHeartHoveredRecipe(Screen recipesGui) {
        double mouseX = getMouseGuiX();
        double mouseY = getMouseGuiY();
        IRecipeLayoutDrawable<?> drawable = JeiRecipesGuiBridge.getHoveredRecipeDrawable(recipesGui, mouseX, mouseY);
        if (drawable == null) {
            return false;
        }
        JeiRecipeNode<?> node = JeiTreeBuilder.wrapDrawable(drawable);
        if (node != null && node.getRegistryName() != null && !node.getPrimaryOutput().isEmpty()) {
            RecipeFilterHandler.toggleHeartWithFeedback(node);
            return true;
        }
        return false;
    }

    private boolean triggerJeiRecipesGuiAutocraft(Screen recipesGui, boolean bulkMode, boolean askAmount) {
        Screen parent = JeiRecipesGuiBridge.getParentScreen(recipesGui);
        if (!(parent instanceof AbstractContainerScreen<?> targetScreen)) {
            AutoCraftManager.getInstance().showBanner(
                    AutoCraftManager.BannerKind.WARNING,
                    Component.translatable("status.gtnhautocrafterjei.no_handler"),
                    List.of()
            );
            return true;
        }

        double mouseX = getMouseGuiX();
        double mouseY = getMouseGuiY();

        // 1. If mouse is directly over a recipe card in JEI's RecipesGui, craft that exact recipe!
        IRecipeLayoutDrawable<?> hoveredDrawable = JeiRecipesGuiBridge.getHoveredRecipeDrawable(recipesGui, mouseX, mouseY);
        JeiRecipeNode<?> resolvedNode = null;
        if (hoveredDrawable != null) {
            resolvedNode = JeiTreeBuilder.wrapDrawable(hoveredDrawable);
        }

        // 2. Otherwise check if mouse is over an item in JEI's sidebars / overlays
        if (resolvedNode == null) {
            ItemStack hoveredStack = getHoveredItemStack(null);
            if (!hoveredStack.isEmpty()) {
                InventoryPool livePool = InventoryPool.fromScreen(targetScreen);
                resolvedNode = JeiTreeBuilder.resolveRootRecipeForStack(hoveredStack, targetScreen, livePool);
                if (resolvedNode == null) {
                    AutoCraftManager.getInstance().showBanner(
                            AutoCraftManager.BannerKind.WARNING,
                            Component.translatable("status.gtnhautocrafterjei.no_recipe_for_item",
                                    JeiTreeBuilder.formatStackName(hoveredStack)),
                            List.of()
                    );
                    return true;
                }
            }
        }

        if (resolvedNode == null) {
            AutoCraftManager.getInstance().showBanner(
                    AutoCraftManager.BannerKind.WARNING,
                    Component.translatable("status.gtnhautocrafterjei.no_target"),
                    List.of()
            );
            return true;
        }

        if (askAmount) {
            Minecraft.getInstance().setScreen(new CraftAmountScreen(targetScreen, recipesGui, resolvedNode, 0));
            return true;
        }

        long batches = bulkMode
                ? CraftAmountMath.batchesForItems(AutoCrafterConfig.BULK_CRAFT_AMOUNT.get(), resolvedNode.getOutputCount())
                : 1L;
        Minecraft.getInstance().setScreen(targetScreen);
        AutoCraftManager.getInstance().startJob(targetScreen, resolvedNode, batches);
        return true;
    }

    private boolean triggerContainerAutocraft(AbstractContainerScreen<?> screen, boolean bulkMode, boolean askAmount) {
        AutoCraftManager manager = AutoCraftManager.getInstance();
        ItemStack hoveredStack = getHoveredItemStack(screen);

        if (hoveredStack.isEmpty()) {
            manager.showBanner(
                    AutoCraftManager.BannerKind.WARNING,
                    Component.translatable("status.gtnhautocrafterjei.no_target"),
                    List.of()
            );
            return true;
        }

        InventoryPool livePool = InventoryPool.fromScreen(screen);
        JeiRecipeNode<?> recipeNode = JeiTreeBuilder.resolveRootRecipeForStack(hoveredStack, screen, livePool);
        if (recipeNode == null) {
            manager.showBanner(
                    AutoCraftManager.BannerKind.WARNING,
                    Component.translatable("status.gtnhautocrafterjei.no_recipe_for_item",
                            JeiTreeBuilder.formatStackName(hoveredStack)),
                    List.of()
            );
            return true;
        }

        if (askAmount) {
            Minecraft.getInstance().setScreen(new CraftAmountScreen(screen, screen, recipeNode, 0));
            return true;
        }

        long batches = bulkMode
                ? CraftAmountMath.batchesForItems(AutoCrafterConfig.BULK_CRAFT_AMOUNT.get(), recipeNode.getOutputCount())
                : 1L;
        manager.startJob(screen, recipeNode, batches);
        return true;
    }

    private ItemStack getHoveredItemStack(@Nullable AbstractContainerScreen<?> containerScreen) {
        IJeiRuntime runtime = AutoCrafterJeiPlugin.getRuntime();
        if (runtime != null) {
            // 1. JEI Right Ingredient List Overlay
            ItemStack fromList = runtime.getIngredientListOverlay().getIngredientUnderMouse(VanillaTypes.ITEM_STACK);
            if (fromList != null && !fromList.isEmpty()) {
                return fromList;
            }
            // 2. JEI Left Bookmark Overlay
            ItemStack fromBookmark = runtime.getBookmarkOverlay().getIngredientUnderMouse(VanillaTypes.ITEM_STACK);
            if (fromBookmark != null && !fromBookmark.isEmpty()) {
                return fromBookmark;
            }
            // 3. JEI RecipesGui ingredient slot under mouse
            Optional<ItemStack> fromRecipes = runtime.getRecipesGui().getIngredientUnderMouse(VanillaTypes.ITEM_STACK);
            if (fromRecipes.isPresent() && !fromRecipes.get().isEmpty()) {
                return fromRecipes.get();
            }
        }

        // 4. Container / Player Inventory / Crafting Station / Chest slot under mouse
        if (containerScreen != null) {
            Slot slot = containerScreen.getSlotUnderMouse();
            if (slot != null && slot.hasItem()) {
                return slot.getItem();
            }
        }

        return ItemStack.EMPTY;
    }

    private boolean isTextInputFocused(Screen screen) {
        if (RecipeFilterHandler.isFilterFocused(screen)) {
            return true;
        }
        IJeiRuntime runtime = AutoCrafterJeiPlugin.getRuntime();
        if (runtime != null && runtime.getIngredientListOverlay().hasKeyboardFocus()) {
            return true;
        }
        return com.gtnhautocrafter.compat.ExternalStorageBridge.hasFocusedEditBox(screen);
    }

    private boolean hasAnyModifierDown() {
        return Screen.hasShiftDown() || Screen.hasControlDown() || Screen.hasAltDown();
    }

    private boolean shouldAllowHotkeyOverSearch(Screen screen, int keyCode) {
        if (Screen.hasAltDown()) {
            return true;
        }
        if (Screen.hasControlDown()
                && keyCode != GLFW.GLFW_KEY_A
                && keyCode != GLFW.GLFW_KEY_V
                && keyCode != GLFW.GLFW_KEY_X) {
            return true;
        }
        if (Screen.hasShiftDown()) {
            if (JeiRecipesGuiBridge.isRecipesGui(screen)) {
                return JeiRecipesGuiBridge.getHoveredRecipeDrawable(screen, getMouseGuiX(), getMouseGuiY()) != null
                        || !getHoveredItemStack(null).isEmpty();
            }
            if (screen instanceof AbstractContainerScreen<?> cs) {
                return !getHoveredItemStack(cs).isEmpty();
            }
        }
        return false;
    }

    private static double getMouseGuiX() {
        Minecraft mc = Minecraft.getInstance();
        return mc.mouseHandler.xpos() * mc.getWindow().getGuiScaledWidth() / mc.getWindow().getScreenWidth();
    }

    private static double getMouseGuiY() {
        Minecraft mc = Minecraft.getInstance();
        return mc.mouseHandler.ypos() * mc.getWindow().getGuiScaledHeight() / mc.getWindow().getScreenHeight();
    }
}

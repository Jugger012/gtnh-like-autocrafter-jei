package com.gtnhautocrafter.client;

import com.gtnhautocrafter.config.AutoCrafterConfig;
import com.gtnhautocrafter.execution.AutoCraftManager;
import com.gtnhautocrafter.jei.FavoriteRecipeStore;
import com.gtnhautocrafter.jei.JeiRecipeNode;
import com.gtnhautocrafter.jei.JeiRecipesGuiBridge;
import com.gtnhautocrafter.jei.JeiRecipesGuiBridge.CapturedLookup;
import com.gtnhautocrafter.jei.JeiRecipesGuiBridge.FilterResult;
import com.gtnhautocrafter.jei.JeiRecipesGuiBridge.PanelLayout;
import com.gtnhautocrafter.jei.JeiTreeBuilder;
import mezz.jei.api.gui.IRecipeLayoutDrawable;
import mezz.jei.api.recipe.category.IRecipeCategory;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import org.lwjgl.glfw.GLFW;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;

/**
 * Adds two GTNH-style enhancements to JEI's {@code RecipesGui}:
 * <ol>
 *   <li>Live recipe name filter bar below (or above for extra-large recipes) the JEI recipe panel.</li>
 *   <li>Clickable ♥ heart badges on each visible JEI recipe card to set/clear default autocraft recipes.</li>
 * </ol>
 */
public final class RecipeFilterHandler {

    private static final int BAR_HEIGHT = 16;
    private static final int CLEAR_BTN_WIDTH = 16;
    private static final int SCOPE_BTN_WIDTH = 28;
    private static final int GAP = 2;
    private static final int HEART_SIZE = 11;

    private static final Map<Screen, FilterState> STATES = new WeakHashMap<>();

    private static final class FilterState {
        @Nullable
        CapturedLookup captured;
        @Nullable
        Object lastObservedLookupIdentity;
        EditBox searchBox;
        Button scopeButton;
        Button clearButton;
        String query = "";
        boolean currentTabOnly;
        @Nullable
        IRecipeCategory<?> lockedTabCategory;
        FilterResult lastResult = new FilterResult(0, 0, false);

        FilterState(boolean currentTabOnly) {
            this.currentTabOnly = currentTabOnly;
        }
    }

    public static boolean isFilterFocused(@Nullable Screen screen) {
        if (!JeiRecipesGuiBridge.isRecipesGui(screen)) {
            return false;
        }
        FilterState state = STATES.get(screen);
        return state != null && state.searchBox != null && state.searchBox.isFocused();
    }

    @SubscribeEvent
    public void onScreenInit(ScreenEvent.Init.Post event) {
        Screen screen = event.getScreen();
        if (!JeiRecipesGuiBridge.isRecipesGui(screen) || !AutoCrafterConfig.ENABLE_RECIPE_NAME_FILTER.get()) {
            return;
        }

        FilterState state = STATES.computeIfAbsent(
                screen,
                s -> new FilterState(AutoCrafterConfig.RECIPE_FILTER_CURRENT_TAB_ONLY.get())
        );

        CapturedLookup fresh = JeiRecipesGuiBridge.captureCurrentLookup(screen);
        if (fresh != null) {
            state.captured = fresh;
            state.lastObservedLookupIdentity = JeiRecipesGuiBridge.getRawLookupStateIdentity(screen);
            int total = fresh.totalRecipes();
            state.lastResult = new FilterResult(total, total, total == 0);
        }

        Font font = Minecraft.getInstance().font;
        FilterState activeState = state;

        EditBox box = new EditBox(
                font,
                0,
                0,
                120,
                BAR_HEIGHT,
                Component.translatable("gui.gtnhautocrafterjei.recipe_filter.placeholder")
        );
        box.setMaxLength(128);
        box.setHint(Component.translatable("gui.gtnhautocrafterjei.recipe_filter.placeholder"));
        box.setTooltip(Tooltip.create(Component.translatable("gui.gtnhautocrafterjei.recipe_filter.tooltip")));
        box.setValue(activeState.query);
        box.setResponder(newQuery -> {
            if (!newQuery.equals(activeState.query)) {
                activeState.query = newQuery;
                reapplyFilter(screen, activeState);
            }
        });

        Button scopeBtn = Button.builder(
                        scopeLabel(activeState.currentTabOnly),
                        btn -> {
                            activeState.currentTabOnly = !activeState.currentTabOnly;
                            activeState.lockedTabCategory = activeState.currentTabOnly
                                    ? JeiRecipesGuiBridge.getSelectedCategory(screen)
                                    : null;
                            btn.setMessage(scopeLabel(activeState.currentTabOnly));
                            reapplyFilter(screen, activeState);
                        })
                .bounds(0, 0, SCOPE_BTN_WIDTH, BAR_HEIGHT)
                .tooltip(Tooltip.create(Component.translatable("gui.gtnhautocrafterjei.recipe_filter.scope_tooltip")))
                .build();

        Button clearBtn = Button.builder(
                        Component.literal("×"),
                        btn -> {
                            activeState.query = "";
                            activeState.searchBox.setValue("");
                            reapplyFilter(screen, activeState);
                        })
                .bounds(0, 0, CLEAR_BTN_WIDTH, BAR_HEIGHT)
                .tooltip(Tooltip.create(Component.translatable("gui.gtnhautocrafterjei.recipe_filter.clear_tooltip")))
                .build();

        activeState.searchBox = box;
        activeState.scopeButton = scopeBtn;
        activeState.clearButton = clearBtn;

        event.addListener(box);
        event.addListener(scopeBtn);
        event.addListener(clearBtn);

        if (!activeState.query.isEmpty() && activeState.captured != null) {
            reapplyFilter(screen, activeState);
        }
        syncWidgetPositions(screen, activeState);
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public void onMouseClicked(ScreenEvent.MouseButtonPressed.Pre event) {
        Screen screen = event.getScreen();
        if (!JeiRecipesGuiBridge.isRecipesGui(screen)) {
            return;
        }

        double mouseX = event.getMouseX();
        double mouseY = event.getMouseY();
        int button = event.getButton();

        // Check clickable ♥ heart badges on visible JEI recipe cards
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT && AutoCrafterConfig.SHOW_HEART_BUTTON_IN_JEI.get()) {
            if (tryClickHeartBadge(screen, mouseX, mouseY)) {
                event.setCanceled(true);
                return;
            }
        }

        FilterState state = STATES.get(screen);
        if (state == null || state.searchBox == null) {
            return;
        }

        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            if (state.scopeButton != null && state.scopeButton.visible && state.scopeButton.isMouseOver(mouseX, mouseY)) {
                state.scopeButton.onPress();
                event.setCanceled(true);
                return;
            }
            if (state.clearButton != null && state.clearButton.visible && state.clearButton.isMouseOver(mouseX, mouseY)) {
                state.clearButton.onPress();
                event.setCanceled(true);
                return;
            }
        }

        if (state.searchBox.visible && state.searchBox.isMouseOver(mouseX, mouseY)) {
            if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
                state.query = "";
                state.searchBox.setValue("");
                reapplyFilter(screen, state);
                state.searchBox.setFocused(true);
                screen.setFocused(state.searchBox);
                event.setCanceled(true);
                return;
            }
            if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
                state.searchBox.setFocused(true);
                screen.setFocused(state.searchBox);
                state.searchBox.mouseClicked(mouseX, mouseY, button);
                event.setCanceled(true);
                return;
            }
        } else if (state.searchBox.isFocused()) {
            state.searchBox.setFocused(false);
            if (screen.getFocused() == state.searchBox) {
                screen.setFocused(null);
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public void onKeyPressed(ScreenEvent.KeyPressed.Pre event) {
        Screen screen = event.getScreen();
        if (!JeiRecipesGuiBridge.isRecipesGui(screen)) {
            return;
        }
        FilterState state = STATES.get(screen);
        if (state == null || state.searchBox == null || !state.searchBox.visible) {
            return;
        }

        int keyCode = event.getKeyCode();
        int scanCode = event.getScanCode();
        int modifiers = event.getModifiers();

        if (!state.searchBox.isFocused()
                && KeyBindings.matchesKeyPress(KeyBindings.FOCUS_RECIPE_FILTER, keyCode, scanCode)) {
            state.searchBox.setFocused(true);
            screen.setFocused(state.searchBox);
            state.searchBox.moveCursorToEnd();
            state.searchBox.setHighlightPos(0);
            event.setCanceled(true);
            return;
        }

        if (!state.searchBox.isFocused()) {
            return;
        }

        if (keyCode == GLFW.GLFW_KEY_ESCAPE || keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
            state.searchBox.setFocused(false);
            if (screen.getFocused() == state.searchBox) {
                screen.setFocused(null);
            }
            event.setCanceled(true);
            return;
        }

        state.searchBox.keyPressed(keyCode, scanCode, modifiers);
        event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public void onCharTyped(ScreenEvent.CharacterTyped.Pre event) {
        Screen screen = event.getScreen();
        if (!JeiRecipesGuiBridge.isRecipesGui(screen)) {
            return;
        }
        FilterState state = STATES.get(screen);
        if (state == null || state.searchBox == null || !state.searchBox.visible || !state.searchBox.isFocused()) {
            return;
        }

        state.searchBox.charTyped(event.getCodePoint(), event.getModifiers());
        event.setCanceled(true);
    }

    @SubscribeEvent
    public void onScreenRender(ScreenEvent.Render.Post event) {
        Screen screen = event.getScreen();
        if (!JeiRecipesGuiBridge.isRecipesGui(screen)) {
            return;
        }

        GuiGraphics graphics = event.getGuiGraphics();
        Font font = Minecraft.getInstance().font;

        if (AutoCrafterConfig.SHOW_HEART_BUTTON_IN_JEI.get()) {
            renderHeartBadges(graphics, font, screen, event.getMouseX(), event.getMouseY());
        }

        FilterState state = STATES.get(screen);
        if (state == null || state.searchBox == null) {
            return;
        }

        // Detect when the user clicked an ingredient inside JEI to navigate to a new lookup!
        Object currentIdentity = JeiRecipesGuiBridge.getRawLookupStateIdentity(screen);
        if (currentIdentity != null
                && currentIdentity != state.lastObservedLookupIdentity
                && !currentIdentity.getClass().getName().contains("$Proxy")) {
            CapturedLookup refreshed = JeiRecipesGuiBridge.captureCurrentLookup(screen);
            if (refreshed != null) {
                state.captured = refreshed;
                state.lastObservedLookupIdentity = currentIdentity;
                state.query = "";
                state.searchBox.setValue("");
                int total = refreshed.totalRecipes();
                state.lastResult = new FilterResult(total, total, total == 0);
            }
        }

        syncWidgetPositions(screen, state);
        if (!state.searchBox.visible) {
            return;
        }

        PanelLayout layout = JeiRecipesGuiBridge.getLayout(screen);

        if (!state.query.isEmpty() && state.lastResult.emptyResult()) {
            int bx = state.searchBox.getX();
            int by = state.searchBox.getY();
            int bw = state.searchBox.getWidth();
            int bh = state.searchBox.getHeight();
            graphics.fill(bx - 1, by - 1, bx + bw + 1, by, 0xFFEF4444);
            graphics.fill(bx - 1, by + bh, bx + bw + 1, by + bh + 1, 0xFFEF4444);
            graphics.fill(bx - 1, by, bx, by + bh, 0xFFEF4444);
            graphics.fill(bx + bw, by, bx + bw + 1, by + bh, 0xFFEF4444);
        }

        if (!state.query.isEmpty()) {
            String countText = state.lastResult.matchedRecipes() + "/" + state.lastResult.totalRecipes();
            int countWidth = font.width(countText);
            int textX = state.searchBox.getX() + state.searchBox.getWidth() - countWidth - 4;
            int textY = state.searchBox.getY() + 4;
            int typedWidth = font.width(state.query) + 10;
            if (typedWidth + countWidth + 8 < state.searchBox.getWidth()) {
                int color = state.lastResult.emptyResult() ? 0xFFF87171 : 0xFF94A3B8;
                graphics.drawString(font, countText, textX, textY, color, false);
            }
        }

        if (state.lastResult.emptyResult() && !state.query.isEmpty() && layout != null) {
            Component msg = Component.translatable("gui.gtnhautocrafterjei.recipe_filter.no_matches");
            Component hint = Component.translatable("gui.gtnhautocrafterjei.recipe_filter.no_matches_hint");
            int centerX = layout.x() + layout.width() / 2;
            int centerY = layout.y() + Math.max(46, layout.height() / 2 - 8);
            graphics.drawCenteredString(font, msg, centerX, centerY, 0xFFFCA5A5);
            graphics.drawCenteredString(font, hint, centerX, centerY + 12, 0xFF94A3B8);
        }
    }

    private void renderHeartBadges(GuiGraphics graphics, Font font, Screen recipesGui, int mouseX, int mouseY) {
        List<IRecipeLayoutDrawable<?>> drawables = JeiRecipesGuiBridge.getVisibleDrawables(recipesGui);
        Component hoveredTooltip = null;

        for (IRecipeLayoutDrawable<?> drawable : drawables) {
            JeiRecipeNode<?> node = JeiTreeBuilder.wrapDrawable(drawable);
            if (node == null || node.getRegistryName() == null || node.getPrimaryOutput().isEmpty()) {
                continue;
            }

            Rect2i heartRect = computeHeartBounds(drawable);
            ResourceLocation catUid = node.getCategory().getRecipeType().getUid();
            boolean hearted = FavoriteRecipeStore.getInstance().isFavorite(
                    catUid,
                    node.getRegistryName(),
                    node.getPrimaryOutput()
            );
            boolean hovered = mouseX >= heartRect.getX() && mouseX < heartRect.getX() + heartRect.getWidth()
                    && mouseY >= heartRect.getY() && mouseY < heartRect.getY() + heartRect.getHeight();

            int bg = hearted ? 0xCC7F1D1D : (hovered ? 0xCC334155 : 0x881E293B);
            int border = hearted ? 0xFFEF4444 : (hovered ? 0xFF94A3B8 : 0xFF475569);
            int textColor = hearted ? 0xFFF87171 : (hovered ? 0xFFF8FAFC : 0xFF94A3B8);

            int hx = heartRect.getX();
            int hy = heartRect.getY();
            int hw = heartRect.getWidth();
            int hh = heartRect.getHeight();

            graphics.fill(hx, hy, hx + hw, hy + hh, bg);
            graphics.fill(hx, hy, hx + hw, hy + 1, border);
            graphics.fill(hx, hy + hh - 1, hx + hw, hy + hh, border);
            graphics.fill(hx, hy, hx + 1, hy + hh, border);
            graphics.fill(hx + hw - 1, hy, hx + hw, hy + hh, border);
            graphics.drawCenteredString(font, "♥", hx + hw / 2 + 1, hy + 2, textColor);

            if (hovered) {
                hoveredTooltip = hearted
                        ? Component.translatable("gui.gtnhautocrafterjei.hearted_badge")
                        : Component.translatable("gui.gtnhautocrafterjei.heart_tooltip");
            }
        }

        if (hoveredTooltip != null) {
            graphics.renderTooltip(font, List.of(hoveredTooltip), Optional.empty(), mouseX, mouseY);
        }
    }

    private boolean tryClickHeartBadge(Screen recipesGui, double mouseX, double mouseY) {
        for (IRecipeLayoutDrawable<?> drawable : JeiRecipesGuiBridge.getVisibleDrawables(recipesGui)) {
            Rect2i heartRect = computeHeartBounds(drawable);
            if (mouseX >= heartRect.getX() && mouseX < heartRect.getX() + heartRect.getWidth()
                    && mouseY >= heartRect.getY() && mouseY < heartRect.getY() + heartRect.getHeight()) {
                JeiRecipeNode<?> node = JeiTreeBuilder.wrapDrawable(drawable);
                if (node != null && node.getRegistryName() != null) {
                    toggleHeartWithFeedback(node);
                    return true;
                }
            }
        }
        return false;
    }

    public static void toggleHeartWithFeedback(JeiRecipeNode<?> node) {
        boolean hearted = FavoriteRecipeStore.getInstance().toggleFavorite(node);
        String outName = JeiTreeBuilder.formatStackName(node.getPrimaryOutput());
        AutoCraftManager.getInstance().showBanner(
                hearted ? AutoCraftManager.BannerKind.SUCCESS : AutoCraftManager.BannerKind.WARNING,
                Component.translatable(
                        hearted ? "status.gtnhautocrafterjei.hearted" : "status.gtnhautocrafterjei.unhearted",
                        outName
                ),
                List.of()
        );
        AutoCraftManager.playClickSound();
    }

    private static Rect2i computeHeartBounds(IRecipeLayoutDrawable<?> drawable) {
        Rect2i rect = drawable.getRect();
        // Place neatly in top-right corner of the recipe card above JEI's bottom-right [+] transfer button
        int x = rect.getX() + rect.getWidth() + 2;
        int y = rect.getY();
        return new Rect2i(x, y, HEART_SIZE, HEART_SIZE);
    }

    private void reapplyFilter(Screen screen, FilterState state) {
        if (state.captured == null) {
            state.captured = JeiRecipesGuiBridge.captureCurrentLookup(screen);
        }
        if (state.captured == null) {
            return;
        }
        IRecipeCategory<?> restrict = state.currentTabOnly ? state.lockedTabCategory : null;
        state.lastResult = JeiRecipesGuiBridge.applyFilter(screen, state.captured, state.query, restrict);
        state.lastObservedLookupIdentity = JeiRecipesGuiBridge.getRawLookupStateIdentity(screen);
        syncWidgetPositions(screen, state);
    }

    private void syncWidgetPositions(Screen screen, FilterState state) {
        PanelLayout layout = JeiRecipesGuiBridge.getLayout(screen);
        if (layout == null || state.searchBox == null) {
            return;
        }

        // Extra-large recipe check (Extended Crafting 9x9 Ultimate / 11x11 Epic / Avaritia Extreme tables):
        int belowY = layout.visualBottom() + 4;
        int aboveTabsY = layout.y() - 26 - BAR_HEIGHT - 4;
        int barY;
        boolean visible = true;

        if (belowY + BAR_HEIGHT <= screen.height - 2) {
            barY = belowY;
        } else if (aboveTabsY >= 2) {
            barY = aboveTabsY;
        } else if (!state.query.isEmpty()) {
            barY = 2;
        } else {
            visible = false;
            barY = -100;
        }

        state.searchBox.visible = visible;
        if (!visible && state.searchBox.isFocused()) {
            state.searchBox.setFocused(false);
            if (screen.getFocused() == state.searchBox) {
                screen.setFocused(null);
            }
        }

        boolean showClear = visible && !state.query.isEmpty();
        if (state.clearButton != null) {
            state.clearButton.visible = showClear;
        }
        if (state.scopeButton != null) {
            state.scopeButton.visible = visible;
        }
        if (!visible) {
            return;
        }

        int totalWidth = Math.max(152, Math.min(240, layout.width()));
        int startX = layout.x() + (layout.width() - totalWidth) / 2;

        int reservedRight = SCOPE_BTN_WIDTH + GAP + (showClear ? CLEAR_BTN_WIDTH + GAP : 0);
        int boxWidth = Math.max(80, totalWidth - reservedRight);

        state.searchBox.setX(startX);
        state.searchBox.setY(barY);
        state.searchBox.setWidth(boxWidth);

        int curX = startX + boxWidth + GAP;
        if (showClear && state.clearButton != null) {
            state.clearButton.setX(curX);
            state.clearButton.setY(barY);
            curX += CLEAR_BTN_WIDTH + GAP;
        }

        if (state.scopeButton != null) {
            state.scopeButton.setX(curX);
            state.scopeButton.setY(barY);
        }
    }

    private static Component scopeLabel(boolean currentTabOnly) {
        return Component.translatable(
                currentTabOnly
                        ? "gui.gtnhautocrafterjei.recipe_filter.scope_tab"
                        : "gui.gtnhautocrafterjei.recipe_filter.scope_all"
        );
    }
}

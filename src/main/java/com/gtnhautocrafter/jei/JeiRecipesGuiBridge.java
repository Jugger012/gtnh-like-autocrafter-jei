package com.gtnhautocrafter.jei;

import com.gtnhautocrafter.GtnhAutoCrafterMod;
import com.gtnhautocrafter.core.RecipeFilterMatcher;
import com.gtnhautocrafter.core.RecipeFilterMatcher.RecipeSearchEntry;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.gui.IRecipeLayoutDrawable;
import mezz.jei.api.gui.ingredient.IRecipeSlotView;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.ingredients.ITypedIngredient;
import mezz.jei.api.recipe.IFocus;
import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.IRecipeManager;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.category.IRecipeCategory;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Version-resilient reflection bridge for JEI's {@code RecipesGui} (works across JEI 15.20.x
 * through 15.75+ in Project Infinity 0.1 without Mixins).
 *
 * <p>Provides:
 * <ul>
 *   <li>Detection of {@code RecipesGui} and its {@code parentScreen}.</li>
 *   <li>Inspection of visible {@link IRecipeLayoutDrawable} instances (for hovering, ♥ heart badges,
 *       and extra-large recipe bounds like Extended Crafting 9×9 / 11×11 tables).</li>
 *   <li>Capturing the unfiltered category/recipe list and applying live GTNH-style name filtering.</li>
 * </ul>
 */
public final class JeiRecipesGuiBridge {

    public record PanelLayout(int x, int y, int width, int height, int visualBottom) {
    }

    public record FilterResult(int matchedRecipes, int totalRecipes, boolean emptyResult) {
    }

    public static final class CapturedLookup {
        private final IFocusGroup focusGroup;
        private final Map<IRecipeCategory<?>, List<Object>> recipesByCategory;

        public CapturedLookup(IFocusGroup focusGroup, Map<IRecipeCategory<?>, List<Object>> recipesByCategory) {
            this.focusGroup = focusGroup;
            this.recipesByCategory = recipesByCategory;
        }

        public IFocusGroup getFocusGroup() {
            return focusGroup;
        }

        public Map<IRecipeCategory<?>, List<Object>> getRecipesByCategory() {
            return recipesByCategory;
        }

        public int totalRecipes() {
            return recipesByCategory.values().stream().mapToInt(List::size).sum();
        }
    }

    private static final String RECIPES_GUI_CLASS_NAME = "mezz.jei.gui.recipes.RecipesGui";

    private static volatile boolean initialized = false;
    private static Class<?> clsRecipesGui;
    private static Field fParentScreen;
    private static Field fArea;
    private static Field fLogic;
    private static Field fLayouts;
    private static Field fLayoutsList;

    private static Field fLogicState;
    private static Field fCachedCategory;
    private static Field fCachedLayouts;
    private static Method mUpdateLayout;

    private static Method mStateGetCategories;
    private static Method mStateGetFocuses;
    private static Method mStateMoveToCategory;

    private static Class<?> clsStaticFocusedRecipes;
    private static Constructor<?> ctorStaticFocusedRecipes;

    private static final Map<Object, RecipeSearchEntry> SEARCH_CACHE = new WeakHashMap<>();

    private JeiRecipesGuiBridge() {
    }

    private static synchronized void initIfNeeded() {
        if (initialized) {
            return;
        }
        initialized = true;
        try {
            clsRecipesGui = Class.forName(RECIPES_GUI_CLASS_NAME);
            fParentScreen = findField(clsRecipesGui, "parentScreen");
            fArea = findField(clsRecipesGui, "area");
            fLogic = findField(clsRecipesGui, "logic");
            fLayouts = findField(clsRecipesGui, "layouts");
            mUpdateLayout = findMethod(clsRecipesGui, "updateLayout");

            Class<?> clsLayouts = Class.forName("mezz.jei.gui.recipes.RecipeGuiLayouts");
            fLayoutsList = findField(clsLayouts, "recipeLayoutsWithButtons");

            Class<?> clsRecipeGuiLogic = Class.forName("mezz.jei.gui.recipes.RecipeGuiLogic");
            fLogicState = findField(clsRecipeGuiLogic, "state");
            fCachedCategory = findField(clsRecipeGuiLogic, "cachedRecipeCategory");
            fCachedLayouts = findField(clsRecipeGuiLogic, "cachedRecipeLayoutsWithButtons");

            Class<?> clsLookupState = Class.forName("mezz.jei.gui.recipes.lookups.ILookupState");
            mStateGetCategories = clsLookupState.getMethod("getRecipeCategories");
            mStateGetFocuses = clsLookupState.getMethod("getFocuses");
            mStateMoveToCategory = clsLookupState.getMethod("moveToRecipeCategory", IRecipeCategory.class);

            clsStaticFocusedRecipes = Class.forName("mezz.jei.gui.recipes.lookups.StaticFocusedRecipes");
            ctorStaticFocusedRecipes = clsStaticFocusedRecipes.getConstructor(IRecipeCategory.class, List.class);
        } catch (Exception e) {
            GtnhAutoCrafterMod.LOGGER.warn("Failed to initialize JeiRecipesGuiBridge reflection", e);
        }
    }

    public static boolean isRecipesGui(@Nullable Screen screen) {
        if (screen == null) {
            return false;
        }
        initIfNeeded();
        return clsRecipesGui != null && clsRecipesGui.isInstance(screen);
    }

    @Nullable
    public static Screen getParentScreen(Screen recipesGui) {
        if (!isRecipesGui(recipesGui) || fParentScreen == null) {
            return null;
        }
        try {
            return (Screen) fParentScreen.get(recipesGui);
        } catch (Exception e) {
            return null;
        }
    }

    @Nullable
    public static PanelLayout getLayout(Screen recipesGui) {
        if (!isRecipesGui(recipesGui) || fArea == null) {
            return null;
        }
        try {
            Object rectObj = fArea.get(recipesGui);
            if (rectObj == null) {
                return null;
            }
            Class<?> rectCls = rectObj.getClass();
            int x = (int) rectCls.getMethod("getX").invoke(rectObj);
            int y = (int) rectCls.getMethod("getY").invoke(rectObj);
            int w = (int) rectCls.getMethod("getWidth").invoke(rectObj);
            int h = (int) rectCls.getMethod("getHeight").invoke(rectObj);
            int visualBottom = y + h;

            // Extra-large recipe check (Extended Crafting 9x9 Ultimate / 11x11 Epic / Avaritia Extreme tables)
            for (IRecipeLayoutDrawable<?> drawable : getVisibleDrawables(recipesGui)) {
                Rect2i border = drawable.getRectWithBorder();
                visualBottom = Math.max(visualBottom, border.getY() + border.getHeight());
                Rect2i transfer = drawable.getRecipeTransferButtonArea();
                if (transfer.getHeight() > 0) {
                    visualBottom = Math.max(visualBottom, border.getY() + transfer.getY() + transfer.getHeight());
                }
            }

            return new PanelLayout(x, y, w, h, visualBottom);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Returns all currently visible {@link IRecipeLayoutDrawable} cards on the current JEI page.
     */
    public static List<IRecipeLayoutDrawable<?>> getVisibleDrawables(Screen recipesGui) {
        if (!isRecipesGui(recipesGui) || fLayouts == null || fLayoutsList == null) {
            return List.of();
        }
        List<IRecipeLayoutDrawable<?>> out = new ArrayList<>();
        try {
            Object layoutsObj = fLayouts.get(recipesGui);
            if (layoutsObj == null) {
                return List.of();
            }
            List<?> rawList = (List<?>) fLayoutsList.get(layoutsObj);
            if (rawList == null) {
                return List.of();
            }
            for (Object entry : rawList) {
                if (entry == null) {
                    continue;
                }
                IRecipeLayoutDrawable<?> drawable = extractDrawable(entry);
                if (drawable != null) {
                    out.add(drawable);
                }
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    /**
     * Finds the {@link IRecipeLayoutDrawable} under the mouse cursor inside {@code RecipesGui}.
     */
    @Nullable
    public static IRecipeLayoutDrawable<?> getHoveredRecipeDrawable(Screen recipesGui, double mouseX, double mouseY) {
        for (IRecipeLayoutDrawable<?> drawable : getVisibleDrawables(recipesGui)) {
            Rect2i rect = drawable.getRectWithBorder();
            if (mouseX >= rect.getX() && mouseX < rect.getX() + rect.getWidth()
                    && mouseY >= rect.getY() && mouseY < rect.getY() + rect.getHeight()) {
                return drawable;
            }
            if (drawable.isMouseOver(mouseX, mouseY)) {
                return drawable;
            }
        }
        return null;
    }

    @Nullable
    public static IRecipeCategory<?> getSelectedCategory(Screen recipesGui) {
        if (!isRecipesGui(recipesGui) || fLogic == null) {
            return null;
        }
        try {
            Object logic = fLogic.get(recipesGui);
            if (logic == null) {
                return null;
            }
            Method m = logic.getClass().getMethod("getSelectedRecipeCategory");
            return (IRecipeCategory<?>) m.invoke(logic);
        } catch (Exception e) {
            return null;
        }
    }

    @Nullable
    public static Object getRawLookupStateIdentity(Screen recipesGui) {
        if (!isRecipesGui(recipesGui) || fLogic == null || fLogicState == null) {
            return null;
        }
        try {
            Object logic = fLogic.get(recipesGui);
            return logic == null ? null : fLogicState.get(logic);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Captures the current unfiltered categories and recipes from JEI's {@code RecipeGuiLogic}.
     */
    @Nullable
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static CapturedLookup captureCurrentLookup(Screen recipesGui) {
        IJeiRuntime runtime = AutoCrafterJeiPlugin.getRuntime();
        if (runtime == null || !isRecipesGui(recipesGui) || fLogic == null || fLogicState == null) {
            return null;
        }
        try {
            Object logic = fLogic.get(recipesGui);
            Object state = fLogicState.get(logic);
            if (state == null || state instanceof FilteredJeiLookupState) {
                return null;
            }

            IFocusGroup focuses = (IFocusGroup) mStateGetFocuses.invoke(state);
            List<IRecipeCategory<?>> categories = (List<IRecipeCategory<?>>) mStateGetCategories.invoke(state);
            if (categories == null || categories.isEmpty()) {
                return null;
            }

            IRecipeManager recipeManager = runtime.getRecipeManager();
            List<IFocus<?>> focusList = focuses.getAllFocuses();
            Map<IRecipeCategory<?>, List<Object>> map = new LinkedHashMap<>();

            // Check if state is SingleCategoryLookupState (already holds an explicit list)
            Method getFocused = state.getClass().getMethod("getFocusedRecipes");
            if (categories.size() == 1 && state.getClass().getSimpleName().contains("SingleCategory")) {
                Object focused = getFocused.invoke(state);
                List<Object> list = (List<Object>) focused.getClass().getMethod("getRecipes").invoke(focused);
                map.put(categories.get(0), List.copyOf(list));
            } else {
                for (IRecipeCategory category : categories) {
                    List<Object> recipes = recipeManager.createRecipeLookup(category.getRecipeType())
                            .limitFocus(focusList)
                            .get()
                            .toList();
                    if (!recipes.isEmpty()) {
                        map.put(category, recipes);
                    }
                }
            }

            return new CapturedLookup(focuses, map);
        } catch (Exception e) {
            GtnhAutoCrafterMod.LOGGER.warn("Failed capturing JEI lookup state for filtering", e);
            return null;
        }
    }

    /**
     * Applies {@code rawQuery} to {@code captured} and updates {@code recipesGui} live.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static FilterResult applyFilter(
            Screen recipesGui,
            CapturedLookup captured,
            String rawQuery,
            @Nullable IRecipeCategory<?> restrictToCategory) {

        IJeiRuntime runtime = AutoCrafterJeiPlugin.getRuntime();
        if (runtime == null || captured == null || !isRecipesGui(recipesGui)) {
            return new FilterResult(0, 0, true);
        }

        RecipeFilterMatcher matcher = RecipeFilterMatcher.compile(rawQuery);
        IRecipeCategory<?> previouslySelected = getSelectedCategory(recipesGui);

        int totalCount = 0;
        int matchedCount = 0;
        Map<IRecipeCategory<?>, List<Object>> filteredMap = new LinkedHashMap<>();

        for (Map.Entry<IRecipeCategory<?>, List<Object>> entry : captured.getRecipesByCategory().entrySet()) {
            IRecipeCategory category = entry.getKey();
            List<Object> recipes = entry.getValue();
            if (restrictToCategory != null && category != restrictToCategory) {
                continue;
            }
            totalCount += recipes.size();

            if (matcher.isEmpty()) {
                filteredMap.put(category, recipes);
                matchedCount += recipes.size();
            } else {
                List<Object> matches = new ArrayList<>();
                for (Object recipe : recipes) {
                    RecipeSearchEntry searchEntry = getOrBuildSearchEntry(runtime, category, recipe, captured.getFocusGroup());
                    if (matcher.matches(searchEntry)) {
                        matches.add(recipe);
                    }
                }
                if (!matches.isEmpty()) {
                    filteredMap.put(category, matches);
                    matchedCount += matches.size();
                }
            }
        }

        boolean empty = filteredMap.isEmpty();
        if (empty) {
            IRecipeCategory fallback = previouslySelected != null
                    ? previouslySelected
                    : captured.getRecipesByCategory().keySet().iterator().next();
            filteredMap.put(fallback, List.of());
        }

        try {
            Object proxyState = FilteredJeiLookupState.createProxy(
                    fLogicState.getType(),
                    ctorStaticFocusedRecipes,
                    captured.getFocusGroup(),
                    filteredMap,
                    previouslySelected
            );
            Object logic = fLogic.get(recipesGui);
            fLogicState.set(logic, proxyState);
            if (fCachedCategory != null) {
                fCachedCategory.set(logic, null);
            }
            if (fCachedLayouts != null) {
                fCachedLayouts.set(logic, null);
            }
            if (mUpdateLayout != null) {
                mUpdateLayout.invoke(recipesGui);
            }
        } catch (Exception e) {
            GtnhAutoCrafterMod.LOGGER.error("Failed applying JEI recipe filter", e);
        }

        return new FilterResult(matchedCount, totalCount, empty);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static RecipeSearchEntry getOrBuildSearchEntry(
            IJeiRuntime runtime,
            IRecipeCategory category,
            Object recipe,
            IFocusGroup focusGroup) {

        RecipeSearchEntry cached = SEARCH_CACHE.get(recipe);
        if (cached != null) {
            return cached;
        }

        List<String> inputNames = new ArrayList<>();
        List<String> outputNames = new ArrayList<>();
        Set<String> modIds = new LinkedHashSet<>();
        String recipeIdStr = "";

        try {
            ResourceLocation regId = category.getRegistryName(recipe);
            if (regId != null) {
                recipeIdStr = regId.toString();
                modIds.add(regId.getNamespace());
            }
        } catch (Exception ignored) {
        }
        modIds.add(category.getRecipeType().getUid().getNamespace());

        try {
            Optional<IRecipeLayoutDrawable<?>> opt =
                    runtime.getRecipeManager().createRecipeLayoutDrawable(category, recipe, focusGroup);
            if (opt.isPresent()) {
                IRecipeSlotsView slotsView = opt.get().getRecipeSlotsView();
                collectSlotTexts(slotsView.getSlotViews(RecipeIngredientRole.INPUT), inputNames, modIds);
                collectSlotTexts(slotsView.getSlotViews(RecipeIngredientRole.CATALYST), inputNames, modIds);
                collectSlotTexts(slotsView.getSlotViews(RecipeIngredientRole.OUTPUT), outputNames, modIds);
            }
        } catch (Exception ignored) {
        }

        String categoryTitle = category.getTitle() != null ? category.getTitle().getString() : "";
        RecipeSearchEntry built = RecipeSearchEntry.of(
                inputNames,
                outputNames,
                new ArrayList<>(modIds),
                categoryTitle,
                recipeIdStr
        );
        SEARCH_CACHE.put(recipe, built);
        return built;
    }

    private static void collectSlotTexts(
            List<IRecipeSlotView> slots,
            List<String> namesOut,
            Set<String> modIdsOut) {
        for (IRecipeSlotView slot : slots) {
            List<ITypedIngredient<?>> ingredients = slot.getAllIngredients().limit(16).toList();
            for (ITypedIngredient<?> typed : ingredients) {
                Optional<ItemStack> optStack = typed.getIngredient(VanillaTypes.ITEM_STACK);
                if (optStack.isPresent() && !optStack.get().isEmpty()) {
                    ItemStack st = optStack.get();
                    namesOut.add(st.getHoverName().getString());
                    ResourceLocation itemKey = BuiltInRegistries.ITEM.getKey(st.getItem());
                    modIdsOut.add(itemKey.getNamespace());
                    namesOut.add(itemKey.getPath().replace('_', ' '));
                } else {
                    namesOut.add(typed.getIngredient().toString());
                }
            }
        }
    }

    @Nullable
    private static IRecipeLayoutDrawable<?> extractDrawable(Object layoutWithButtons) {
        try {
            // JEI 15.20 record: recipeLayout(), JEI 15.75 interface: getRecipeLayout()
            for (String methodName : List.of("getRecipeLayout", "recipeLayout")) {
                try {
                    Method m = layoutWithButtons.getClass().getMethod(methodName);
                    m.setAccessible(true);
                    Object res = m.invoke(layoutWithButtons);
                    if (res instanceof IRecipeLayoutDrawable<?> d) {
                        return d;
                    }
                } catch (NoSuchMethodException ignored) {
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    @Nullable
    private static Field findField(Class<?> cls, String name) {
        try {
            Field f = cls.getDeclaredField(name);
            f.setAccessible(true);
            return f;
        } catch (NoSuchFieldException e) {
            return null;
        }
    }

    @Nullable
    private static Method findMethod(Class<?> cls, String name, Class<?>... params) {
        try {
            Method m = cls.getDeclaredMethod(name, params);
            m.setAccessible(true);
            return m;
        } catch (NoSuchMethodException e) {
            return null;
        }
    }
}

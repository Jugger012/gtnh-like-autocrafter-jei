package com.gtnhautocrafter.jei;

import com.gtnhautocrafter.GtnhAutoCrafterMod;
import com.gtnhautocrafter.config.AutoCrafterConfig;
import com.gtnhautocrafter.core.CraftingNode;
import com.gtnhautocrafter.core.CraftingPlan;
import com.gtnhautocrafter.core.DependencyPlanner;
import com.gtnhautocrafter.jei.FavoriteRecipeStore.SavedRecipeRef;
import com.gtnhautocrafter.jei.JeiRecipeNode.IngredientSlot;
import mezz.jei.api.constants.RecipeTypes;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.gui.IRecipeLayoutDrawable;
import mezz.jei.api.gui.ingredient.IRecipeSlotView;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.recipe.IFocusFactory;
import mezz.jei.api.recipe.IFocus;
import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.IRecipeManager;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.recipe.category.IRecipeCategory;
import mezz.jei.api.recipe.transfer.IRecipeTransferError;
import mezz.jei.api.recipe.transfer.IRecipeTransferHandler;
import mezz.jei.api.recipe.transfer.IRecipeTransferManager;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Builds recursive crafting trees directly from JEI's {@link IRecipeManager} and
 * {@link IRecipeTransferManager}, evaluating live inventory availability and bridging
 * into {@link DependencyPlanner}.
 */
public final class JeiTreeBuilder {

    private JeiTreeBuilder() {
    }

    /**
     * Resolves the best root {@link JeiRecipeNode} for a hovered {@link ItemStack}.
     */
    @Nullable
    public static JeiRecipeNode<?> resolveRootRecipeForStack(
            ItemStack targetStack,
            AbstractContainerScreen<?> screen,
            InventoryPool livePool) {

        IJeiRuntime runtime = AutoCrafterJeiPlugin.getRuntime();
        if (runtime == null || targetStack == null || targetStack.isEmpty()) {
            return null;
        }

        List<ItemStack> lookupVariants = expandUndamagedVariants(targetStack);

        // 1. Check user's hearted default recipe first
        for (ItemStack variant : lookupVariants) {
            SavedRecipeRef fav = FavoriteRecipeStore.getInstance().getFavorite(variant);
            if (fav != null) {
                JeiRecipeNode<?> hearted = findSpecificRecipe(runtime, fav.categoryUid(), fav.recipeId(), variant);
                if (hearted != null) {
                    return hearted;
                }
            }
        }

        // 2. Search recipes producing this output, prioritizing recipes supported by the currently open GUI
        List<JeiRecipeNode<?>> supportedInScreen = new ArrayList<>();
        List<JeiRecipeNode<?>> unsupportedFallback = new ArrayList<>();

        IRecipeManager recipeManager = runtime.getRecipeManager();
        IFocusFactory focusFactory = runtime.getJeiHelpers().getFocusFactory();

        for (ItemStack variant : lookupVariants) {
            IFocus<ItemStack> focus = focusFactory.createFocus(RecipeIngredientRole.OUTPUT, VanillaTypes.ITEM_STACK, variant);
            List<IFocus<?>> focuses = List.of(focus);

            List<IRecipeCategory<?>> categories = recipeManager.createRecipeCategoryLookup()
                    .limitFocus(focuses)
                    .get()
                    .toList();

            for (IRecipeCategory<?> category : categories) {
                collectMatchingNodesForCategory(
                        runtime,
                        category,
                        focuses,
                        variant,
                        screen,
                        supportedInScreen,
                        unsupportedFallback
                );
            }
            if (!supportedInScreen.isEmpty()) {
                break;
            }
        }

        if (!supportedInScreen.isEmpty()) {
            // Prefer a recipe immediately craftable right now
            for (JeiRecipeNode<?> candidate : supportedInScreen) {
                if (canTransferNow(candidate, screen)) {
                    return candidate;
                }
            }
            // Prefer standard 3x3 crafting when multiple supported categories exist
            for (JeiRecipeNode<?> candidate : supportedInScreen) {
                if (candidate.getRecipeType().equals(RecipeTypes.CRAFTING)) {
                    return candidate;
                }
            }
            return supportedInScreen.get(0);
        }

        return null;
    }

    /**
     * Wraps an explicit JEI {@link IRecipeLayoutDrawable} (e.g. hovered directly inside JEI's RecipesGui)
     * into a {@link JeiRecipeNode}.
     */
    @Nullable
    public static <R> JeiRecipeNode<R> wrapDrawable(IRecipeLayoutDrawable<R> drawable) {
        if (drawable == null) {
            return null;
        }
        return buildNodeFromSlots(drawable.getRecipeCategory(), drawable.getRecipe(), drawable.getRecipeSlotsView(), null);
    }

    /**
     * Evaluates a recursive crafting plan rooted at {@code rootRecipe} for {@code targetBatches}
     * against {@code livePool} (adjusted by {@code initialGoalOffset} for ad-hoc "+N" crafts).
     */
    public static CraftingPlan<JeiRecipeNode<?>, ItemStack> evaluatePlan(
            JeiRecipeNode<?> rootRecipe,
            long targetBatches,
            AbstractContainerScreen<?> screen,
            InventoryPool livePool,
            long initialGoalOffset) {

        if (rootRecipe == null || targetBatches <= 0L) {
            return new CraftingPlan<>(List.of(), List.of(), true);
        }

        InventoryPool workingPool = livePool.copy();
        if (initialGoalOffset > 0L && !rootRecipe.getPrimaryOutput().isEmpty()) {
            workingPool.consumeMatching(rootRecipe.getPrimaryOutput(), initialGoalOffset, false);
        }

        long totalGoalItems = Math.max(1L, targetBatches) * rootRecipe.getOutputCount();
        int maxDepth = AutoCrafterConfig.MAX_TREE_DEPTH.get();
        Set<String> activePath = new HashSet<>();

        CraftingNode<JeiRecipeNode<?>, ItemStack> rootNode = evaluateRecursive(
                rootRecipe.getPrimaryOutput(),
                List.of(rootRecipe.getPrimaryOutput()),
                totalGoalItems,
                false,
                rootRecipe,
                screen,
                workingPool,
                0,
                maxDepth,
                activePath
        );

        return DependencyPlanner.plan(rootNode, AutoCrafterConfig.CRAFT_UNDER_MACHINE_NODES.get());
    }

    private static CraftingNode<JeiRecipeNode<?>, ItemStack> evaluateRecursive(
            ItemStack displayStack,
            List<ItemStack> alternatives,
            long amountNeeded,
            boolean catalyst,
            @Nullable JeiRecipeNode<?> explicitRecipe,
            AbstractContainerScreen<?> screen,
            InventoryPool workingPool,
            int depth,
            int maxDepth,
            Set<String> activePath) {

        String itemName = formatStackName(displayStack);
        if (amountNeeded <= 0L || displayStack.isEmpty()) {
            return new CraftingNode<>(displayStack, itemName, explicitRecipe, null, 0L, 0L, catalyst, false, false, List.of());
        }

        // First satisfy whatever we already have in inventory/chests
        long satisfied = workingPool.consumeMatchingAny(alternatives, amountNeeded, catalyst);
        long remaining = amountNeeded - satisfied;
        if (remaining <= 0L) {
            return new CraftingNode<>(displayStack, itemName, explicitRecipe, null, 0L, 0L, catalyst, false, false, List.of());
        }

        // Never auto-craft catalysts/tools unless explicitly requested as the root recipe (depth == 0)
        if ((catalyst && depth > 0) || depth >= maxDepth) {
            return new CraftingNode<>(displayStack, itemName, null, null, remaining, 0L, catalyst, false, false, List.of());
        }

        JeiRecipeNode<?> chosenRecipe = explicitRecipe != null
                ? explicitRecipe
                : resolveSubRecipe(alternatives, screen, workingPool);

        if (chosenRecipe == null) {
            return new CraftingNode<>(displayStack, itemName, null, null, remaining, 0L, catalyst, false, false, List.of());
        }

        String cycleKey = chosenRecipe.getUniqueKey();
        if (!activePath.add(cycleKey)) {
            return new CraftingNode<>(displayStack, itemName, null, null, remaining, 0L, catalyst, false, false, List.of());
        }

        try {
            long perBatch = chosenRecipe.getOutputCount();
            long batches = (remaining + perBatch - 1L) / perBatch;
            long totalProduced = batches * perBatch;

            boolean supported = hasTransferHandler(chosenRecipe, screen);
            boolean craftableNow = supported && canTransferNow(chosenRecipe, screen);

            List<CraftingNode<JeiRecipeNode<?>, ItemStack>> children = new ArrayList<>();
            if (supported || AutoCrafterConfig.CRAFT_UNDER_MACHINE_NODES.get()) {
                for (IngredientSlot input : chosenRecipe.getInputs()) {
                    long childDemand = input.catalyst() ? input.count() : batches * input.count();
                    children.add(evaluateRecursive(
                            input.primaryStack(),
                            input.alternatives(),
                            childDemand,
                            input.catalyst(),
                            null,
                            screen,
                            workingPool,
                            depth + 1,
                            maxDepth,
                            activePath
                    ));
                }
            }

            // Add surplus primary output and secondary outputs back into the virtual pool (matching GTNH/EMI behavior)
            long surplus = totalProduced - remaining;
            if (surplus > 0L) {
                workingPool.add(chosenRecipe.getPrimaryOutput(), surplus);
            }
            for (ItemStack sec : chosenRecipe.getSecondaryOutputs()) {
                workingPool.add(sec, batches * sec.getCount());
            }

            return new CraftingNode<>(
                    displayStack,
                    itemName,
                    chosenRecipe,
                    chosenRecipe.getCategoryTitle(),
                    remaining,
                    batches,
                    catalyst,
                    supported,
                    craftableNow,
                    children
            );
        } finally {
            activePath.remove(cycleKey);
        }
    }

    @Nullable
    private static JeiRecipeNode<?> resolveSubRecipe(
            List<ItemStack> alternatives,
            AbstractContainerScreen<?> screen,
            InventoryPool workingPool) {

        IJeiRuntime runtime = AutoCrafterJeiPlugin.getRuntime();
        if (runtime == null || alternatives == null || alternatives.isEmpty()) {
            return null;
        }

        // 1. Check hearted default recipes first (works for both crafting AND machine recipes so machine blockers report category!)
        for (ItemStack alt : alternatives) {
            SavedRecipeRef fav = FavoriteRecipeStore.getInstance().getFavorite(alt);
            if (fav != null) {
                JeiRecipeNode<?> hearted = findSpecificRecipe(runtime, fav.categoryUid(), fav.recipeId(), alt);
                if (hearted != null) {
                    return hearted;
                }
            }
        }

        if (!AutoCrafterConfig.AUTO_EXPAND_CRAFTING_RECIPES.get()) {
            return null;
        }

        // 2. Auto-expand supported recipes in the current crafting container (avoiding 9-ingot <-> 1-block compression loops)
        IRecipeManager recipeManager = runtime.getRecipeManager();
        IFocusFactory focusFactory = runtime.getJeiHelpers().getFocusFactory();

        List<JeiRecipeNode<?>> supported = new ArrayList<>();
        List<JeiRecipeNode<?>> machineCandidates = new ArrayList<>();

        for (ItemStack alt : alternatives) {
            if (alt == null || alt.isEmpty()) {
                continue;
            }
            IFocus<ItemStack> focus = focusFactory.createFocus(RecipeIngredientRole.OUTPUT, VanillaTypes.ITEM_STACK, alt);
            List<IFocus<?>> focuses = List.of(focus);
            List<IRecipeCategory<?>> categories = recipeManager.createRecipeCategoryLookup()
                    .limitFocus(focuses)
                    .get()
                    .toList();

            for (IRecipeCategory<?> category : categories) {
                collectMatchingNodesForCategory(runtime, category, focuses, alt, screen, supported, machineCandidates);
            }
            if (!supported.isEmpty()) {
                break;
            }
        }

        // Filter out reversible storage-block uncrafting (e.g. 1 Iron Block -> 9 Iron Ingots) unless the player actually has the block!
        List<JeiRecipeNode<?>> nonUncrafting = new ArrayList<>();
        for (JeiRecipeNode<?> node : supported) {
            if (isStorageBlockUncraft(node)) {
                IngredientSlot singleInput = node.getInputs().get(0);
                if (workingPool.countMatchingAny(singleInput.alternatives()) >= singleInput.count()) {
                    return node;
                }
                continue;
            }
            nonUncrafting.add(node);
        }

        if (nonUncrafting.size() == 1) {
            return nonUncrafting.get(0);
        }
        if (nonUncrafting.size() > 1) {
            // Prefer immediately craftable recipe, else standard 3x3 crafting
            for (JeiRecipeNode<?> node : nonUncrafting) {
                if (canTransferNow(node, screen)) {
                    return node;
                }
            }
            for (JeiRecipeNode<?> node : nonUncrafting) {
                if (node.getRecipeType().equals(RecipeTypes.CRAFTING)) {
                    return node;
                }
            }
            return nonUncrafting.get(0);
        }

        // If there are zero crafting-table recipes and exactly 1 machine recipe, return it so the user sees "[Metallurgic Infuser]" etc.
        if (supported.isEmpty() && machineCandidates.size() == 1) {
            return machineCandidates.get(0);
        }

        return null;
    }

    private static boolean isStorageBlockUncraft(JeiRecipeNode<?> node) {
        if (node.getOutputCount() == 9L && node.getInputs().size() == 1) {
            IngredientSlot slot = node.getInputs().get(0);
            return slot.count() == 1L && !slot.catalyst();
        }
        return false;
    }

    private static <R> void collectMatchingNodesForCategory(
            IJeiRuntime runtime,
            IRecipeCategory<R> category,
            List<IFocus<?>> focuses,
            ItemStack targetOutput,
            AbstractContainerScreen<?> screen,
            List<JeiRecipeNode<?>> supportedOut,
            List<JeiRecipeNode<?>> unsupportedOut) {

        IRecipeManager recipeManager = runtime.getRecipeManager();
        IFocusGroup focusGroup = runtime.getJeiHelpers().getFocusFactory().createFocusGroup(focuses);
        boolean categorySupported = screen != null
                && runtime.getRecipeTransferManager().getRecipeTransferHandler(screen.getMenu(), category).isPresent();

        List<R> recipes = recipeManager.createRecipeLookup(category.getRecipeType())
                .limitFocus(focuses)
                .get()
                .limit(12)
                .toList();

        for (R recipe : recipes) {
            try {
                Optional<IRecipeLayoutDrawable<R>> optDrawable =
                        recipeManager.createRecipeLayoutDrawable(category, recipe, focusGroup);
                if (optDrawable.isEmpty()) {
                    continue;
                }
                JeiRecipeNode<R> node = buildNodeFromSlots(category, recipe, optDrawable.get().getRecipeSlotsView(), targetOutput);
                if (node == null) {
                    continue;
                }
                if (categorySupported) {
                    supportedOut.add(node);
                } else {
                    unsupportedOut.add(node);
                }
            } catch (Exception e) {
                GtnhAutoCrafterMod.LOGGER.debug("Skipping JEI recipe layout error in {}", category.getRecipeType().getUid(), e);
            }
        }
    }

    @Nullable
    private static JeiRecipeNode<?> findSpecificRecipe(
            IJeiRuntime runtime,
            ResourceLocation categoryUid,
            ResourceLocation recipeId,
            ItemStack targetOutput) {

        IRecipeManager recipeManager = runtime.getRecipeManager();
        Optional<RecipeType<?>> optType = recipeManager.getRecipeType(categoryUid);
        if (optType.isEmpty()) {
            return null;
        }
        return findInTypedCategory(runtime, optType.get(), recipeId, targetOutput);
    }

    @Nullable
    private static <R> JeiRecipeNode<R> findInTypedCategory(
            IJeiRuntime runtime,
            RecipeType<R> recipeType,
            ResourceLocation recipeId,
            ItemStack targetOutput) {

        IRecipeManager recipeManager = runtime.getRecipeManager();
        IRecipeCategory<R> category = recipeManager.getRecipeCategory(recipeType);
        IFocus<ItemStack> focus = runtime.getJeiHelpers().getFocusFactory()
                .createFocus(RecipeIngredientRole.OUTPUT, VanillaTypes.ITEM_STACK, targetOutput);
        IFocusGroup focusGroup = runtime.getJeiHelpers().getFocusFactory().createFocusGroup(List.of(focus));

        List<R> recipes = recipeManager.createRecipeLookup(recipeType)
                .limitFocus(List.of(focus))
                .get()
                .toList();

        for (R recipe : recipes) {
            ResourceLocation id = category.getRegistryName(recipe);
            if (recipeId.equals(id)) {
                Optional<IRecipeLayoutDrawable<R>> optDrawable =
                        recipeManager.createRecipeLayoutDrawable(category, recipe, focusGroup);
                if (optDrawable.isPresent()) {
                    return buildNodeFromSlots(category, recipe, optDrawable.get().getRecipeSlotsView(), targetOutput);
                }
            }
        }
        return null;
    }

    @Nullable
    public static <R> JeiRecipeNode<R> buildNodeFromSlots(
            IRecipeCategory<R> category,
            R recipe,
            IRecipeSlotsView slotsView,
            @Nullable ItemStack preferredOutput) {

        List<IRecipeSlotView> outputSlots = slotsView.getSlotViews(RecipeIngredientRole.OUTPUT);
        ItemStack primaryOutput = ItemStack.EMPTY;
        long primaryCount = 0L;
        List<ItemStack> secondaryOutputs = new ArrayList<>();

        for (IRecipeSlotView slot : outputSlots) {
            List<ItemStack> stacks = JeiRecipeNode.extractStacks(slot);
            if (stacks.isEmpty()) {
                continue;
            }
            ItemStack chosen = stacks.get(0);
            if (preferredOutput != null && !preferredOutput.isEmpty()) {
                for (ItemStack s : stacks) {
                    if (InventoryPool.matchesForCrafting(s, preferredOutput)) {
                        chosen = s;
                        break;
                    }
                }
            }
            if (primaryOutput.isEmpty()) {
                if (preferredOutput == null || preferredOutput.isEmpty() || InventoryPool.matchesForCrafting(chosen, preferredOutput)) {
                    primaryOutput = chosen.copyWithCount(1);
                    primaryCount = chosen.getCount();
                } else {
                    secondaryOutputs.add(chosen.copy());
                }
            } else if (InventoryPool.matchesForCrafting(chosen, primaryOutput)) {
                primaryCount += chosen.getCount();
            } else {
                secondaryOutputs.add(chosen.copy());
            }
        }

        if (primaryOutput.isEmpty()) {
            return null;
        }

        // Aggregate identical input slots and mark reusable tools/crystals/catalysts
        List<IngredientSlot> aggregatedInputs = new ArrayList<>();
        for (IRecipeSlotView slot : slotsView.getSlotViews(RecipeIngredientRole.INPUT)) {
            List<ItemStack> alts = JeiRecipeNode.extractStacks(slot);
            if (alts.isEmpty()) {
                continue;
            }
            boolean reusable = InventoryPool.isReusableCraftingItem(alts.get(0));
            long slotCount = Math.max(1L, alts.get(0).getCount());
            mergeIngredientSlot(aggregatedInputs, alts, slotCount, reusable);
        }

        for (IRecipeSlotView slot : slotsView.getSlotViews(RecipeIngredientRole.CATALYST)) {
            List<ItemStack> alts = JeiRecipeNode.extractStacks(slot);
            if (alts.isEmpty()) {
                continue;
            }
            mergeIngredientSlot(aggregatedInputs, alts, 1L, true);
        }

        ResourceLocation regName = null;
        try {
            regName = category.getRegistryName(recipe);
        } catch (Exception ignored) {
        }

        return new JeiRecipeNode<>(
                category,
                recipe,
                slotsView,
                regName,
                aggregatedInputs,
                primaryOutput,
                primaryCount,
                secondaryOutputs
        );
    }

    private static void mergeIngredientSlot(
            List<IngredientSlot> list,
            List<ItemStack> alts,
            long count,
            boolean catalyst) {

        ItemStack first = alts.get(0);
        for (int i = 0; i < list.size(); i++) {
            IngredientSlot existing = list.get(i);
            if (existing.catalyst() == catalyst
                    && existing.alternatives().size() == alts.size()
                    && InventoryPool.matchesForCrafting(existing.primaryStack(), first)) {
                long newCount = catalyst ? Math.max(existing.count(), count) : existing.count() + count;
                list.set(i, new IngredientSlot(existing.alternatives(), newCount, catalyst));
                return;
            }
        }
        List<ItemStack> normalized = alts.stream().map(s -> s.copyWithCount(1)).toList();
        list.add(new IngredientSlot(normalized, count, catalyst));
    }

    public static <C extends AbstractContainerMenu, R> boolean hasTransferHandler(
            JeiRecipeNode<R> node,
            AbstractContainerScreen<C> screen) {
        IJeiRuntime runtime = AutoCrafterJeiPlugin.getRuntime();
        if (runtime == null || node == null || screen == null) {
            return false;
        }
        IRecipeTransferManager transferManager = runtime.getRecipeTransferManager();
        return transferManager.getRecipeTransferHandler(screen.getMenu(), node.getCategory()).isPresent();
    }

    @SuppressWarnings("removal")
    public static <C extends AbstractContainerMenu, R> boolean canTransferNow(
            JeiRecipeNode<R> node,
            AbstractContainerScreen<C> screen) {
        IJeiRuntime runtime = AutoCrafterJeiPlugin.getRuntime();
        Player player = Minecraft.getInstance().player;
        if (runtime == null || node == null || screen == null || player == null) {
            return false;
        }
        C menu = screen.getMenu();
        Optional<IRecipeTransferHandler<C, R>> optHandler =
                runtime.getRecipeTransferManager().getRecipeTransferHandler(menu, node.getCategory());
        if (optHandler.isEmpty()) {
            return false;
        }
        try {
            IRecipeTransferError error = optHandler.get().transferRecipe(
                    menu,
                    node.getRecipe(),
                    node.getSlotsView(),
                    player,
                    false,
                    false
            );
            if (error != null && !error.getType().allowsTransfer) {
                return false;
            }
            // Tom's Simple Storage wraps missing-ingredient errors in Type.COSMETIC (allowsTransfer = true);
            // verify actual ingredient availability against the live pool (including Tom's network items).
            if (error != null && com.gtnhautocrafter.compat.ExternalStorageBridge.isTomsCraftingTerminalMenu(menu)) {
                InventoryPool pool = InventoryPool.fromScreen(screen);
                for (IngredientSlot input : node.getInputs()) {
                    if (pool.countMatchingAny(input.alternatives()) < input.count()) {
                        return false;
                    }
                }
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    @SuppressWarnings("removal")
    public static <C extends AbstractContainerMenu, R> boolean executeTransfer(
            JeiRecipeNode<R> node,
            AbstractContainerScreen<C> screen,
            boolean maxTransfer) {
        IJeiRuntime runtime = AutoCrafterJeiPlugin.getRuntime();
        Player player = Minecraft.getInstance().player;
        if (runtime == null || node == null || screen == null || player == null) {
            return false;
        }
        C menu = screen.getMenu();
        Optional<IRecipeTransferHandler<C, R>> optHandler =
                runtime.getRecipeTransferManager().getRecipeTransferHandler(menu, node.getCategory());
        if (optHandler.isEmpty()) {
            return false;
        }
        try {
            IRecipeTransferError error = optHandler.get().transferRecipe(
                    menu,
                    node.getRecipe(),
                    node.getSlotsView(),
                    player,
                    maxTransfer,
                    true
            );
            return error == null || error.getType().allowsTransfer;
        } catch (Exception e) {
            GtnhAutoCrafterMod.LOGGER.warn("JEI recipe transfer threw an exception", e);
            return false;
        }
    }

    private static List<ItemStack> expandUndamagedVariants(ItemStack stack) {
        List<ItemStack> out = new ArrayList<>(2);
        out.add(stack);
        if (stack.hasTag() || stack.isDamaged()) {
            ItemStack clean = new ItemStack(stack.getItem());
            if (!ItemStack.isSameItemSameTags(stack, clean)) {
                out.add(clean);
            }
        }
        return out;
    }

    public static String formatStackName(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return "Unknown";
        }
        return stack.getHoverName().getString();
    }

    public static String getModId(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return "";
        }
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).getNamespace();
    }
}

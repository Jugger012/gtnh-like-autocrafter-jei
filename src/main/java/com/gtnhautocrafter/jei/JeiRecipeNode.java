package com.gtnhautocrafter.jei;

import mezz.jei.api.gui.ingredient.IRecipeSlotView;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.recipe.category.IRecipeCategory;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Type-safe wrapper around an arbitrary JEI recipe instance, its {@link IRecipeCategory},
 * its {@link IRecipeSlotsView}, and its aggregated inputs, catalysts, and outputs.
 */
public final class JeiRecipeNode<R> {

    public record IngredientSlot(List<ItemStack> alternatives, long count, boolean catalyst) {
        public ItemStack primaryStack() {
            return alternatives.isEmpty() ? ItemStack.EMPTY : alternatives.get(0);
        }
    }

    private final IRecipeCategory<R> category;
    private final R recipe;
    private final IRecipeSlotsView slotsView;
    @Nullable
    private final ResourceLocation registryName;
    private final List<IngredientSlot> inputs;
    private final ItemStack primaryOutput;
    private final long outputCount;
    private final List<ItemStack> secondaryOutputs;

    public JeiRecipeNode(
            IRecipeCategory<R> category,
            R recipe,
            IRecipeSlotsView slotsView,
            @Nullable ResourceLocation registryName,
            List<IngredientSlot> inputs,
            ItemStack primaryOutput,
            long outputCount,
            List<ItemStack> secondaryOutputs) {
        this.category = category;
        this.recipe = recipe;
        this.slotsView = slotsView;
        this.registryName = registryName;
        this.inputs = Collections.unmodifiableList(inputs);
        this.primaryOutput = primaryOutput.copy();
        this.outputCount = Math.max(1L, outputCount);
        this.secondaryOutputs = Collections.unmodifiableList(secondaryOutputs);
    }

    public IRecipeCategory<R> getCategory() {
        return category;
    }

    public RecipeType<R> getRecipeType() {
        return category.getRecipeType();
    }

    public R getRecipe() {
        return recipe;
    }

    public IRecipeSlotsView getSlotsView() {
        return slotsView;
    }

    @Nullable
    public ResourceLocation getRegistryName() {
        return registryName;
    }

    public List<IngredientSlot> getInputs() {
        return inputs;
    }

    public ItemStack getPrimaryOutput() {
        return primaryOutput;
    }

    public long getOutputCount() {
        return outputCount;
    }

    public List<ItemStack> getSecondaryOutputs() {
        return secondaryOutputs;
    }

    public String getCategoryTitle() {
        return category.getTitle().getString();
    }

    public String getUniqueKey() {
        ResourceLocation typeUid = category.getRecipeType().getUid();
        if (registryName != null) {
            return typeUid + "|" + registryName;
        }
        return typeUid + "|@" + System.identityHashCode(recipe);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof JeiRecipeNode<?> that)) {
            return false;
        }
        if (!Objects.equals(category.getRecipeType(), that.category.getRecipeType())) {
            return false;
        }
        if (registryName != null && that.registryName != null) {
            return registryName.equals(that.registryName);
        }
        return recipe == that.recipe;
    }

    @Override
    public int hashCode() {
        if (registryName != null) {
            return Objects.hash(category.getRecipeType(), registryName);
        }
        return Objects.hash(category.getRecipeType(), System.identityHashCode(recipe));
    }

    public static List<ItemStack> extractStacks(IRecipeSlotView slot) {
        return slot.getItemStacks()
                .filter(s -> s != null && !s.isEmpty())
                .toList();
    }
}

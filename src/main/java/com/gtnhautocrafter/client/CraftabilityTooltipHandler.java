package com.gtnhautocrafter.client;

import com.gtnhautocrafter.config.AutoCrafterConfig;
import com.gtnhautocrafter.core.CraftingPlan;
import com.gtnhautocrafter.core.MissingRequirement;
import com.gtnhautocrafter.jei.AutoCrafterJeiPlugin;
import com.gtnhautocrafter.jei.InventoryPool;
import com.gtnhautocrafter.jei.JeiRecipeNode;
import com.gtnhautocrafter.jei.JeiTreeBuilder;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.player.ItemTooltipEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Objects;

/**
 * Appends a live, cached GTNH-style autocraftability status line to item tooltips
 * while a container screen (Crafting Table, Player Inventory, AE2 Terminal, etc.) is open.
 *
 * <ul>
 *   <li>Green {@code ✔ Autocraftable} (with step count for multi-step trees) when all ingredients are available.</li>
 *   <li>Compact {@code ✘ Missing materials (hold Shift)} hint when ingredients are missing, expanding into the
 *       top missing items when Shift is held.</li>
 * </ul>
 */
public final class CraftabilityTooltipHandler {

    private static final long CACHE_TTL_MS = 250L;
    private static final int MAX_MISSING_INLINE = 3;

    private record CacheKey(int containerId, int stateId, long externalHash, int itemId, int tagHash) {
    }

    private enum Status {
        NO_RECIPE,
        CRAFTABLE,
        MISSING
    }

    private record CachedResult(
            CacheKey key,
            long computedAtMs,
            Status status,
            int totalSteps,
            String missingSummary) {
    }

    @Nullable
    private CachedResult lastResult;

    @SubscribeEvent
    public void onItemTooltip(ItemTooltipEvent event) {
        if (!AutoCrafterConfig.SHOW_CRAFTABILITY_TOOLTIP.get()) {
            return;
        }
        if (AutoCrafterJeiPlugin.getRuntime() == null || event.getEntity() == null) {
            return;
        }

        ItemStack stack = event.getItemStack();
        if (stack.isEmpty()) {
            return;
        }

        Minecraft mc = Minecraft.getInstance();
        if (!(mc.screen instanceof AbstractContainerScreen<?> containerScreen)) {
            return;
        }

        AbstractContainerMenu menu = containerScreen.getMenu();
        CacheKey key = new CacheKey(
                menu.containerId,
                menu.getStateId(),
                com.gtnhautocrafter.compat.ExternalStorageBridge.computeExternalStorageFingerprint(menu),
                Item.getId(stack.getItem()),
                Objects.hashCode(stack.getTag())
        );

        long now = System.currentTimeMillis();
        CachedResult cached = lastResult;
        if (cached == null || !cached.key().equals(key) || (now - cached.computedAtMs()) >= CACHE_TTL_MS) {
            cached = evaluate(containerScreen, stack, key, now);
            lastResult = cached;
        }

        if (cached.status() == Status.NO_RECIPE) {
            return;
        }

        if (cached.status() == Status.CRAFTABLE) {
            Component line = cached.totalSteps() > 1
                    ? Component.translatable("tooltip.gtnhautocrafterjei.craftable_steps", cached.totalSteps())
                            .withStyle(ChatFormatting.GREEN)
                    : Component.translatable("tooltip.gtnhautocrafterjei.craftable")
                            .withStyle(ChatFormatting.GREEN);
            event.getToolTip().add(line);
        } else if (cached.status() == Status.MISSING) {
            if (Screen.hasShiftDown() && !cached.missingSummary().isEmpty()) {
                event.getToolTip().add(
                        Component.translatable("tooltip.gtnhautocrafterjei.missing_detail", cached.missingSummary())
                                .withStyle(ChatFormatting.RED)
                );
            } else {
                event.getToolTip().add(
                        Component.translatable("tooltip.gtnhautocrafterjei.missing_hint")
                                .withStyle(ChatFormatting.DARK_GRAY)
                );
            }
        }
    }

    private static CachedResult evaluate(
            AbstractContainerScreen<?> screen,
            ItemStack stack,
            CacheKey key,
            long now) {
        try {
            InventoryPool livePool = InventoryPool.fromScreen(screen);
            JeiRecipeNode<?> root = JeiTreeBuilder.resolveRootRecipeForStack(stack, screen, livePool);
            if (root == null) {
                return new CachedResult(key, now, Status.NO_RECIPE, 0, "");
            }

            long initialOffset = livePool.countMatching(root.getPrimaryOutput());
            CraftingPlan<JeiRecipeNode<?>, ItemStack> plan =
                    JeiTreeBuilder.evaluatePlan(root, 1L, screen, livePool, initialOffset);

            if (!plan.hasBlockers() && plan.selectNextCraftableStep() != null) {
                return new CachedResult(key, now, Status.CRAFTABLE, plan.countTotalSteps(), "");
            }

            String summary = formatMissingSummary(plan.getMissingRequirements());
            return new CachedResult(key, now, Status.MISSING, 0, summary);
        } catch (Exception ignored) {
            return new CachedResult(key, now, Status.NO_RECIPE, 0, "");
        }
    }

    static String formatMissingSummary(List<MissingRequirement<ItemStack>> missing) {
        if (missing == null || missing.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        int limit = Math.min(missing.size(), MAX_MISSING_INLINE);
        for (int i = 0; i < limit; i++) {
            if (i > 0) {
                sb.append(", ");
            }
            MissingRequirement<ItemStack> req = missing.get(i);
            sb.append(req.getAmount()).append("x ").append(req.getItemName());
        }
        if (missing.size() > limit) {
            sb.append(" (+").append(missing.size() - limit).append(")");
        }
        return sb.toString();
    }
}

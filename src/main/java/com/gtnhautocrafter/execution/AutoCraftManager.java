package com.gtnhautocrafter.execution;

import com.gtnhautocrafter.GtnhAutoCrafterMod;
import com.gtnhautocrafter.compat.ExternalStorageBridge;
import com.gtnhautocrafter.config.AutoCrafterConfig;
import com.gtnhautocrafter.core.CraftingPlan;
import com.gtnhautocrafter.core.CraftingStep;
import com.gtnhautocrafter.core.MissingRequirement;
import com.gtnhautocrafter.jei.InventoryPool;
import com.gtnhautocrafter.jei.JeiRecipeNode;
import com.gtnhautocrafter.jei.JeiTreeBuilder;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ResultSlot;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import java.util.List;

/**
 * Tick-driven client-side JEI autocrafting coordinator for Project Infinity 0.1.
 *
 * <p>Executes JEI {@code IRecipeTransferHandler} transfers step-by-step from the bottom up,
 * waits for server grid sync, extracts exact batch counts (avoiding overcrafting when
 * {@code maxTransfer} is not appropriate), and restores player inventory layout when finished.
 */
public final class AutoCraftManager {

    public enum BannerKind {
        SUCCESS,
        PARTIAL,
        WARNING,
        ERROR
    }

    public record StatusBanner(
            BannerKind kind,
            Component headline,
            List<MissingRequirement<ItemStack>> missing,
            long createdAtMs,
            long durationMs) {

        public boolean isExpired(long nowMs) {
            return nowMs - createdAtMs >= durationMs;
        }
    }

    private static final AutoCraftManager INSTANCE = new AutoCraftManager();
    private static final int MAX_CONSECUTIVE_STALLS = 2;

    @Nullable
    private AutoCraftJob activeJob;
    @Nullable
    private StatusBanner lastBanner;

    private BannerKind pendingKind = BannerKind.SUCCESS;
    private Component pendingHeadline = Component.empty();
    private List<MissingRequirement<ItemStack>> pendingMissing = List.of();

    private AutoCraftManager() {
    }

    public static AutoCraftManager getInstance() {
        return INSTANCE;
    }

    public boolean isRunning() {
        return activeJob != null;
    }

    @Nullable
    public AutoCraftJob getActiveJob() {
        return activeJob;
    }

    @Nullable
    public StatusBanner getActiveBanner() {
        if (lastBanner != null && lastBanner.isExpired(System.currentTimeMillis())) {
            lastBanner = null;
        }
        return lastBanner;
    }

    public void showBanner(BannerKind kind, Component headline, List<MissingRequirement<ItemStack>> missing) {
        long duration = missing != null && !missing.isEmpty() ? 7000L : 4500L;
        this.lastBanner = new StatusBanner(
                kind,
                headline,
                missing == null ? List.of() : List.copyOf(missing),
                System.currentTimeMillis(),
                duration
        );
    }

    public boolean startJob(AbstractContainerScreen<?> screen, JeiRecipeNode<?> rootRecipe, long targetBatches) {
        if (screen == null || rootRecipe == null) {
            showBanner(BannerKind.WARNING, Component.translatable("status.gtnhautocrafterjei.no_target"), List.of());
            return false;
        }

        if (activeJob != null) {
            cancelCurrentJob(false);
        }

        InventoryPool livePool = InventoryPool.fromScreen(screen);
        ItemStack goalItem = rootRecipe.getPrimaryOutput();
        String goalName = JeiTreeBuilder.formatStackName(goalItem);
        long initialGoalOffset = livePool.countMatching(goalItem);

        CraftingPlan<JeiRecipeNode<?>, ItemStack> initialPlan =
                JeiTreeBuilder.evaluatePlan(rootRecipe, targetBatches, screen, livePool, initialGoalOffset);

        if (initialPlan.isGoalSatisfied()) {
            showBanner(BannerKind.SUCCESS,
                    Component.translatable("status.gtnhautocrafterjei.already_satisfied", goalName),
                    List.of());
            playClickSound();
            return false;
        }

        if (!AutoCrafterConfig.ALLOW_PARTIAL_CRAFTING.get() && initialPlan.hasBlockers()) {
            reportBlocked(goalName, initialPlan.getMissingRequirements());
            return false;
        }

        if (initialPlan.selectNextCraftableStep() == null) {
            reportBlocked(goalName, initialPlan.getMissingRequirements());
            return false;
        }

        InventoryLayoutManager.LayoutSnapshot layoutSnapshot =
                InventoryLayoutManager.snapshot(screen.getMenu());

        AutoCraftJob job = new AutoCraftJob(
                screen,
                rootRecipe,
                targetBatches,
                initialGoalOffset,
                goalItem,
                goalName,
                layoutSnapshot
        );
        job.setTotalInitialSteps(initialPlan.countTotalSteps());

        this.activeJob = job;
        this.lastBanner = null;
        return true;
    }

    public void cancelCurrentJob(boolean showFeedback) {
        AutoCraftJob job = this.activeJob;
        if (job == null) {
            return;
        }
        this.activeJob = null;
        if (showFeedback) {
            showBanner(
                    BannerKind.WARNING,
                    Component.translatable("status.gtnhautocrafterjei.cancelled", job.getExecutedSteps()),
                    List.of()
            );
        }
    }

    public void onClientTick() {
        AutoCraftJob job = this.activeJob;
        if (job == null) {
            return;
        }

        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.screen != job.getScreen()) {
            cancelCurrentJob(false);
            return;
        }

        AbstractContainerScreen<?> screen = job.getScreen();
        AbstractContainerMenu menu = screen.getMenu();

        if (job.getExecutedSteps() >= AutoCrafterConfig.MAX_TOTAL_STEPS_PER_JOB.get()) {
            beginCleanup(job, BannerKind.WARNING,
                    Component.translatable("status.gtnhautocrafterjei.stalled"),
                    List.of());
            return;
        }

        switch (job.getPhase()) {
            case READY_TO_PLAN -> tickPlanAndTransfer(job, screen, menu);
            case WAITING_FOR_GRID_POPULATE -> tickWaitForSync(job, menu, AutoCraftJob.Phase.TAKING_OUTPUT, true);
            case TAKING_OUTPUT -> tickTakeOutput(job, screen, menu);
            case WAITING_FOR_OUTPUT_SYNC -> tickWaitForSync(job, menu, AutoCraftJob.Phase.READY_TO_PLAN, true);
            case CLEARING_GRID -> tickClearGrid(job, screen, menu);
            case WAITING_FOR_CLEAR_SYNC -> tickWaitForSync(job, menu, AutoCraftJob.Phase.RESTORING_LAYOUT, false);
            case RESTORING_LAYOUT -> tickRestoreAndComplete(job, screen);
        }
    }

    private void tickPlanAndTransfer(AutoCraftJob job, AbstractContainerScreen<?> screen, AbstractContainerMenu menu) {
        if (!menu.getCarried().isEmpty()) {
            job.incrementStalls();
            if (job.getConsecutiveStalls() > MAX_CONSECUTIVE_STALLS) {
                beginCleanup(job, BannerKind.WARNING,
                        Component.translatable("status.gtnhautocrafterjei.stalled"),
                        List.of());
            }
            return;
        }

        // Clear any leftover items in the grid before transferring a different recipe
        InventoryLayoutManager.clearCraftingGrid(screen);

        // Hard cap: once the requested number of root batches has been taken out of the output slot,
        // the job is done, even if the client inventory has not caught up with the server yet.
        // Re-planning against a stale inventory used to craft one extra batch (Shift+C crafting 2 items).
        if (job.getRemainingRootBatches() <= 0L) {
            finishSuccess(job);
            return;
        }

        InventoryPool livePool = InventoryPool.fromScreen(screen);
        CraftingPlan<JeiRecipeNode<?>, ItemStack> plan = JeiTreeBuilder.evaluatePlan(
                job.getRootRecipe(),
                job.getTargetBatches(),
                screen,
                livePool,
                job.getInitialGoalOffset()
        );

        if (plan.isGoalSatisfied()) {
            finishSuccess(job);
            return;
        }

        CraftingStep<JeiRecipeNode<?>, ItemStack> nextStep = plan.selectNextCraftableStep();
        if (nextStep == null) {
            if (job.getExecutedSteps() > 0) {
                beginCleanup(job, BannerKind.PARTIAL,
                        Component.translatable("status.gtnhautocrafterjei.completed_partial",
                                job.getGoalName(), job.getExecutedSteps()),
                        plan.getMissingRequirements());
            } else {
                reportBlocked(job.getGoalName(), plan.getMissingRequirements());
                this.activeJob = null;
            }
            return;
        }

        JeiRecipeNode<?> node = nextStep.getRecipe();
        long neededBatches = Math.max(1L, nextStep.getNeededBatches());
        if (isRootRecipe(job, node)) {
            neededBatches = Math.max(1L, Math.min(neededBatches, job.getRemainingRootBatches()));
        }

        // Only request maxTransfer (64x stack) when we want >= maxStackSize batches AND recipe has no unstackable reusable catalysts
        // (because shift-transferring with an unstackable crystal/tool only places 1 crystal in the grid anyway),
        // AND not in Tom's Simple Storage Crafting Terminal (whose "fill" packet ignores maxTransfer and only places 1x item per slot).
        boolean isTomsTerminal = ExternalStorageBridge.isTomsCraftingTerminalMenu(menu);
        boolean hasReusableCatalyst = node.getInputs().stream().anyMatch(JeiRecipeNode.IngredientSlot::catalyst);
        int maxStackBatches = Math.max(1, node.getPrimaryOutput().getMaxStackSize() / (int) Math.max(1L, node.getOutputCount()));
        boolean useMaxTransfer = !isTomsTerminal && !hasReusableCatalyst && neededBatches > 1L && neededBatches >= maxStackBatches && maxStackBatches > 1;
        long plannedThisStep = useMaxTransfer ? Math.min(neededBatches, maxStackBatches) : 1L;

        ContainerSyncTracker.Snapshot before = ContainerSyncTracker.capture(menu);
        job.setCurrentStep(node, nextStep.getOutputItem(), nextStep.getOutputName(), plannedThisStep);

        boolean transferred = JeiTreeBuilder.executeTransfer(node, screen, useMaxTransfer);
        if (!transferred) {
            job.incrementStalls();
            if (job.getConsecutiveStalls() >= MAX_CONSECUTIVE_STALLS) {
                beginCleanup(job, BannerKind.WARNING,
                        Component.translatable("status.gtnhautocrafterjei.stalled"),
                        plan.getMissingRequirements());
            }
            return;
        }

        job.incrementExecutedSteps();
        job.beginSyncWait(before, AutoCraftJob.Phase.WAITING_FOR_GRID_POPULATE);
    }

    private void tickTakeOutput(AutoCraftJob job, AbstractContainerScreen<?> screen, AbstractContainerMenu menu) {
        Minecraft mc = Minecraft.getInstance();
        MultiPlayerGameMode gameMode = mc.gameMode;
        Player player = mc.player;
        if (gameMode == null || player == null) {
            cancelCurrentJob(false);
            return;
        }

        Slot outputSlot = findMatchingOutputSlot(menu, job.getCurrentRecipe());
        if (outputSlot != null && outputSlot.hasItem()) {
            ContainerSyncTracker.Snapshot beforeClick = ContainerSyncTracker.capture(menu);
            if (!ExternalStorageBridge.tryCraftAe2Output(outputSlot)) {
                gameMode.handleInventoryMouseClick(menu.containerId, outputSlot.index, 0, ClickType.QUICK_MOVE, player);
            }
            if (isRootRecipe(job, job.getCurrentRecipe())) {
                job.addRootBatchesTaken(Math.max(1L, job.getCurrentStepBatches()));
            }
            job.beginSyncWait(beforeClick, AutoCraftJob.Phase.WAITING_FOR_OUTPUT_SYNC);
        } else {
            // Processing transfer handlers (e.g. machines that start processing immediately without a ResultSlot)
            // or stalled crafting grid
            job.incrementStalls();
            if (job.getConsecutiveStalls() >= MAX_CONSECUTIVE_STALLS) {
                beginCleanup(job, BannerKind.WARNING,
                        Component.translatable("status.gtnhautocrafterjei.stalled"),
                        List.of());
            } else {
                job.setPhase(AutoCraftJob.Phase.READY_TO_PLAN);
            }
        }
    }

    private void finishSuccess(AutoCraftJob job) {
        long totalOutput = job.getTargetBatches() * job.getRootRecipe().getOutputCount();
        beginCleanup(job, BannerKind.SUCCESS,
                Component.translatable("status.gtnhautocrafterjei.completed",
                        totalOutput, job.getGoalName(), job.getExecutedSteps()),
                List.of());
    }

    private static boolean isRootRecipe(AutoCraftJob job, @Nullable JeiRecipeNode<?> node) {
        return node != null && (node == job.getRootRecipe() || node.equals(job.getRootRecipe()));
    }

    @Nullable
    private Slot findMatchingOutputSlot(AbstractContainerMenu menu, @Nullable JeiRecipeNode<?> recipeNode) {
        if (menu == null) {
            return null;
        }
        // 1. Standard ResultSlot (Vanilla Crafting Table, Player 2x2, Crafting Station)
        for (Slot slot : menu.slots) {
            if (slot instanceof ResultSlot && slot.hasItem()) {
                return slot;
            }
        }
        // 2. Custom crafting tables (Extended Crafting Basic/Advanced/Elite/Ultimate/Epic tables, AE2 Crafting Terminal, RS Crafting Grid)
        if (recipeNode != null && !recipeNode.getPrimaryOutput().isEmpty()) {
            ItemStack expected = recipeNode.getPrimaryOutput();
            for (Slot slot : menu.slots) {
                if (slot.hasItem() && !(slot.container instanceof Inventory)) {
                    // Output slots never allow arbitrary item placement (mayPlace == false)
                    if (!slot.mayPlace(expected) && InventoryPool.matchesForCrafting(slot.getItem(), expected)) {
                        return slot;
                    }
                }
            }
        }
        return null;
    }

    private void tickWaitForSync(
            AutoCraftJob job,
            AbstractContainerMenu menu,
            AutoCraftJob.Phase nextPhase,
            boolean checkForStall) {

        ContainerSyncTracker.Snapshot now = ContainerSyncTracker.capture(menu);
        boolean changed = now.hasChangedComparedTo(job.getPreActionSync());

        if (!job.isSyncObserved()) {
            if (changed) {
                job.resetStalls();
                int delay = AutoCrafterConfig.TICK_DELAY_BETWEEN_STEPS.get();
                job.markSyncObserved(delay);
                if (delay <= 0) {
                    job.setPhase(nextPhase);
                }
                return;
            }
            job.incrementTicksWaitingForSync();
            if (job.getTicksWaitingForSync() >= AutoCrafterConfig.SYNC_TIMEOUT_TICKS.get()) {
                if (checkForStall) {
                    job.incrementStalls();
                    if (job.getConsecutiveStalls() >= MAX_CONSECUTIVE_STALLS) {
                        beginCleanup(job, BannerKind.WARNING,
                                Component.translatable("status.gtnhautocrafterjei.stalled"),
                                List.of());
                        return;
                    }
                }
                job.setPhase(nextPhase);
            }
        } else if (job.tickPostSyncDelay()) {
            job.setPhase(nextPhase);
        }
    }

    private void beginCleanup(
            AutoCraftJob job,
            BannerKind kind,
            Component headline,
            List<MissingRequirement<ItemStack>> missing) {
        this.pendingKind = kind;
        this.pendingHeadline = headline;
        this.pendingMissing = missing == null ? List.of() : List.copyOf(missing);

        if (AutoCrafterConfig.CLEAR_GRID_ON_FINISH.get()) {
            job.setPhase(AutoCraftJob.Phase.CLEARING_GRID);
        } else if (AutoCrafterConfig.RESTORE_LAYOUT_ON_FINISH.get()) {
            job.setPhase(AutoCraftJob.Phase.RESTORING_LAYOUT);
        } else {
            finishJob(kind, headline, missing);
        }
    }

    private void tickClearGrid(AutoCraftJob job, AbstractContainerScreen<?> screen, AbstractContainerMenu menu) {
        ContainerSyncTracker.Snapshot before = ContainerSyncTracker.capture(menu);
        boolean clearedAny = InventoryLayoutManager.clearCraftingGrid(screen);
        if (clearedAny) {
            job.beginSyncWait(before, AutoCraftJob.Phase.WAITING_FOR_CLEAR_SYNC);
        } else if (AutoCrafterConfig.RESTORE_LAYOUT_ON_FINISH.get()) {
            job.setPhase(AutoCraftJob.Phase.RESTORING_LAYOUT);
        } else {
            finishJob(pendingKind, pendingHeadline, pendingMissing);
        }
    }

    private void tickRestoreAndComplete(AutoCraftJob job, AbstractContainerScreen<?> screen) {
        if (AutoCrafterConfig.RESTORE_LAYOUT_ON_FINISH.get()) {
            InventoryLayoutManager.restoreLayout(screen, job.getLayoutSnapshot());
        }
        finishJob(pendingKind, pendingHeadline, pendingMissing);
    }

    private void finishJob(
            BannerKind kind,
            Component headline,
            List<MissingRequirement<ItemStack>> missing) {

        this.activeJob = null;
        showBanner(kind, headline, missing);

        if (AutoCrafterConfig.SHOW_MISSING_IN_CHAT.get() && missing != null && !missing.isEmpty()) {
            printMissingToChat(headline, missing);
        }

        if (kind == BannerKind.SUCCESS || kind == BannerKind.PARTIAL) {
            playClickSound();
        }
    }

    private void reportBlocked(String goalName, List<MissingRequirement<ItemStack>> missing) {
        Component headline = Component.translatable("status.gtnhautocrafterjei.nothing_craftable", goalName);
        showBanner(BannerKind.ERROR, headline, missing);
        if (AutoCrafterConfig.SHOW_MISSING_IN_CHAT.get() && missing != null && !missing.isEmpty()) {
            printMissingToChat(headline, missing);
        }
    }

    private void printMissingToChat(Component headline, List<MissingRequirement<ItemStack>> missing) {
        Player player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }
        player.displayClientMessage(headline.copy().withStyle(ChatFormatting.YELLOW), false);
        int limit = Math.min(missing.size(), 8);
        for (int i = 0; i < limit; i++) {
            MissingRequirement<ItemStack> req = missing.get(i);
            Component line = req.isMachineStep()
                    ? Component.translatable("status.gtnhautocrafterjei.missing_machine",
                            req.getAmount(), req.getItemName(), req.getMachineCategory())
                            .withStyle(ChatFormatting.AQUA)
                    : Component.translatable("status.gtnhautocrafterjei.missing_item",
                            req.getAmount(), req.getItemName())
                            .withStyle(ChatFormatting.RED);
            player.displayClientMessage(line, false);
        }
        if (missing.size() > limit) {
            player.displayClientMessage(
                    Component.translatable("status.gtnhautocrafterjei.more_items", missing.size() - limit)
                            .withStyle(ChatFormatting.GRAY),
                    false
            );
        }
    }

    public static void playClickSound() {
        if (!AutoCrafterConfig.PLAY_SOUNDS.get()) {
            return;
        }
        Minecraft.getInstance().getSoundManager()
                .play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
    }
}

package com.gtnhautocrafter.execution;

import com.gtnhautocrafter.jei.JeiRecipeNode;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;

/**
 * Mutable execution state for a single in-progress JEI autocrafting job.
 *
 * <p>Because JEI's {@code IRecipeTransferHandler} populates the crafting grid without
 * automatically clicking the output slot, each step runs a two-stage cycle:
 * {@code TRANSFER -> WAIT_GRID_SYNC -> TAKE_OUTPUT -> WAIT_OUTPUT_SYNC}.
 */
public final class AutoCraftJob {

    public enum Phase {
        READY_TO_PLAN,
        WAITING_FOR_GRID_POPULATE,
        TAKING_OUTPUT,
        WAITING_FOR_OUTPUT_SYNC,
        CLEARING_GRID,
        WAITING_FOR_CLEAR_SYNC,
        RESTORING_LAYOUT
    }

    private final AbstractContainerScreen<?> screen;
    private final JeiRecipeNode<?> rootRecipe;
    private final long targetBatches;
    private final long initialGoalOffset;
    private final ItemStack goalDisplayItem;
    private final String goalName;
    private final InventoryLayoutManager.LayoutSnapshot layoutSnapshot;

    private Phase phase = Phase.READY_TO_PLAN;
    private int totalInitialSteps = 1;
    private int executedSteps = 0;

    @Nullable
    private JeiRecipeNode<?> currentRecipe;
    private ItemStack currentStepItem = ItemStack.EMPTY;
    private String currentStepName = "";
    private long currentStepBatches = 0L;

    @Nullable
    private ContainerSyncTracker.Snapshot preActionSync;
    private int ticksWaitingForSync = 0;
    private int postSyncDelayTicks = 0;
    private boolean syncObserved = false;
    private int consecutiveStalls = 0;
    private long rootBatchesTaken = 0L;
    private long drainBatchesRemaining = 0L;

    public AutoCraftJob(
            AbstractContainerScreen<?> screen,
            JeiRecipeNode<?> rootRecipe,
            long targetBatches,
            long initialGoalOffset,
            ItemStack goalDisplayItem,
            String goalName,
            InventoryLayoutManager.LayoutSnapshot layoutSnapshot) {
        this.screen = screen;
        this.rootRecipe = rootRecipe;
        this.targetBatches = Math.max(1L, targetBatches);
        this.initialGoalOffset = initialGoalOffset;
        this.goalDisplayItem = goalDisplayItem.copy();
        this.goalName = goalName;
        this.layoutSnapshot = layoutSnapshot;
    }

    public AbstractContainerScreen<?> getScreen() {
        return screen;
    }

    public JeiRecipeNode<?> getRootRecipe() {
        return rootRecipe;
    }

    public long getTargetBatches() {
        return targetBatches;
    }

    public long getInitialGoalOffset() {
        return initialGoalOffset;
    }

    public ItemStack getGoalDisplayItem() {
        return goalDisplayItem;
    }

    public String getGoalName() {
        return goalName;
    }

    public InventoryLayoutManager.LayoutSnapshot getLayoutSnapshot() {
        return layoutSnapshot;
    }

    public Phase getPhase() {
        return phase;
    }

    public void setPhase(Phase phase) {
        this.phase = phase;
    }

    public int getTotalInitialSteps() {
        return totalInitialSteps;
    }

    public void setTotalInitialSteps(int totalInitialSteps) {
        this.totalInitialSteps = Math.max(1, totalInitialSteps);
    }

    public int getExecutedSteps() {
        return executedSteps;
    }

    public void incrementExecutedSteps() {
        this.executedSteps++;
    }

    @Nullable
    public JeiRecipeNode<?> getCurrentRecipe() {
        return currentRecipe;
    }

    public ItemStack getCurrentStepItem() {
        return currentStepItem;
    }

    public String getCurrentStepName() {
        return currentStepName;
    }

    public long getCurrentStepBatches() {
        return currentStepBatches;
    }

    public void setCurrentStep(JeiRecipeNode<?> recipe, ItemStack item, String name, long batches) {
        this.currentRecipe = recipe;
        this.currentStepItem = item.copy();
        this.currentStepName = name;
        this.currentStepBatches = batches;
    }

    public void beginSyncWait(ContainerSyncTracker.Snapshot preActionSync, Phase waitPhase) {
        this.preActionSync = preActionSync;
        this.phase = waitPhase;
        this.ticksWaitingForSync = 0;
        this.postSyncDelayTicks = 0;
        this.syncObserved = false;
    }

    @Nullable
    public ContainerSyncTracker.Snapshot getPreActionSync() {
        return preActionSync;
    }

    public int getTicksWaitingForSync() {
        return ticksWaitingForSync;
    }

    public void incrementTicksWaitingForSync() {
        this.ticksWaitingForSync++;
    }

    public boolean isSyncObserved() {
        return syncObserved;
    }

    public void markSyncObserved(int delayTicks) {
        this.syncObserved = true;
        this.postSyncDelayTicks = delayTicks;
    }

    public boolean tickPostSyncDelay() {
        if (postSyncDelayTicks <= 0) {
            return true;
        }
        postSyncDelayTicks--;
        return postSyncDelayTicks <= 0;
    }

    /** Number of root-recipe batches already taken out of the output slot by this job. */
    public long getRootBatchesTaken() {
        return rootBatchesTaken;
    }

    public void addRootBatchesTaken(long batches) {
        this.rootBatchesTaken += Math.max(0L, batches);
    }

    /** Root-recipe batches still to craft; never negative. */
    public long getRemainingRootBatches() {
        return Math.max(0L, targetBatches - rootBatchesTaken);
    }

    public long getDrainBatchesRemaining() {
        return drainBatchesRemaining;
    }

    public void setDrainBatchesRemaining(long drainBatchesRemaining) {
        this.drainBatchesRemaining = Math.max(0L, drainBatchesRemaining);
    }

    public void consumeDrainBatches(long count) {
        this.drainBatchesRemaining = Math.max(0L, this.drainBatchesRemaining - Math.max(0L, count));
    }

    public int getConsecutiveStalls() {
        return consecutiveStalls;
    }

    public void resetStalls() {
        this.consecutiveStalls = 0;
    }

    public void incrementStalls() {
        this.consecutiveStalls++;
    }
}

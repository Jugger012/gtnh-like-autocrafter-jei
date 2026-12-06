package com.gtnhautocrafter.core;

import javax.annotation.Nullable;
import java.util.Collections;
import java.util.List;

/**
 * Output of {@link DependencyPlanner}: ordered executable steps plus any missing
 * raw materials or unsupported machine steps.
 */
public final class CraftingPlan<R, S> {
    private final List<CraftingStep<R, S>> orderedSteps;
    private final List<MissingRequirement<S>> missingRequirements;
    private final boolean goalSatisfied;

    public CraftingPlan(
            List<CraftingStep<R, S>> orderedSteps,
            List<MissingRequirement<S>> missingRequirements,
            boolean goalSatisfied) {
        this.orderedSteps = Collections.unmodifiableList(orderedSteps);
        this.missingRequirements = Collections.unmodifiableList(missingRequirements);
        this.goalSatisfied = goalSatisfied;
    }

    public List<CraftingStep<R, S>> getOrderedSteps() {
        return orderedSteps;
    }

    public List<MissingRequirement<S>> getMissingRequirements() {
        return missingRequirements;
    }

    public boolean isGoalSatisfied() {
        return goalSatisfied;
    }

    public boolean hasBlockers() {
        return !missingRequirements.isEmpty();
    }

    /**
     * Returns the first bottom-up step that can be crafted right now in the active container.
     */
    @Nullable
    public CraftingStep<R, S> selectNextCraftableStep() {
        for (CraftingStep<R, S> step : orderedSteps) {
            if (step.isCraftableNow() && step.getNeededBatches() > 0L) {
                return step;
            }
        }
        return null;
    }

    public int countTotalSteps() {
        return orderedSteps.size();
    }
}

package com.gtnhautocrafter.core;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Converts a progress-evaluated crafting dependency tree into a topologically sorted
 * bottom-up {@link CraftingPlan} and a deduplicated list of missing raw ingredients
 * and unsupported machine steps.
 *
 * <p>Key properties tailored for GregTech / Monifactory:
 * <ul>
 *   <li>Handles DAGs where the same intermediate recipe (e.g. Iron Rod, Copper Wire)
 *       appears in multiple branches at different depths — aggregates total batches
 *       and schedules it strictly before every consumer.</li>
 *   <li>Protects against cyclic recipe graphs via per-path visited tracking.</li>
 *   <li>Distinguishes raw missing items from machine-only intermediate steps
 *       (e.g. Wiremill, Bender, Polarizer, Assembler) so the player receives clear feedback.</li>
 *   <li>Supports partial crafting: even if one branch is blocked by a missing machine output
 *       or raw material, independent craftable branches remain schedulable.</li>
 * </ul>
 */
public final class DependencyPlanner {

    private DependencyPlanner() {
    }

    public static <R, S> CraftingPlan<R, S> plan(CraftingNode<R, S> root) {
        return plan(root, true);
    }

    /**
     * Builds a bottom-up execution plan from {@code root}.
     *
     * @param root                    the evaluated root goal node
     * @param craftUnderMachineNodes  if true, crafting-table sub-recipes nested under an unsupported
     *                                machine recipe are still included so intermediates can be prepared
     */
    public static <R, S> CraftingPlan<R, S> plan(CraftingNode<R, S> root, boolean craftUnderMachineNodes) {
        if (root == null || root.isSatisfied()) {
            return new CraftingPlan<>(List.of(), List.of(), true);
        }

        Map<R, StepAccumulator<R, S>> stepsByRecipe = new LinkedHashMap<>();
        // Adjacency: dependency -> set of dependents (consumers that must run AFTER dependency)
        Map<R, Set<R>> dependents = new HashMap<>();
        Map<R, Set<R>> dependencies = new HashMap<>();
        Map<MissingKey<S>, MissingAccumulator<S>> missing = new LinkedHashMap<>();

        int[] discoveryCounter = {0};
        Set<R> activePath = new HashSet<>();

        traverse(
                root,
                null,
                0,
                false,
                craftUnderMachineNodes,
                activePath,
                stepsByRecipe,
                dependents,
                dependencies,
                missing,
                discoveryCounter
        );

        List<CraftingStep<R, S>> orderedSteps = topologicalSort(stepsByRecipe, dependents, dependencies);
        List<MissingRequirement<S>> missingList = new ArrayList<>(missing.size());
        for (MissingAccumulator<S> acc : missing.values()) {
            if (acc.amount > 0L) {
                missingList.add(new MissingRequirement<>(acc.item, acc.itemName, acc.amount, acc.machineCategory));
            }
        }

        return new CraftingPlan<>(orderedSteps, missingList, false);
    }

    private static <R, S> void traverse(
            CraftingNode<R, S> node,
            R parentSupportedRecipe,
            int depth,
            boolean underUnsupportedMachine,
            boolean craftUnderMachineNodes,
            Set<R> activePath,
            Map<R, StepAccumulator<R, S>> stepsByRecipe,
            Map<R, Set<R>> dependents,
            Map<R, Set<R>> dependencies,
            Map<MissingKey<S>, MissingAccumulator<S>> missing,
            int[] discoveryCounter) {

        if (node == null || node.isSatisfied()) {
            return;
        }

        // Leaf node: raw material or unresolved ingredient
        if (!node.hasRecipe()) {
            if (!underUnsupportedMachine && node.getNeededAmount() > 0L) {
                addMissing(missing, node.getItem(), node.getItemName(), node.getNeededAmount(), null);
            }
            return;
        }

        R recipe = node.getRecipe();
        if (!activePath.add(recipe)) {
            // Cycle guard — treat as missing instead of infinite recursion
            if (!underUnsupportedMachine && node.getNeededAmount() > 0L) {
                addMissing(missing, node.getItem(), node.getItemName(), node.getNeededAmount(), null);
            }
            return;
        }

        try {
            if (!node.isSupportedInCurrentScreen()) {
                // Machine-only or unsupported recipe (e.g. GTCEu Wiremill, Bender, Polarizer, Assembler)
                if (!underUnsupportedMachine && node.getNeededAmount() > 0L) {
                    String cat = node.getCategoryName();
                    if (cat == null || cat.isEmpty()) {
                        cat = "Machine";
                    }
                    addMissing(missing, node.getItem(), node.getItemName(), node.getNeededAmount(), cat);
                }
                if (craftUnderMachineNodes) {
                    for (CraftingNode<R, S> child : node.getChildren()) {
                        traverse(
                                child,
                                null,
                                depth + 1,
                                true,
                                true,
                                activePath,
                                stepsByRecipe,
                                dependents,
                                dependencies,
                                missing,
                                discoveryCounter
                        );
                    }
                }
                return;
            }

            // Supported crafting recipe in the currently open container
            StepAccumulator<R, S> acc = stepsByRecipe.computeIfAbsent(recipe, r ->
                    new StepAccumulator<>(
                            r,
                            node.getItem(),
                            node.getItemName(),
                            discoveryCounter[0]++,
                            node.isCraftableNow()
                    ));
            acc.neededBatches += node.getNeededBatches();
            acc.neededAmount += node.getNeededAmount();
            acc.maxDepth = Math.max(acc.maxDepth, depth);
            acc.craftableNow = acc.craftableNow || node.isCraftableNow();

            dependents.computeIfAbsent(recipe, k -> new LinkedHashSet<>());
            dependencies.computeIfAbsent(recipe, k -> new LinkedHashSet<>());

            if (parentSupportedRecipe != null && !parentSupportedRecipe.equals(recipe)) {
                dependents.computeIfAbsent(recipe, k -> new LinkedHashSet<>()).add(parentSupportedRecipe);
                dependencies.computeIfAbsent(parentSupportedRecipe, k -> new LinkedHashSet<>()).add(recipe);
            }

            for (CraftingNode<R, S> child : node.getChildren()) {
                traverse(
                        child,
                        recipe,
                        depth + 1,
                        underUnsupportedMachine,
                        craftUnderMachineNodes,
                        activePath,
                        stepsByRecipe,
                        dependents,
                        dependencies,
                        missing,
                        discoveryCounter
                );
            }
        } finally {
            activePath.remove(recipe);
        }
    }

    private static <R, S> List<CraftingStep<R, S>> topologicalSort(
            Map<R, StepAccumulator<R, S>> stepsByRecipe,
            Map<R, Set<R>> dependents,
            Map<R, Set<R>> dependencies) {

        if (stepsByRecipe.isEmpty()) {
            return List.of();
        }

        // Kahn's algorithm with deterministic deepest-first tie breaking
        Map<R, Integer> inDegree = new HashMap<>(stepsByRecipe.size());
        for (R recipe : stepsByRecipe.keySet()) {
            Set<R> deps = dependencies.get(recipe);
            inDegree.put(recipe, deps == null ? 0 : deps.size());
        }

        Comparator<StepAccumulator<R, S>> priorityOrder = Comparator
                .<StepAccumulator<R, S>>comparingInt(a -> -a.maxDepth)
                .thenComparingInt(a -> a.discoveryIndex);

        List<StepAccumulator<R, S>> ready = new ArrayList<>();
        for (Map.Entry<R, Integer> entry : inDegree.entrySet()) {
            if (entry.getValue() == 0) {
                ready.add(stepsByRecipe.get(entry.getKey()));
            }
        }
        ready.sort(priorityOrder);

        List<CraftingStep<R, S>> result = new ArrayList<>(stepsByRecipe.size());
        Set<R> emitted = new HashSet<>(stepsByRecipe.size());
        Deque<StepAccumulator<R, S>> queue = new ArrayDeque<>(ready);

        while (!queue.isEmpty()) {
            StepAccumulator<R, S> current = queue.pollFirst();
            if (!emitted.add(current.recipe)) {
                continue;
            }
            result.add(current.toStep());

            Set<R> consumers = dependents.get(current.recipe);
            if (consumers != null && !consumers.isEmpty()) {
                List<StepAccumulator<R, S>> newlyReady = new ArrayList<>();
                for (R consumer : consumers) {
                    int remaining = inDegree.merge(consumer, -1, Integer::sum);
                    if (remaining == 0) {
                        newlyReady.add(stepsByRecipe.get(consumer));
                    }
                }
                if (!newlyReady.isEmpty()) {
                    newlyReady.sort(priorityOrder);
                    // Merge into queue keeping deepest-first order
                    List<StepAccumulator<R, S>> merged = new ArrayList<>(queue.size() + newlyReady.size());
                    merged.addAll(queue);
                    merged.addAll(newlyReady);
                    merged.sort(priorityOrder);
                    queue.clear();
                    queue.addAll(merged);
                }
            }
        }

        // Safety fallback if a cross-branch cycle prevented some nodes from reaching in-degree 0
        if (result.size() < stepsByRecipe.size()) {
            List<StepAccumulator<R, S>> leftover = new ArrayList<>();
            for (StepAccumulator<R, S> acc : stepsByRecipe.values()) {
                if (!emitted.contains(acc.recipe)) {
                    leftover.add(acc);
                }
            }
            leftover.sort(priorityOrder);
            for (StepAccumulator<R, S> acc : leftover) {
                result.add(acc.toStep());
            }
        }

        return result;
    }

    private static <S> void addMissing(
            Map<MissingKey<S>, MissingAccumulator<S>> missing,
            S item,
            String itemName,
            long amount,
            String machineCategory) {
        MissingKey<S> key = new MissingKey<>(item, machineCategory);
        MissingAccumulator<S> acc = missing.computeIfAbsent(key,
                k -> new MissingAccumulator<>(item, itemName, machineCategory));
        acc.amount += amount;
    }

    private static final class StepAccumulator<R, S> {
        final R recipe;
        final S outputItem;
        final String outputName;
        final int discoveryIndex;
        long neededBatches;
        long neededAmount;
        int maxDepth;
        boolean craftableNow;

        StepAccumulator(R recipe, S outputItem, String outputName, int discoveryIndex, boolean craftableNow) {
            this.recipe = recipe;
            this.outputItem = outputItem;
            this.outputName = outputName;
            this.discoveryIndex = discoveryIndex;
            this.craftableNow = craftableNow;
        }

        CraftingStep<R, S> toStep() {
            return new CraftingStep<>(recipe, outputItem, outputName, neededBatches, neededAmount, maxDepth, craftableNow);
        }
    }

    private static final class MissingAccumulator<S> {
        final S item;
        final String itemName;
        final String machineCategory;
        long amount;

        MissingAccumulator(S item, String itemName, String machineCategory) {
            this.item = item;
            this.itemName = itemName;
            this.machineCategory = machineCategory;
        }
    }

    private record MissingKey<S>(S item, String machineCategory) {
    }
}

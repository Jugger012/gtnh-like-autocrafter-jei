package com.gtnhautocrafter.core;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DependencyPlannerTest {

    @Test
    void satisfiedGoalReturnsEmptyPlanMarkedSatisfied() {
        CraftingNode<String, String> root = new CraftingNode<>(
                "iron_plate", "Iron Plate", "recipe:iron_plate", "Crafting",
                0, 0, false, true, true, List.of()
        );

        CraftingPlan<String, String> plan = DependencyPlanner.plan(root);

        assertTrue(plan.isGoalSatisfied());
        assertTrue(plan.getOrderedSteps().isEmpty());
        assertFalse(plan.hasBlockers());
        assertNull(plan.selectNextCraftableStep());
    }

    @Test
    void linearChainOrderedStrictlyBottomUp() {
        // Ingot -> Rod -> Bolt -> Screw (GregTech classic 3-step hand chain)
        CraftingNode<String, String> ingot = raw("iron_ingot", "Iron Ingot", 0);
        CraftingNode<String, String> rod = supported("iron_rod", "Iron Rod", "r:rod", 2, 2, true, List.of(ingot));
        CraftingNode<String, String> bolt = supported("iron_bolt", "Iron Bolt", "r:bolt", 4, 2, false, List.of(rod));
        CraftingNode<String, String> screw = supported("iron_screw", "Iron Screw", "r:screw", 4, 4, false, List.of(bolt));

        CraftingPlan<String, String> plan = DependencyPlanner.plan(screw);

        assertFalse(plan.isGoalSatisfied());
        assertFalse(plan.hasBlockers());
        assertEquals(List.of("r:rod", "r:bolt", "r:screw"),
                plan.getOrderedSteps().stream().map(CraftingStep::getRecipe).toList());

        CraftingStep<String, String> next = plan.selectNextCraftableStep();
        assertNotNull(next);
        assertEquals("r:rod", next.getRecipe());
        assertEquals(2L, next.getNeededBatches());
    }

    @Test
    void sharedDependencyAcrossMultipleDepthsIsAggregatedAndScheduledFirst() {
        // LV Electric Motor needs:
        //   - 8x Iron Rod directly (depth 1)
        //   - 4x Magnetic Iron Rod (crafting recipe, depth 1) -> needs 4x Iron Rod (depth 2)
        // Iron Rod must appear ONCE with 8 + 4 = 12 batches and BEFORE both Magnetic Iron Rod and LV Electric Motor!
        CraftingNode<String, String> rodDirect = supported("iron_rod", "Iron Rod", "r:iron_rod", 8, 8, true, List.of());
        CraftingNode<String, String> rodForMag = supported("iron_rod", "Iron Rod", "r:iron_rod", 4, 4, true, List.of());
        CraftingNode<String, String> magRod = supported("mag_iron_rod", "Magnetic Iron Rod", "r:mag_rod", 4, 4, false, List.of(rodForMag));
        CraftingNode<String, String> copperWire = supported("copper_wire", "Copper Wire", "r:copper_wire", 16, 16, true, List.of());
        CraftingNode<String, String> motor = supported(
                "lv_motor", "LV Electric Motor", "r:lv_motor", 4, 4, false,
                List.of(rodDirect, magRod, copperWire)
        );

        CraftingPlan<String, String> plan = DependencyPlanner.plan(motor);

        List<String> order = plan.getOrderedSteps().stream().map(CraftingStep::getRecipe).toList();
        assertEquals(4, order.size());
        assertTrue(order.indexOf("r:iron_rod") < order.indexOf("r:mag_rod"),
                "Iron Rod must be crafted before Magnetic Iron Rod");
        assertTrue(order.indexOf("r:iron_rod") < order.indexOf("r:lv_motor"),
                "Iron Rod must be crafted before LV Electric Motor");
        assertTrue(order.indexOf("r:mag_rod") < order.indexOf("r:lv_motor"),
                "Magnetic Iron Rod must be crafted before LV Electric Motor");
        assertTrue(order.indexOf("r:copper_wire") < order.indexOf("r:lv_motor"),
                "Copper Wire must be crafted before LV Electric Motor");

        CraftingStep<String, String> rodStep = plan.getOrderedSteps().stream()
                .filter(s -> s.getRecipe().equals("r:iron_rod"))
                .findFirst()
                .orElseThrow();
        assertEquals(12L, rodStep.getNeededBatches());
        assertEquals(12L, rodStep.getNeededAmount());
        assertEquals(2, rodStep.getMaxDepth());
    }

    @Test
    void machineBlockerReportsCategoryWithoutDuplicatingRawInputsAndAllowsPreparingCraftableChildren() {
        // LV Motor needs:
        //   - Copper Wire (Wiremill - unsupported in crafting table) -> takes Copper Ingot (raw)
        //   - Magnetic Iron Rod (Polarizer - unsupported in crafting table) -> takes Iron Rod (crafting table, craftable!)
        //   - Tin Cable (raw missing)
        CraftingNode<String, String> copperIngot = raw("copper_ingot", "Copper Ingot", 8);
        CraftingNode<String, String> copperWireMachine = new CraftingNode<>(
                "copper_wire", "Copper Wire", "gt:wiremill/copper", "Wiremill",
                16, 8, false, false, false, List.of(copperIngot)
        );

        CraftingNode<String, String> ironRod = supported("iron_rod", "Iron Rod", "r:iron_rod", 4, 4, true, List.of());
        CraftingNode<String, String> magRodMachine = new CraftingNode<>(
                "mag_iron_rod", "Magnetic Iron Rod", "gt:polarizer/iron_rod", "Polarizer",
                4, 4, false, false, false, List.of(ironRod)
        );

        CraftingNode<String, String> tinCableMissing = raw("tin_cable", "1x Tin Cable", 8);
        CraftingNode<String, String> motor = supported(
                "lv_motor", "LV Electric Motor", "r:lv_motor", 4, 4, false,
                List.of(copperWireMachine, magRodMachine, tinCableMissing)
        );

        CraftingPlan<String, String> plan = DependencyPlanner.plan(motor, true);

        assertTrue(plan.hasBlockers());
        // Missing requirements should list Wiremill Copper Wire, Polarizer Mag Iron Rod, and raw Tin Cable,
        // NOT Copper Ingot (since Copper Wire [Wiremill] is already reported as the blocker).
        assertEquals(3, plan.getMissingRequirements().size());
        assertTrue(plan.getMissingRequirements().stream()
                .anyMatch(m -> m.getItem().equals("copper_wire") && "Wiremill".equals(m.getMachineCategory()) && m.getAmount() == 16));
        assertTrue(plan.getMissingRequirements().stream()
                .anyMatch(m -> m.getItem().equals("mag_iron_rod") && "Polarizer".equals(m.getMachineCategory()) && m.getAmount() == 4));
        assertTrue(plan.getMissingRequirements().stream()
                .anyMatch(m -> m.getItem().equals("tin_cable") && !m.isMachineStep() && m.getAmount() == 8));
        assertFalse(plan.getMissingRequirements().stream()
                .anyMatch(m -> m.getItem().equals("copper_ingot")));

        // Partial crafting can still prepare the Iron Rods needed for the Polarizer!
        CraftingStep<String, String> next = plan.selectNextCraftableStep();
        assertNotNull(next);
        assertEquals("r:iron_rod", next.getRecipe());
    }

    @Test
    void craftUnderMachineNodesDisabledSkipsSubStepsUnderMachines() {
        CraftingNode<String, String> ironRod = supported("iron_rod", "Iron Rod", "r:iron_rod", 4, 4, true, List.of());
        CraftingNode<String, String> magRodMachine = new CraftingNode<>(
                "mag_iron_rod", "Magnetic Iron Rod", "gt:polarizer/iron_rod", "Polarizer",
                4, 4, false, false, false, List.of(ironRod)
        );
        CraftingNode<String, String> motor = supported(
                "lv_motor", "LV Electric Motor", "r:lv_motor", 4, 4, false,
                List.of(magRodMachine)
        );

        CraftingPlan<String, String> plan = DependencyPlanner.plan(motor, false);

        assertEquals(List.of("r:lv_motor"),
                plan.getOrderedSteps().stream().map(CraftingStep::getRecipe).toList());
        assertNull(plan.selectNextCraftableStep());
    }

    @Test
    void cycleInRecipeGraphTerminatesSafely() {
        // Artificial cycle: A -> B -> A
        CraftingNode<String, String> aLeaf = new CraftingNode<>(
                "item_a", "Item A", "r:a", "Crafting", 1, 1, false, true, false, List.of()
        );
        CraftingNode<String, String> b = supported("item_b", "Item B", "r:b", 1, 1, false, List.of(aLeaf));
        CraftingNode<String, String> aRoot = supported("item_a", "Item A", "r:a", 1, 1, false, List.of(b));

        CraftingPlan<String, String> plan = DependencyPlanner.plan(aRoot);

        assertFalse(plan.isGoalSatisfied());
        assertEquals(2, plan.getOrderedSteps().size());
        assertTrue(plan.hasBlockers(), "Cyclic leaf should be recorded as missing");
    }

    @Test
    void missingRawMaterialsAreAggregatedAcrossBranches() {
        CraftingNode<String, String> redstone1 = raw("redstone", "Redstone", 4);
        CraftingNode<String, String> redstone2 = raw("redstone", "Redstone", 8);
        CraftingNode<String, String> step1 = supported("part1", "Part 1", "r:p1", 1, 1, false, List.of(redstone1));
        CraftingNode<String, String> step2 = supported("part2", "Part 2", "r:p2", 1, 1, false, List.of(redstone2));
        CraftingNode<String, String> root = supported("goal", "Goal", "r:goal", 1, 1, false, List.of(step1, step2));

        CraftingPlan<String, String> plan = DependencyPlanner.plan(root);

        assertEquals(1, plan.getMissingRequirements().size());
        MissingRequirement<String> req = plan.getMissingRequirements().get(0);
        assertEquals("redstone", req.getItem());
        assertEquals(12L, req.getAmount());
    }

    private static CraftingNode<String, String> raw(String id, String name, long missing) {
        return new CraftingNode<>(id, name, null, null, missing, 0, false, false, false, List.of());
    }

    private static CraftingNode<String, String> supported(
            String id, String name, String recipe, long amount, long batches, boolean craftable,
            List<CraftingNode<String, String>> children) {
        return new CraftingNode<>(id, name, recipe, "Crafting", amount, batches, false, true, craftable, children);
    }
}

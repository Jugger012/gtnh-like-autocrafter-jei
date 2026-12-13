package com.gtnhautocrafter.config;

import net.minecraftforge.common.ForgeConfigSpec;

/**
 * Client-side configuration for IngãoCrafts (JEI Fork for Project Infinity 0.1).
 * Stored at {@code config/gtnhautocrafterjei-client.toml}.
 */
public final class AutoCrafterConfig {

    public static final ForgeConfigSpec CLIENT_SPEC;

    public static final ForgeConfigSpec.IntValue TICK_DELAY_BETWEEN_STEPS;
    public static final ForgeConfigSpec.IntValue SYNC_TIMEOUT_TICKS;
    public static final ForgeConfigSpec.IntValue BULK_CRAFT_AMOUNT;
    public static final ForgeConfigSpec.IntValue MAX_TOTAL_STEPS_PER_JOB;
    public static final ForgeConfigSpec.IntValue MAX_TREE_DEPTH;

    public static final ForgeConfigSpec.BooleanValue ALLOW_PARTIAL_CRAFTING;
    public static final ForgeConfigSpec.BooleanValue CRAFT_UNDER_MACHINE_NODES;
    public static final ForgeConfigSpec.BooleanValue AUTO_EXPAND_CRAFTING_RECIPES;
    public static final ForgeConfigSpec.BooleanValue CLEAR_GRID_ON_FINISH;
    public static final ForgeConfigSpec.BooleanValue RESTORE_LAYOUT_ON_FINISH;

    public static final ForgeConfigSpec.BooleanValue HUD_OVERLAY_ENABLED;
    public static final ForgeConfigSpec.BooleanValue SHOW_HEART_BUTTON_IN_JEI;
    public static final ForgeConfigSpec.BooleanValue ENABLE_RECIPE_NAME_FILTER;
    public static final ForgeConfigSpec.BooleanValue RECIPE_FILTER_CURRENT_TAB_ONLY;
    public static final ForgeConfigSpec.BooleanValue SHOW_MISSING_IN_CHAT;
    public static final ForgeConfigSpec.BooleanValue PLAY_SOUNDS;
    public static final ForgeConfigSpec.BooleanValue SHOW_CRAFTABILITY_TOOLTIP;

    static {
        ForgeConfigSpec.Builder builder = new ForgeConfigSpec.Builder();

        builder.comment("Execution & Network Sync Settings").push("execution");

        TICK_DELAY_BETWEEN_STEPS = builder
                .comment(
                        "Extra client ticks to wait after container inventory sync before executing the next step.",
                        "0 = fastest possible (next tick after sync), 1 = recommended for Project Infinity 0.1 servers, 2-4 = high ping."
                )
                .defineInRange("tickDelayBetweenSteps", 1, 0, 20);

        SYNC_TIMEOUT_TICKS = builder
                .comment("Maximum client ticks to wait for the server to sync inventory changes before considering a step stalled.")
                .defineInRange("syncTimeoutTicks", 20, 5, 100);

        BULK_CRAFT_AMOUNT = builder
                .comment("Target item count when triggering 'Autocraft Bulk / Stack' on a hovered item (default 64 = 1 stack).")
                .defineInRange("bulkCraftAmount", 64, 1, 1024);

        MAX_TOTAL_STEPS_PER_JOB = builder
                .comment("Safety cap on total transfer actions executed in a single autocraft job to prevent runaway loops.")
                .defineInRange("maxTotalStepsPerJob", 512, 16, 4096);

        MAX_TREE_DEPTH = builder
                .comment("Maximum recursive crafting tree depth when expanding sub-recipes in JEI.")
                .defineInRange("maxTreeDepth", 10, 2, 20);

        builder.pop();

        builder.comment("GTNH-Style Behavior & Project Infinity 0.1 Crafting").push("behavior");

        ALLOW_PARTIAL_CRAFTING = builder
                .comment(
                        "If true, autocrafting crafts all craftable intermediate steps even when some raw materials",
                        "or machine-processed intermediates (e.g. Mekanism Infuser, Botania Altar, Blood Altar) are missing.",
                        "If false, autocrafting aborts up-front whenever anything in the tree is missing."
                )
                .define("allowPartialCrafting", true);

        CRAFT_UNDER_MACHINE_NODES = builder
                .comment("When partial crafting is enabled, also prepare crafting-table sub-components required by machine recipes.")
                .define("craftUnderMachineNodes", true);

        AUTO_EXPAND_CRAFTING_RECIPES = builder
                .comment(
                        "Enabled by default for Project Infinity 0.1! Automatically expands unambiguous crafting sub-recipes",
                        "(Vanilla 3x3, Extended Crafting tables, etc.) even before you explicitly heart them in JEI.",
                        "Hearted recipes (Shift + H) always take priority when multiple recipes exist for an item.",
                        "Set to false if you ONLY want hearted recipes to be expanded recursively."
                )
                .define("autoExpandCraftingRecipes", true);

        CLEAR_GRID_ON_FINISH = builder
                .comment("Automatically move leftover tools/crystals/ingredients out of the crafting grid when autocrafting finishes.")
                .define("clearGridOnFinish", true);

        RESTORE_LAYOUT_ON_FINISH = builder
                .comment("GTNH-style inventory restoration: move tools, Master Infusion Crystals, and Philosopher's Stones back to their original pre-craft slots.")
                .define("restoreLayoutOnFinish", true);

        builder.pop();

        builder.comment("HUD, JEI UI & Feedback").push("ui");

        HUD_OVERLAY_ENABLED = builder
                .comment("Show the compact autocrafting progress bar and missing-materials banner overlay.")
                .define("hudOverlayEnabled", true);

        SHOW_HEART_BUTTON_IN_JEI = builder
                .comment("Draw a small clickable heart (♥) indicator next to recipes in JEI's Recipes GUI to set/clear default autocraft recipes.")
                .define("showHeartButtonInJei", true);

        ENABLE_RECIPE_NAME_FILTER = builder
                .comment("Add a GTNH-style recipe search/filter bar to JEI's Recipes GUI to filter recipes by name, input, output, mod, or machine.")
                .define("enableRecipeNameFilter", true);

        RECIPE_FILTER_CURRENT_TAB_ONLY = builder
                .comment("Default scope for the JEI recipe filter: false = filter across all tabs (GTNH default), true = filter only the active category tab.")
                .define("recipeFilterCurrentTabOnly", false);

        SHOW_MISSING_IN_CHAT = builder
                .comment("Also print missing raw ingredients and machine-only steps into client chat when a craft cannot complete.")
                .define("showMissingInChat", false);

        PLAY_SOUNDS = builder
                .comment("Play a subtle UI click sound when an autocraft completes or when hearting a recipe.")
                .define("playSounds", true);

        SHOW_CRAFTABILITY_TOOLTIP = builder
                .comment("Show a live autocraftability status line in item tooltips (✔ Autocraftable or ✘ Missing materials) while a crafting GUI is open.")
                .define("showCraftabilityTooltip", true);

        builder.pop();

        CLIENT_SPEC = builder.build();
    }

    private AutoCrafterConfig() {
    }
}

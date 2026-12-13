# IngãoCrafts (JEI Edition for Project Infinity 0.1)

A **client-side Minecraft 1.20.1 Forge** mod that brings **GTNH NEI-style recursive multi-step inventory autocrafting**, **hearted default recipes**, **exact craft amount selection**, and **live JEI recipe filtering** to **Project Infinity 0.1** (JEI `15.x` + Extended Crafting: Expanded, AE2, Refined Storage, Mekanism, Mystical Agriculture, ProjectE, Blood Magic, and Botania).

Instead of clicking `+` through dozens of nested sub-recipes in JEI to craft Mekanism Induction Cells, AE2 Storage Components, Mystical Agriculture Essences, or Extended Crafting tiers, press **`Shift + C`** once and watch your crafting table / terminal craft the entire dependency chain bottom-up.

---

## Features

- **GTNH-Style `Shift + C` Recursive Autocrafting**
  - Hover **any item** in your inventory, chest, JEI Ingredient List, JEI Bookmarks (`A`), or JEI Recipe GUI (`R` / `U`) and press **`Shift + C`** to recursively craft all missing intermediate steps and the final item bottom-up.
  - **`Ctrl + C`** opens the **Craft Amount Picker** modal — type exact item counts or stack math (`2*64`, `4x16`, `64+32`), click **`±1 / ±10 / ±64`** or **`x1–x64`** presets, adjust with the mouse wheel, and see live material readiness (`Ready`, `Partial`, `Missing`) before starting.
  - **`Alt + C`** (or **`Ctrl + Shift + C`**) autocrafts a bulk stack (default `64` items) of the hovered item.
- **GTNH-Style Hearted Default Recipes (`♥` / `Shift + H`)**
  - Inside JEI's Recipe GUI (`R` / `U`), click the **`♡` / `♥`** badge in the top-right corner of any recipe card — or hover a recipe and press **`Shift + H`** — to set it as your **default autocraft recipe** for that output item (saved persistently to `config/gtnhautocrafterjei-favorites.json`).
  - Unambiguous single-recipe crafting steps expand automatically out of the box (`autoResolveUniqueCraftingRecipes = true` by default for Project Infinity 0.1), while hearted recipes resolve multi-recipe choices (such as Mystical Agriculture essence infusions, ProjectE transmutations, or alternate Extended Crafting tiers).
- **Built for Project Infinity 0.1**
  - **Extended Crafting: Expanded Support**: Works seamlessly with Basic (3×3), Advanced (5×5), Elite (7×7), Ultimate (9×9), and Epic (11×11) Crafting Tables via JEI's `IRecipeTransferHandler` + automatic result-slot extraction.
  - **Reusable Catalyst & Tool Aware**: Properly handles reusable crafting items (`hasCraftingRemainingItem` and damageable tools) — including **Mystical Agriculture Infusion Crystals / Master Infusion Crystal**, **ProjectE Philosopher's Stone**, **Blood Magic Blood Orbs**, **Botania / Immersive / Mekanism tools** — never demanding 64 crystals to craft 64 essences.
  - **Works Across Crafting Containers**: Supports Vanilla Crafting Table, Player 2×2 Inventory Grid, Crafting Station (with linked adjacent chests / Sophisticated Storage barrels), AE2 Crafting Terminal, and Refined Storage Crafting Grid.
  - **Machine-Step Aware**: When a recipe chain requires non-table processing (e.g. Mekanism Metallurgic Infuser, AE2 Inscriber, Extended Crafting Combination, Botania Mana Infusion), already-crafted items in your inventory are used automatically and missing machine outputs are clearly listed with their machine category (`- 4x Infused Alloy [Metallurgic Infuser]`).
- **GTNH Layout Restoration & Grid Cleanup**
  - Automatically clears leftover catalysts and ingredients out of the crafting grid when done.
  - Restores misplaced crystals, Philosopher's Stones, tools, and items back to their original pre-craft inventory/hotbar slots.
- **GTNH-Style JEI Recipe Name Filter (`Shift + F`)**
  - Adds a live search/filter bar directly inside JEI's Recipe GUI (`R` / `U`), letting you instantly filter hundreds of recipes by name.
  - Supports GTNH-style query syntax: `infused alloy` (AND), `redstone | diamond` (OR), `-nugget` (exclude), `"elite control circuit"` (phrase), `>circuit` / `out:circuit` (outputs only), `<osmium` / `in:osmium` (inputs/catalysts only), `@mekanism` (mod ID), and `$infuser` / `cat:infuser` (machine/category).
  - Toggle between filtering **`All`** categories or only the current **`Tab`**, live match count (`8/94`), **`Shift + F`** quick-focus, right-click to clear, and smart **extra-large recipe bounds detection** so 9×9 Ultimate and 11×11 Epic Crafting layouts are never overlapped.
- **100% Client-Side & Multiplayer-Safe**
  - Uses tick-paced container synchronization (`stateId` + slot fingerprint) across JEI's grid transfer and result extraction steps so it works smoothly on both singleplayer and multiplayer Project Infinity 0.1 servers without needing the mod installed on the server.
  - Press **`ESC`** at any time to cancel cleanly without closing your crafting table.

---

## Installation (Project Infinity 0.1)

1. Grab `IngãoCrafts-1.1.0.jar` from [Releases](https://github.com/Jugger012/gtnh-like-autocrafter-jei/releases) (or build from source below).
2. Drop the `.jar` into your **Project Infinity 0.1** instance's `mods/` folder.
   - **Required versions**: Minecraft `1.20.1`, Forge `47.x`, JEI `15.2.0+` (compatible with both JEI `15.20.x` and `15.75+`).
   - **Multiplayer**: Client-side only — no need to install on the server.

---

## How to Use (GTNH Workflow in JEI)

1. **Autocraft Any Item (`Shift + C` / `Ctrl + C` / `Alt + C`)**:
   - Open your Crafting Table, Extended Crafting Table, Crafting Station, AE2/RS Crafting Terminal, or Player Inventory.
   - Hover any item in your inventory, JEI Ingredient List (right panel), JEI Bookmarks (`A` left panel), or an open JEI Recipe (`R`) and press:
     - **`Shift + C`**: Autocraft `+1` batch (including all sub-steps bottom-up).
     - **`Ctrl + C`**: Open the **Select Craft Amount** popup to pick an exact item quantity (supports stack math like `2*64` or `4x16`).
     - **`Alt + C`** (or **`Ctrl + Shift + C`**): Autocraft a bulk stack (`64` items by default).
2. **Heart Default Recipes in JEI (`♥` / `Shift + H`)**:
   - Press `R` on an item with multiple crafting routes (e.g. Essence down/up-crafting, ingots from blocks vs nuggets, or alternate wood/stone recipes).
   - Click the **`♡`** button in the top-right of your preferred recipe card (it turns **`♥`** red) or press **`Shift + H`** while hovering that recipe.
   - Future autocrafts will always expand that output using your hearted recipe!
3. **Filter Recipes in JEI (`Shift + F`)**:
   - Press `R` or `U` on any item to open JEI's Recipe GUI, then click the **`Filter recipes...`** box below the recipe area (or press **`Shift + F`**).
   - Right-click the filter box (or click `×`) to clear.
4. **Cancel Anytime**: Press **`ESC`** during autocrafting to stop immediately.

---

## Keybindings

All keybinds are configurable in **Options → Controls → Key Binds → IngãoCrafts**:

| Action | Default | Description |
|---|---|---|
| Autocraft (Hovered Item / Recipe) | `Shift + C` | Recursively autocrafts 1 batch of the hovered inventory/JEI/bookmark item or JEI recipe |
| Autocraft Select Amount... | `Ctrl + C` | Opens the Craft Amount Picker popup for the hovered item or JEI recipe |
| Autocraft Bulk / Stack | `Alt + C` | Autocrafts bulk stack (`bulkCraftAmount`, default 64) of the hovered item or JEI recipe |
| Toggle Default (Heart) Recipe in JEI | `Shift + H` | Marks/unmarks the hovered JEI recipe as the default autocraft recipe for its output |
| Focus JEI Recipe Filter | `Shift + F` | Focuses the GTNH-style recipe filter bar inside JEI's Recipe GUI |
| Cancel Autocraft | *Unbound* (`ESC` always cancels) | Cancels an in-progress autocraft without closing the GUI |

---

## Configuration

Client config file: `config/gtnhautocrafterjei-client.toml`
Hearted default recipes file: `config/gtnhautocrafterjei-favorites.json`

- `execution.tickDelayBetweenSteps` (default `1`): Extra ticks after server sync between steps (increase to `2–3` on high-ping servers).
- `execution.syncTimeoutTicks` (default `20`): Max ticks to wait for container sync per step.
- `execution.maxBatchPerStep` (default `64`): Max batches per transfer step.
- `execution.bulkCraftAmount` (default `64`): Target item count for bulk craft (`Alt + C`).
- `behavior.allowPartialCrafting` (default `true`): Craft available intermediate steps even if some raw/machine items are missing.
- `behavior.craftUnderMachineNodes` (default `true`): Prepare crafting-table inputs required by missing machine steps.
- `behavior.autoResolveUniqueCraftingRecipes` (default `true`): Automatically expand items that have a single unambiguous craftable recipe even if not explicitly hearted.
- `behavior.clearGridOnFinish` (default `true`): Return leftover catalysts/tools/items from the crafting grid to inventory.
- `behavior.restoreLayoutOnFinish` (default `true`): Snap reusable crystals, Philosopher's Stones, tools, and items back to their pre-craft slots.
- `ui.hudOverlayEnabled` (default `true`): Show progress bar & missing-materials summary HUD.
- `ui.showHeartButtonsInJei` (default `true`): Show clickable `♡` / `♥` default-recipe badges on JEI recipe cards.
- `ui.enableRecipeNameFilter` (default `true`): Show the GTNH-style recipe name filter bar inside JEI's Recipe GUI.
- `ui.recipeFilterCurrentTabOnly` (default `false`): Default filter scope (`false` = All tabs, `true` = Current tab only).
- `ui.showMissingInChat` (default `false`): Also echo missing ingredients to client chat.
- `ui.playSounds` (default `true`): Play UI click sound on completion.

---

## Building

Requires **JDK 17**:

```bash
./gradlew clean build
```

The production Forge 1.20.1 JAR will be written to `build/libs/IngãoCrafts-1.1.0.jar`.

# Changelog

All notable changes to **IngãoCrafts (JEI Edition for Project Infinity 0.1 / Minecraft 1.20.1 Forge)** are documented in this file.

## [1.2.2] - 2026-12-13

### Fixed
- **Full-stack / multi-batch crafting (`Alt + C` & `Ctrl + C`) crafts the entire amount at once instead of 1-by-1**
  - **Vanilla Crafting Table, Player 2×2, Crafting Station & Extended Crafting Tables**: [`AutoCraftManager`](src/main/java/com/gtnhautocrafter/execution/AutoCraftManager.java) now uses JEI's `maxTransfer = true` full-stack grid transfer whenever `> 1` batch is needed (instead of only when `>= 64` batches were needed), measures actual populated grid depth, drains full stacks in a single `QUICK_MOVE`, and extracts exact partial amounts (`Ctrl + C`) without overcrafting before returning leftover ingredients.
  - **Tom's Simple Storage Crafting Terminal**: Dispatches all `QUICK_MOVE` clicks for the requested stack in a single tick (leveraging Tom's server-side auto-refill and full-stack per-tick `craftingCooldown` allowance) instead of re-sending 64 separate `fill` + sync cycles one by one.
  - **AE2 Crafting Terminal & Refined Storage Crafting Grid**: Crafts full stacks in a single `CRAFT_SHIFT` / `QUICK_MOVE` packet and crafts exact partial amounts (`< 1` stack) via `CRAFT_ITEM` / `PICKUP` + stow so multi-batch crafts execute immediately without 1-by-1 loops or overcrafting ([`ExternalStorageBridge`](src/main/java/com/gtnhautocrafter/compat/ExternalStorageBridge.java)).

## [1.2.1] - 2026-12-13

### Fixed
- **Tom's Simple Storage Mod GUI autocrafting fixes (`CraftingTerminalScreen` / `StorageTerminalScreen`)**
  - Fixed autocraft hotkeys (`Shift + C`, `Ctrl + C`, `Alt + C`) being ignored or blocked when Tom's Terminal auto-selects its `PlatformEditBox` search bar, while preserving normal search typing ([`InputHandler`](src/main/java/com/gtnhautocrafter/client/InputHandler.java), [`ExternalStorageBridge`](src/main/java/com/gtnhautocrafter/compat/ExternalStorageBridge.java)).
  - Fixed false "craftable now" checks and premature root-step stalls in Tom's Crafting Terminal caused by Tom's `CraftingTerminalTransferHandler` wrapping missing-ingredient errors in `IRecipeTransferError.Type.COSMETIC` (`allowsTransfer = true`) ([`JeiTreeBuilder`](src/main/java/com/gtnhautocrafter/jei/JeiTreeBuilder.java)).
  - Fixed bulk / multi-batch crafting (`Alt + C` / `Ctrl + C`) under-crafting in Tom's Crafting Terminal: Tom's server `fill` packet ignores `maxTransfer` and only places 1× item per grid slot, so [`AutoCraftManager`](src/main/java/com/gtnhautocrafter/execution/AutoCraftManager.java) now accounts 1 batch per step rather than prematurely counting 64 batches taken.
  - Added full network item reading via `StorageTerminalMenu.itemList` (with `itemListClient` and `getStoredItems()` fallbacks) so items remain visible to the planner even when `noSort` or search filtering is active, routed grid clearing through Tom's network clear packet (`buttonId = 0`) in [`InventoryLayoutManager`](src/main/java/com/gtnhautocrafter/execution/InventoryLayoutManager.java), and added external network hash invalidation to [`CraftabilityTooltipHandler`](src/main/java/com/gtnhautocrafter/client/CraftabilityTooltipHandler.java).

## [1.2.0] - 2026-12-13

### Added
- **Applied Energistics 2 (AE2) & Tom's Simple Storage Mod Integration** (`ExternalStorageBridge`)
  - **AE2 Crafting Terminal / Wireless Crafting Terminal**:
    - Reads live ME Network inventory via `MEStorageMenu.getClientRepo()` so recursive autocrafting, the Craft Amount Picker, and the Hover Craftability Tooltip see all items stored in your ME system (not just your player inventory).
    - Crafts from `CraftingTermSlot` using AE2's `InventoryActionPacket(CRAFT_SHIFT)` instead of vanilla `QUICK_MOVE`.
  - **Tom's Simple Storage Crafting Terminal**:
    - Reads live connected chest/barrel network inventory via `StorageTerminalMenu.itemListClient` so recursive autocrafting, the Craft Amount Picker, and the Hover Craftability Tooltip see all items in your Tom's Storage network.
  - **Sync Tracking**: `ContainerSyncTracker` now hashes external storage network changes so multi-step crafting waits cleanly for network inventory updates.
  - Zero hard dependencies — uses safe reflection so the mod runs cleanly whether or not AE2 or Tom's Simple Storage is installed.

## [1.1.0] - 2026-12-13

### Added
- **Live Hover Craftability Tooltip** (`CraftabilityTooltipHandler`)
  - While any crafting screen (Crafting Table, Player 2×2, AE2 Crafting Terminal, Extended Crafting, etc.) is open, hovering any item in JEI or your inventory shows whether it can be autocrafted right now:
    - Green **`✔ Autocraftable [Shift+C]`** (with total recursive step count for multi-step trees) when all ingredients are available.
    - Compact **`✘ Missing materials (hold Shift)`** hint when ingredients are missing; holding **`Shift`** expands it inline to list the top missing items.
  - Results are cached per `(containerId, menuStateId, item, NBT)` with a short TTL so hovering has zero frame-rate impact.
  - Configurable via `ui.showCraftabilityTooltip` (enabled by default).

## [1.0.1] - 2026-12-12

### Fixed
- **`Shift + C` crafted 2 items instead of 1** (Vanilla Crafting Table, Player 2×2 grid, AE2 Crafting / Wireless Crafting Terminal, hovering JEI sidebar or bookmarks).
  - OS key-repeat events from holding `C` are now ignored, so one key press starts exactly one job, and a running job is no longer restarted by another press (a restart used a stale goal offset and crafted an extra batch).
  - The job now counts root-recipe batches actually taken from the output slot and stops as soon as the requested amount is reached, even if the client inventory has not synced yet.
  - Root steps never request more batches than remain, and `maxTransfer` is never used for a single batch.

## [1.0.0] - 2026-12-06

### Added
- **GTNH-Style Recursive Inventory Autocrafting for JEI (`Shift + C`)**
  - Full JEI `15.x` (`15.20+` and `15.75+`) integration via [`AutoCrafterJeiPlugin`](src/main/java/com/gtnhautocrafter/jei/AutoCrafterJeiPlugin.java) and [`JeiTreeBuilder`](src/main/java/com/gtnhautocrafter/jei/JeiTreeBuilder.java) for **Project Infinity 0.1** (Minecraft `1.20.1` Forge).
  - Bottom-up topological dependency planner ([`DependencyPlanner`](src/main/java/com/gtnhautocrafter/core/DependencyPlanner.java)) with DAG sub-recipe aggregation, cycle protection, and partial crafting support.
  - Works directly when hovering items in **Player Inventory / Crafting Containers**, **JEI Ingredient List**, **JEI Bookmarks (`A`)**, or **JEI Recipe GUI (`R` / `U`)** cards and slots.
  - Bulk/stack autocraft hotkey (**`Alt + C`** / **`Ctrl + Shift + C`**, configurable `bulkCraftAmount`).
- **GTNH-Style Hearted Default Recipes (`♥` / `Shift + H`)**
  - Clickable **`♡` / `♥`** badge rendered on each visible recipe card in JEI's `RecipesGui` plus **`Shift + H`** hotkey to toggle the default autocraft recipe for any output item, persisted in `config/gtnhautocrafterjei-favorites.json` ([`FavoriteRecipeStore`](src/main/java/com/gtnhautocrafter/jei/FavoriteRecipeStore.java)).
  - Smart unambiguous crafting recipe auto-expansion enabled by default (`autoResolveUniqueCraftingRecipes = true`) for Project Infinity 0.1 progression.
- **Craft Amount Picker (`Ctrl + C`)**
  - Compact AE2/GTNH-style modal ([`CraftAmountScreen`](src/main/java/com/gtnhautocrafter/client/CraftAmountScreen.java)) supporting exact item counts, stack math expressions (`2*64`, `4x16`, `64+32`), **`-64 / -10 / -1 / +1 / +10 / +64`** adjust buttons, **`x1 / x8 / x16 / x32 / x64`** presets, mouse wheel adjustments, and live material readiness status (`Ready`, `Partial`, `Missing`).
- **Project Infinity 0.1 Mod Compatibility**
  - Two-phase JEI transfer execution (`IRecipeTransferHandler` grid population + synchronized result-slot `QUICK_MOVE` extraction) supporting Vanilla Crafting Table, Player 2×2 Inventory Grid, **Extended Crafting: Expanded** (3×3 through 9×9 Ultimate & 11×11 Epic Tables), **Crafting Station**, **AE2 Crafting Terminal**, and **Refined Storage Crafting Grid**.
  - Reusable catalyst & tool handling (`hasCraftingRemainingItem` and damageable tools, ignoring durability NBT changes) for **Mystical Agriculture Infusion Crystals**, **ProjectE Philosopher's Stone**, **Blood Magic Blood Orbs**, and modded crafting tools.
  - GTNH-style post-craft grid cleanup and pre-craft inventory/hotbar layout restoration ([`InventoryLayoutManager`](src/main/java/com/gtnhautocrafter/execution/InventoryLayoutManager.java)).
- **GTNH-Style JEI Recipe Name Filter (`Shift + F`)**
  - Live search/filter bar inside JEI's `RecipesGui` ([`RecipeFilterHandler`](src/main/java/com/gtnhautocrafter/client/RecipeFilterHandler.java), [`FilteredJeiLookupState`](src/main/java/com/gtnhautocrafter/jei/FilteredJeiLookupState.java)) supporting multi-word `AND`, `|` `OR`, `-term` negation, `"quoted phrases"`, `>out` / `out:`, `<in` / `in:`, `@mod`, and `$cat` / `cat:` queries, **`All` / `Tab`** scope toggle, and live `matched/total` badge.
  - Extra-large recipe layout check inspecting visible JEI recipe card bounds so oversized 9×9 Ultimate and 11×11 Epic Crafting grids are never overlapped.
- **Client Configuration (`config/gtnhautocrafterjei-client.toml`)**
  - Configurable tick delay, sync timeout, batch cap, bulk count, partial crafting, unique-recipe auto-expansion, layout restoration, HUD overlay, JEI heart badges, and JEI recipe filter defaults.

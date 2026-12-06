package com.gtnhautocrafter.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.settings.KeyConflictContext;
import net.minecraftforge.client.settings.KeyModifier;
import org.lwjgl.glfw.GLFW;

/**
 * Client keybindings for IngãoCrafts (JEI Fork for Project Infinity 0.1).
 */
public final class KeyBindings {

    public static final String CATEGORY = "key.categories.gtnhautocrafterjei";

    /** Default: Shift + C — autocraft hovered item, bookmark, or JEI recipe. */
    public static final KeyMapping AUTOCRAFT = new KeyMapping(
            "key.gtnhautocrafterjei.autocraft",
            KeyConflictContext.GUI,
            KeyModifier.SHIFT,
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_C,
            CATEGORY
    );

    /** Default: Alt + C — autocraft a full stack (configurable bulk amount) of the hovered item/recipe. */
    public static final KeyMapping AUTOCRAFT_BULK = new KeyMapping(
            "key.gtnhautocrafterjei.autocraft_bulk",
            KeyConflictContext.GUI,
            KeyModifier.ALT,
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_C,
            CATEGORY
    );

    /** Default: Ctrl + C — open the Craft Amount Picker popup to choose the exact amount to autocraft. */
    public static final KeyMapping AUTOCRAFT_AMOUNT = new KeyMapping(
            "key.gtnhautocrafterjei.autocraft_amount",
            KeyConflictContext.GUI,
            KeyModifier.CONTROL,
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_C,
            CATEGORY
    );

    /** Default: Shift + H — heart / set a recipe in JEI's Recipes GUI as the default autocraft recipe for its output. */
    public static final KeyMapping FAVORITE_RECIPE = new KeyMapping(
            "key.gtnhautocrafterjei.favorite_recipe",
            KeyConflictContext.GUI,
            KeyModifier.SHIFT,
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_H,
            CATEGORY
    );

    /** Optional dedicated cancel key (Escape always cancels an active autocraft). */
    public static final KeyMapping CANCEL_AUTOCRAFT = new KeyMapping(
            "key.gtnhautocrafterjei.cancel",
            KeyConflictContext.GUI,
            KeyModifier.NONE,
            InputConstants.Type.KEYSYM,
            InputConstants.UNKNOWN.getValue(),
            CATEGORY
    );

    /** Default: Shift + F — focus the recipe name filter bar inside JEI's Recipes GUI. */
    public static final KeyMapping FOCUS_RECIPE_FILTER = new KeyMapping(
            "key.gtnhautocrafterjei.focus_recipe_filter",
            KeyConflictContext.GUI,
            KeyModifier.SHIFT,
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_F,
            CATEGORY
    );

    private KeyBindings() {
    }

    public static void register(RegisterKeyMappingsEvent event) {
        event.register(AUTOCRAFT);
        event.register(AUTOCRAFT_BULK);
        event.register(AUTOCRAFT_AMOUNT);
        event.register(FAVORITE_RECIPE);
        event.register(CANCEL_AUTOCRAFT);
        event.register(FOCUS_RECIPE_FILTER);
    }

    public static boolean matchesKeyPress(KeyMapping mapping, int keyCode, int scanCode) {
        if (mapping.isUnbound()) {
            return false;
        }
        InputConstants.Key input = InputConstants.getKey(keyCode, scanCode);
        return mapping.isActiveAndMatches(input);
    }
}

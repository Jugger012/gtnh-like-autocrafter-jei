package com.gtnhautocrafter.jei;

import com.gtnhautocrafter.GtnhAutoCrafterMod;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.resources.ResourceLocation;

import javax.annotation.Nullable;

/**
 * JEI plugin entrypoint capturing the live {@link IJeiRuntime} instance when JEI finishes loading.
 */
@JeiPlugin
public final class AutoCrafterJeiPlugin implements IModPlugin {

    private static final ResourceLocation PLUGIN_UID =
            new ResourceLocation(GtnhAutoCrafterMod.MOD_ID, "jei_plugin");

    @Nullable
    private static volatile IJeiRuntime runtime;

    @Override
    public ResourceLocation getPluginUid() {
        return PLUGIN_UID;
    }

    @Override
    public void onRuntimeAvailable(IJeiRuntime jeiRuntime) {
        runtime = jeiRuntime;
        FavoriteRecipeStore.getInstance().load();
        GtnhAutoCrafterMod.LOGGER.info("IngãoCrafts JEI runtime connected.");
    }

    @Override
    public void onRuntimeUnavailable() {
        runtime = null;
    }

    @Nullable
    public static IJeiRuntime getRuntime() {
        return runtime;
    }
}

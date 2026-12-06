package com.gtnhautocrafter;

import com.gtnhautocrafter.client.ClientSetup;
import com.gtnhautocrafter.config.AutoCrafterConfig;
import com.mojang.logging.LogUtils;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.fml.IExtensionPoint;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.network.NetworkConstants;
import org.slf4j.Logger;

/**
 * IngãoCrafts (JEI Fork) — GTNH-style recursive inventory autocrafter & JEI recipe name filter
 * for Project Infinity 0.1 (Minecraft 1.20.1 Forge + JEI).
 *
 * <p>100% client-side: connects cleanly to any vanilla or modded Project Infinity 0.1 server
 * without requiring server-side installation.
 */
@Mod(GtnhAutoCrafterMod.MOD_ID)
public final class GtnhAutoCrafterMod {

    public static final String MOD_ID = "gtnhautocrafterjei";
    public static final Logger LOGGER = LogUtils.getLogger();

    public GtnhAutoCrafterMod() {
        ModLoadingContext.get().registerExtensionPoint(
                IExtensionPoint.DisplayTest.class,
                () -> new IExtensionPoint.DisplayTest(
                        () -> NetworkConstants.IGNORESERVERONLY,
                        (remote, isServer) -> true
                )
        );

        ModLoadingContext.get().registerConfig(ModConfig.Type.CLIENT, AutoCrafterConfig.CLIENT_SPEC);

        DistExecutor.safeRunWhenOn(Dist.CLIENT, () -> ClientSetup::init);
    }
}

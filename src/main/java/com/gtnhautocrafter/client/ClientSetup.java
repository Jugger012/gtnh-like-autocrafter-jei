package com.gtnhautocrafter.client;

import com.gtnhautocrafter.execution.AutoCraftManager;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

/**
 * Registers client-only keybindings, input handlers, JEI filter/heart handler, HUD overlay, and tick loop.
 */
public final class ClientSetup {

    private ClientSetup() {
    }

    public static void init() {
        IEventBus modBus = FMLJavaModLoadingContext.get().getModEventBus();
        modBus.addListener(KeyBindings::register);

        MinecraftForge.EVENT_BUS.register(new InputHandler());
        MinecraftForge.EVENT_BUS.register(new RecipeFilterHandler());
        MinecraftForge.EVENT_BUS.register(new AutoCraftHudOverlay());
        MinecraftForge.EVENT_BUS.register(new CraftabilityTooltipHandler());
        MinecraftForge.EVENT_BUS.addListener(ClientSetup::onClientTick);
    }

    private static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.END) {
            InputHandler.tickKeyState();
            AutoCraftManager.getInstance().onClientTick();
        }
    }
}

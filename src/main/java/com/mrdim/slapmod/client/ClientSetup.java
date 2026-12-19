package com.mrdim.slapmod.client;

import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

public final class ClientSetup {
    public static void init(IEventBus modEventBus) {
        modEventBus.addListener(KeyBindings::register);
        modEventBus.addListener(SlapCooldownOverlay::register);
        modEventBus.addListener(SlapFxOverlay::register);
        modEventBus.addListener(ExcaliburOverlay::register);
        modEventBus.addListener(SlimeOverlay::register);
        modEventBus.addListener(ClientSetup::onClientSetup);
        MinecraftForge.EVENT_BUS.register(ClientEvents.class);
        MinecraftForge.EVENT_BUS.register(ExcaliburRenderer.class);
        MinecraftForge.EVENT_BUS.register(SlimeRenderer.class);
    }

    private static void onClientSetup(final FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            if (ModList.get().isLoaded("playeranimator")) {
                PlayerAnimBridge.register();
            }
        });
    }

    private ClientSetup() {}
}

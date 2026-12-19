package com.mrdim.slapmod;

import com.mrdim.slapmod.client.ClientSetup;
import com.mrdim.slapmod.network.NetworkHandler;
import com.mrdim.slapmod.registry.ModSounds;
import com.mrdim.slapmod.server.ChargedSlapManager;
import com.mrdim.slapmod.server.SlapLogic;
import com.mrdim.slapmod.server.SlimeManager;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.damagesource.DamageType;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

@Mod(SlapMod.MOD_ID)
public class SlapMod {
    public static final String MOD_ID = "slapmod";
    public static final int SLAP_COOLDOWN_TICKS = 10; // 0.5 seconds
    public static final int WHIFF_COOLDOWN_TICKS = 8; // 0.4 seconds on air miss

    public static final ResourceKey<DamageType> SLAP_DAMAGE_TYPE =
            ResourceKey.create(Registries.DAMAGE_TYPE, new ResourceLocation(MOD_ID, "slap"));

    public SlapMod() {
        IEventBus modEventBus = FMLJavaModLoadingContext.get().getModEventBus();

        ModSounds.SOUND_EVENTS.register(modEventBus);
        modEventBus.addListener(this::commonSetup);

        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ClientSetup.init(modEventBus));

        MinecraftForge.EVENT_BUS.addListener(this::onPlayerLogout);
        MinecraftForge.EVENT_BUS.addListener(SlapLogic::onServerTick);
        MinecraftForge.EVENT_BUS.addListener(this::onServerStopped);
    }

    private void commonSetup(final FMLCommonSetupEvent event) {
        event.enqueueWork(NetworkHandler::register);
    }

    private void onPlayerLogout(final PlayerEvent.PlayerLoggedOutEvent event) {
        SlapLogic.clearCooldown(event.getEntity().getUUID());
        ChargedSlapManager.onPlayerLogout(event.getEntity().getUUID());
        SlimeManager.onPlayerLogout(event.getEntity().getUUID());
    }

    private void onServerStopped(final ServerStoppedEvent event) {
        SlapLogic.clearAll();
    }
}

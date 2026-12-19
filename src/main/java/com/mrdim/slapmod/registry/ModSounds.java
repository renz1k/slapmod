package com.mrdim.slapmod.registry;

import com.mrdim.slapmod.SlapMod;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public final class ModSounds {
    public static final DeferredRegister<SoundEvent> SOUND_EVENTS =
            DeferredRegister.create(ForgeRegistries.SOUND_EVENTS, SlapMod.MOD_ID);

    public static final RegistryObject<SoundEvent> SLAP = register("slap");
    public static final RegistryObject<SoundEvent> SLAP_CRIT = register("slap_crit");
    public static final RegistryObject<SoundEvent> SLAP_WHIFF = register("slap_whiff");
    public static final RegistryObject<SoundEvent> SLAP_JUMP = register("slap_jump");
    public static final RegistryObject<SoundEvent> SLAP_SPRINT = register("slap_sprint");
    public static final RegistryObject<SoundEvent> SLAP_ULTRA = register("slap_ultra");
    public static final RegistryObject<SoundEvent> EXCALIBUR_ALTER = register("excalibur_alter");
    public static final RegistryObject<SoundEvent> SLIME_ALTER = register("slime_alter");

    private static RegistryObject<SoundEvent> register(String name) {
        ResourceLocation id = new ResourceLocation(SlapMod.MOD_ID, name);
        return SOUND_EVENTS.register(name, () -> SoundEvent.createVariableRangeEvent(id));
    }

    private ModSounds() {}
}

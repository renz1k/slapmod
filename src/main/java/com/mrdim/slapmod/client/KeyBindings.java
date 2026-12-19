package com.mrdim.slapmod.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.settings.KeyConflictContext;
import org.lwjgl.glfw.GLFW;

public final class KeyBindings {
    public static final KeyMapping SLAP_KEY = new KeyMapping(
            "key.slapmod.slap",
            KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_RIGHT_CONTROL,
            "key.categories.slapmod"
    );

    public static void register(RegisterKeyMappingsEvent event) {
        event.register(SLAP_KEY);
    }

    private KeyBindings() {}
}

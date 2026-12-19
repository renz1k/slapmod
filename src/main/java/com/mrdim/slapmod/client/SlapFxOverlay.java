package com.mrdim.slapmod.client;

import net.minecraft.client.Minecraft;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.client.gui.overlay.IGuiOverlay;

public final class SlapFxOverlay {
    private static final IGuiOverlay OVERLAY = (gui, graphics, partialTick, screenWidth, screenHeight) -> {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui || mc.player == null) {
            return;
        }
        SlapFx.renderOverlay(graphics, partialTick, screenWidth, screenHeight);
    };

    public static void register(RegisterGuiOverlaysEvent event) {
        event.registerAboveAll("slap_fx", OVERLAY);
    }

    private SlapFxOverlay() {}
}

package com.mrdim.slapmod.client;

import com.mrdim.slapmod.SlapMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.client.gui.overlay.ForgeGui;
import net.minecraftforge.client.gui.overlay.IGuiOverlay;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;

public final class SlapCooldownOverlay {
    private static final IGuiOverlay OVERLAY = SlapCooldownOverlay::render;

    public static void register(RegisterGuiOverlaysEvent event) {
        event.registerAbove(VanillaGuiOverlay.CROSSHAIR.id(), "slap_cooldown", OVERLAY);
    }

    private static void render(ForgeGui gui, GuiGraphics graphics, float partialTick, int screenWidth, int screenHeight) {
        int ticks = ClientState.getCooldownTicks();
        if (ticks <= 0) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui || mc.player == null || mc.player.isSpectator()) {
            return;
        }

        float progress = Mth.clamp(ticks / (float) SlapMod.SLAP_COOLDOWN_TICKS, 0.0F, 1.0F);
        int barWidth = 22;
        int barHeight = 2;
        int x = screenWidth / 2 - barWidth / 2;
        int y = screenHeight / 2 + 12;

        graphics.fill(x - 1, y - 1, x + barWidth + 1, y + barHeight + 1, 0x88000000);
        int filled = Math.max(1, Math.round(barWidth * (1.0F - progress)));
        graphics.fill(x, y, x + filled, y + barHeight, 0xFFFF6B81);
    }

    private SlapCooldownOverlay() {}
}

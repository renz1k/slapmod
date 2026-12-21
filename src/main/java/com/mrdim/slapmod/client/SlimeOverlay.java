package com.mrdim.slapmod.client;

import com.mojang.math.Axis;
import com.mrdim.slapmod.common.SlimeTimeline;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.client.gui.overlay.IGuiOverlay;

import java.util.Random;

/**
 * Screen-space cinematic overlay for the charged "That Time I Got Reincarnated As A Slime" slap:
 * blue vignette pulses synced to the orb / burst / aim / impact / explosion beats, blue-white
 * flash frames, radial speed lines, drifting ash after 2:18 and letterbox bars with blue trim.
 */
public final class SlimeOverlay {
    private static final IGuiOverlay OVERLAY = (gui, graphics, partialTick, screenWidth, screenHeight) -> {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui || mc.player == null) {
            return;
        }
        render(mc, graphics, partialTick, screenWidth, screenHeight);
    };

    public static void register(RegisterGuiOverlaysEvent event) {
        event.registerAboveAll("slime_fx", OVERLAY);
    }

    private static void render(Minecraft mc, GuiGraphics graphics, float partialTick, int w, int h) {
        float t = SlimeFx.elapsed(partialTick);
        if (t < 0.0F || t > SlimeTimeline.END + 12.0F || !SlimeFx.isLocalAttacker(mc)) {
            // Only the caster gets the full-screen cinematic; others see world VFX only.
            return;
        }

        // 1) Blue edge glows / tints.
        renderVignettes(graphics, t, w, h);

        // 2) Radial anime speed lines aligned with burst / aim / impact / explosion.
        float lineStrength = 0.0F;
        lineStrength = Math.max(lineStrength, window(t, 58.0F, 64.0F, 92.0F, 118.0F) * 0.62F);
        lineStrength = Math.max(lineStrength, window(t, 154.0F, 162.0F, 198.0F, 210.0F) * 0.70F);
        lineStrength = Math.max(lineStrength, window(t, 198.0F, 202.0F, 212.0F, 222.0F) * 0.92F);
        lineStrength = Math.max(lineStrength, window(t, 220.0F, 225.0F, 258.0F, 292.0F) * 1.00F);
        lineStrength = Math.max(lineStrength, window(t, 290.0F, 304.0F, 316.0F, 334.0F) * 0.30F);
        if (lineStrength > 0.02F) {
            renderSpeedLines(graphics, t, w, h, lineStrength);
        }

        // 3) Drifting ash flakes once the mountain of ash rises.
        float ash = window(t, 232.0F, 250.0F, 308.0F, 334.0F);
        if (ash > 0.01F) {
            renderAshDrift(graphics, t, w, h, ash);
        }

        // 4) Flash frames (below letterbox bars).
        renderFlashes(graphics, t, w, h);

        // 5) Cinematic letterbox with neon-blue trim.
        renderLetterbox(graphics, t, w, h);
    }

    private static void renderVignettes(GuiGraphics graphics, float t, int w, int h) {
        float budget = Math.min(w, h);

        // Small orb forms between the hands (2:09).
        float charge = window(t, 34.0F, 48.0F, 60.0F, 70.0F);
        if (charge > 0.01F) {
            edgeGlow(graphics, w, h, 0x3D9BFF, (int) (70.0F * charge), budget * 0.20F);
        }

        // 2:10 huge blue sphere + flash tails.
        float burst = window(t, 58.0F, 64.0F, 130.0F, 142.0F);
        if (burst > 0.01F) {
            float pulse = 0.82F + 0.18F * (float) Math.sin(t * 0.55D);
            float flicker = 0.90F + 0.10F * (float) Math.sin(t * 2.1D + 0.4D);
            edgeGlow(graphics, w, h, 0x2E7BFF, (int) (190.0F * burst * pulse * flicker), budget * 0.42F);
            edgeGlow(graphics, w, h, 0x7FD0FF, (int) (120.0F * burst * pulse), budget * 0.27F);
            edgeGlow(graphics, w, h, 0xFFFFFF, (int) (55.0F * burst * pulse * flicker), budget * 0.15F);
        }

        // Hands start lowering toward the target (2:14).
        float lower = window(t, 138.0F, 144.0F, 158.0F, 166.0F);
        if (lower > 0.01F) {
            edgeGlow(graphics, w, h, 0x2E7BFF, (int) (120.0F * lower), budget * 0.30F);
        }

        // Aimed at the enemy with overflowing energy (2:15-2:17).
        float aim = window(t, 158.0F, 164.0F, 198.0F, 210.0F);
        if (aim > 0.01F) {
            float pulse = 0.82F + 0.18F * (float) Math.sin(t * 0.75D);
            edgeGlow(graphics, w, h, 0x3C8CFF, (int) (185.0F * aim * pulse), budget * 0.40F);
            edgeGlow(graphics, w, h, 0x9FE0FF, (int) (115.0F * aim * pulse), budget * 0.24F);
        }

        // Blue contact stars on the target (2:17).
        float impact = window(t, 198.0F, 201.0F, 218.0F, 224.0F);
        if (impact > 0.01F) {
            float pulse = 0.86F + 0.14F * (float) Math.sin(t * 1.1D);
            edgeGlow(graphics, w, h, 0x8FD8FF, (int) (220.0F * impact * pulse), budget * 0.46F);
            edgeGlow(graphics, w, h, 0xFFFFFF, (int) (95.0F * impact), budget * 0.20F);
        }

        // 2:18 colossal explosion.
        float blast = window(t, 220.0F, 224.0F, 276.0F, 300.0F);
        if (blast > 0.01F) {
            float pulse = 0.80F + 0.20F * (float) Math.sin(t * 0.50D);
            float flicker = 0.88F + 0.12F * (float) Math.sin(t * 2.3D + 0.5D);
            graphics.fill(0, 0, w, h, ((int) (38.0F * blast) << 24) | 0x1E58FF);
            edgeGlow(graphics, w, h, 0x2E7BFF, (int) (235.0F * blast * pulse * flicker), budget * 0.52F);
            edgeGlow(graphics, w, h, 0x7FC8FF, (int) (150.0F * blast * pulse), budget * 0.34F);
            edgeGlow(graphics, w, h, 0xFFFFFF, (int) (80.0F * blast * pulse * flicker), budget * 0.18F);
        }

        // Ash settling over the mountain.
        float ash = window(t, 272.0F, 288.0F, 310.0F, 334.0F);
        if (ash > 0.01F) {
            edgeGlow(graphics, w, h, 0x8A8F99, (int) (70.0F * ash), budget * 0.22F);
        }
    }

    private static void edgeGlow(GuiGraphics graphics, int w, int h, int rgb, int maxAlpha, float thickness) {
        if (maxAlpha <= 1 || thickness < 2.0F) {
            return;
        }
        int steps = 12;
        float band = thickness / steps;
        for (int i = 0; i < steps; i++) {
            float f = 1.0F - i / (float) steps;
            int a = Math.min(255, (int) (maxAlpha * f * f / 2.2F));
            if (a <= 1) {
                continue;
            }
            int inset = Math.round(i * band);
            int next = Math.round((i + 1) * band) + 1;
            int color = (a << 24) | (rgb & 0xFFFFFF);
            graphics.fill(inset, inset, w - inset, Math.min(h / 2, next), color);
            graphics.fill(inset, Math.max(h / 2, h - next), w - inset, h - inset, color);
            graphics.fill(inset, Math.min(h / 2, next), Math.min(w / 2, next), Math.max(h / 2, h - next), color);
            graphics.fill(Math.max(w / 2, w - next), Math.min(h / 2, next), w - inset, Math.max(h / 2, h - next), color);
        }
    }

    private static void renderFlashes(GuiGraphics graphics, float t, int w, int h) {
        flash(graphics, t, w, h, SlimeTimeline.ORB_START, 10.0F, 0x8FDFFF, 0.16F);
        flash(graphics, t, w, h, SlimeTimeline.BURST, 8.0F, 0xDFF4FF, 0.58F);
        flash(graphics, t, w, h, SlimeTimeline.BURST + 0.5F, 24.0F, 0x2E7BFF, 0.30F);
        flash(graphics, t, w, h, SlimeTimeline.AIM, 10.0F, 0xA8E2FF, 0.42F);
        flash(graphics, t, w, h, SlimeTimeline.AIM + 0.5F, 18.0F, 0x2E7BFF, 0.16F);
        flash(graphics, t, w, h, SlimeTimeline.IMPACT, 7.0F, 0xFFFFFF, 0.68F);
        flash(graphics, t, w, h, SlimeTimeline.IMPACT + 0.5F, 18.0F, 0x4FB4FF, 0.34F);
        flash(graphics, t, w, h, SlimeTimeline.EXPLOSION, 7.0F, 0xFFFFFF, 1.00F);
        flash(graphics, t, w, h, SlimeTimeline.EXPLOSION + 0.5F, 15.0F, 0x9FE0FF, 0.82F);
        flash(graphics, t, w, h, SlimeTimeline.EXPLOSION + 2.0F, 28.0F, 0x2E7BFF, 0.52F);
        flash(graphics, t, w, h, SlimeTimeline.EXPLOSION + 8.0F, 40.0F, 0x1E58FF, 0.24F);
    }

    private static void flash(GuiGraphics graphics, float t, int w, int h, float start, float dur, int rgb, float peak) {
        float u = (t - start) / dur;
        if (u < 0.0F || u >= 1.0F) {
            return;
        }
        float rem = 1.0F - u;
        int a = Math.min(255, (int) (255.0F * peak * rem * rem));
        if (a > 1) {
            graphics.fill(0, 0, w, h, (a << 24) | (rgb & 0xFFFFFF));
        }
    }

    private static void renderSpeedLines(GuiGraphics graphics, float t, int w, int h, float strength) {
        int tick = Mth.floor(t);
        Random rnd = new Random(tick * 6151L + 29L);
        int count = 26 + Math.round(20.0F * strength);
        float cx = w * 0.5F;
        float cy = h * 0.5F;
        float maxRadius = (float) Math.sqrt((double) w * w + (double) h * h) * 0.5F;
        int[] palette = {0xFFFFFF, 0xBFE6FF, 0x62B8FF, 0x2E7BFF, 0x9FDFFF, 0xD6F2FF};

        for (int i = 0; i < count; i++) {
            float angle = rnd.nextFloat() * 360.0F;
            float innerFrac = 0.40F + rnd.nextFloat() * 0.22F - 0.07F * strength;
            float outerFrac = 1.12F + rnd.nextFloat() * 0.18F;
            float halfWidth = 1.0F + rnd.nextFloat() * 2.6F * strength;
            float alpha = strength * (0.26F + 0.52F * rnd.nextFloat());
            int rgb = palette[rnd.nextInt(palette.length)];
            int a = Math.min(255, (int) (255.0F * alpha));
            if (a <= 2) {
                continue;
            }
            int r1 = Math.round(innerFrac * maxRadius);
            int r2 = Math.round(outerFrac * maxRadius);
            int color = (a << 24) | rgb;
            graphics.pose().pushPose();
            graphics.pose().translate(cx, cy, 0.0F);
            graphics.pose().mulPose(Axis.ZP.rotationDegrees(angle));
            graphics.fill(r1, Math.round(-halfWidth), r2, Math.round(halfWidth), color);
            if (i % 9 == 0 && strength > 0.55F) {
                int glow = (a / 3) << 24 | rgb;
                graphics.fill(r1, Math.round(-halfWidth * 3.0F), r2, Math.round(halfWidth * 3.0F), glow);
            }
            graphics.pose().popPose();
        }
    }

    private static void renderAshDrift(GuiGraphics graphics, float t, int w, int h, float strength) {
        int tick = Mth.floor(t);
        Random rnd = new Random(4217L + tick * 173L);
        int flakes = 46;
        for (int i = 0; i < flakes; i++) {
            float bx = rnd.nextFloat() * w;
            float by = rnd.nextFloat() * (h + 30.0F);
            float driftX = 10.0F + rnd.nextFloat() * 22.0F;
            float fall = 16.0F + rnd.nextFloat() * 30.0F;
            float px = (bx + t * driftX) % (w + 20.0F) - 10.0F;
            float py = (by + t * fall) % (h + 30.0F) - 10.0F;
            float size = 1.0F + rnd.nextFloat() * 2.2F;
            float twinkle = 0.6F + 0.4F * (float) Math.sin(t * 0.35D + i * 1.7D);
            float alpha = strength * (0.26F + 0.46F * rnd.nextFloat()) * twinkle;
            int a = Math.min(255, (int) (255.0F * alpha));
            if (a <= 2) {
                continue;
            }
            int rgb = i % 8 == 0 ? 0x8FD0FF : (i % 3 == 0 ? 0xB4BAC2 : (i % 3 == 1 ? 0x8E949C : 0x6E747C));
            graphics.fill(Math.round(px), Math.round(py), Math.round(px + size), Math.round(py + size), (a << 24) | rgb);
        }
    }

    private static void renderLetterbox(GuiGraphics graphics, float t, int w, int h) {
        float slideIn = smooth01(t / 14.0F);
        float slideOut = 1.0F - smooth01((t - (SlimeTimeline.END - 18.0F)) / 18.0F);
        int bar = Math.round(h * 0.105F * slideIn * slideOut);
        if (bar > 0) {
            graphics.fill(0, 0, w, bar, 0xF4000000);
            graphics.fill(0, h - bar, w, h, 0xF4000000);
            if (bar > 3) {
                int pulseRgb = blueRgb(0.45F + 0.45F * (float) Math.sin(t * 0.05D));
                int accent = 0xD0000000 | pulseRgb;
                graphics.fill(0, bar, w, bar + 1, accent);
                graphics.fill(0, bar + 1, w, bar + 2, 0x7062C8FF);
                graphics.fill(0, h - bar - 1, w, h - bar, accent);
                graphics.fill(0, h - bar - 2, w, h - bar - 1, 0x7062C8FF);
            }
        }
    }

    private static int blueRgb(float f) {
        f = Mth.clamp(f, 0.0F, 1.0F);
        float r = Mth.lerp(f, 0.16F, 0.72F);
        float g = Mth.lerp(f, 0.42F, 0.92F);
        float b = 1.00F;
        return ((int) (r * 255.0F) << 16) | ((int) (g * 255.0F) << 8) | (int) (b * 255.0F);
    }

    private static float smooth01(float t) {
        float u = Mth.clamp(t, 0.0F, 1.0F);
        return u * u * (3.0F - 2.0F * u);
    }

    private static float window(float t, float inStart, float inEnd, float outStart, float outEnd) {
        float a;
        if (t <= inStart) {
            a = 0.0F;
        } else if (t >= inEnd) {
            a = 1.0F;
        } else {
            a = smooth01((t - inStart) / (inEnd - inStart));
        }
        float b;
        if (t <= outStart) {
            b = 1.0F;
        } else if (t >= outEnd) {
            b = 0.0F;
        } else {
            b = 1.0F - smooth01((t - outStart) / (outEnd - outStart));
        }
        return a * b;
    }

    private SlimeOverlay() {}
}

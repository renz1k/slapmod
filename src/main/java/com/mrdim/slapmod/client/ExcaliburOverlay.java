package com.mrdim.slapmod.client;

import com.mojang.math.Axis;
import com.mrdim.slapmod.common.ChargedVariant;
import com.mrdim.slapmod.common.ExcaliburTimeline;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.client.gui.overlay.IGuiOverlay;

import java.util.Random;

/**
 * Screen-space anime presentation for the charged Excalibur Alter slap:
 * hold-to-charge ring around the crosshair, cinematic letterbox, flash frames, vignette tints,
 * radial speed lines, hand/impact auras, sky-beam afterglow and the closing wind/ember drift.
 */
public final class ExcaliburOverlay {
    private static final IGuiOverlay OVERLAY = (gui, graphics, partialTick, screenWidth, screenHeight) -> {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui || mc.player == null) {
            return;
        }
        render(mc, graphics, partialTick, screenWidth, screenHeight);
    };

    public static void register(RegisterGuiOverlaysEvent event) {
        event.registerAboveAll("excalibur_fx", OVERLAY);
    }

    private static void render(Minecraft mc, GuiGraphics graphics, float partialTick, int w, int h) {
        float t = ExcaliburFx.elapsed(partialTick);
        if (t >= 0.0F) {
            renderCinematic(mc, graphics, t, w, h);
        }
        if (ExcaliburFx.isCharging()) {
            renderChargeRing(mc, graphics, partialTick, w, h);
        }
    }

    // ------------------------------------------------------------------ hold-to-charge ring

    private static void renderChargeRing(Minecraft mc, GuiGraphics graphics, float partialTick, int w, int h) {
        boolean slime = ChargedVariantState.getSelected() == ChargedVariant.SLIME;
        float p = ExcaliburFx.getChargeProgress(partialTick);
        boolean ready = ExcaliburFx.isChargedReady();
        float cx = w * 0.5F;
        float cy = h * 0.5F;
        float pulse = 0.5F + 0.5F * (float) Math.sin((mc.player != null ? mc.player.tickCount : 0) * 0.8F + partialTick);
        float radius = 20.0F + 8.0F * p + (ready ? 2.5F * pulse : 0.0F);
        int segments = 44;
        int filled = Math.round(segments * p);

        for (int i = 0; i < segments; i++) {
            boolean on = i <= filled && p > 0.0F;
            float frac = i / (float) segments;
            graphics.pose().pushPose();
            graphics.pose().translate(cx, cy, 0.0F);
            graphics.pose().mulPose(Axis.ZP.rotationDegrees(360.0F * i / segments - 90.0F));
            if (on) {
                int rgb = chargeRgb(frac, slime);
                int glowAlpha = (int) (70 + 70 * p);
                // Soft outer glow, then bright core bar.
                graphics.fill(Math.round(radius - 5.0F), -3, Math.round(radius + 5.0F), 3, (glowAlpha << 24) | (rgb & 0xFFFFFF));
                int coreAlpha = ready ? (int) (210 + 45 * pulse) : 235;
                int coreRgb = ready ? (slime ? 0xFFF2FF : 0xFFF0FA) : rgb;
                graphics.fill(Math.round(radius - 1.5F), -2, Math.round(radius + 2.5F + p), 2, (coreAlpha << 24) | (coreRgb & 0xFFFFFF));
            } else {
                graphics.fill(Math.round(radius - 1.0F), -1, Math.round(radius + 1.0F), 1, slime ? 0x4A3D8FDF : 0x4A8A4DD0);
            }
            graphics.pose().popPose();
        }

        // Inner faint ring and center crosshair pip.
        graphics.fill(Math.round(cx - 1.0F), Math.round(cy - 1.0F), Math.round(cx + 1.0F), Math.round(cy + 1.0F),
                ready ? (slime ? 0xFFF2FF : 0xFFF0FA) : ((120 + (int) (100 * p)) << 24) | (slime ? 0x8FD4FF : 0xFF8FD0));

        if (p > 0.05F) {
            // Four cardinal ticks that grow as the charge fills.
            int len = Math.round(4.0F + 8.0F * p + (ready ? 3.0F * pulse : 0.0F));
            int tickColor = (int) (120 + 110 * p) << 24 | (ready ? (slime ? 0xFFE8FF : 0xFFE6F6) : chargeRgb(p * 0.9F, slime));
            graphics.fill(Math.round(cx - 1.0F), Math.round(cy - radius - 8.0F - len), Math.round(cx + 1.0F), Math.round(cy - radius - 8.0F), tickColor);
            graphics.fill(Math.round(cx - 1.0F), Math.round(cy + radius + 8.0F), Math.round(cx + 1.0F), Math.round(cy + radius + 8.0F + len), tickColor);
            graphics.fill(Math.round(cx - radius - 8.0F - len), Math.round(cy - 1.0F), Math.round(cx - radius - 8.0F), Math.round(cy + 1.0F), tickColor);
            graphics.fill(Math.round(cx + radius + 8.0F), Math.round(cy - 1.0F), Math.round(cx + radius + 8.0F + len), Math.round(cy + 1.0F), tickColor);
        }

        if (ready) {
            // Four-point charge star rotating slowly around the reticle.
            float spin = (mc.player != null ? mc.player.tickCount : 0) * 3.0F + partialTick * 3.0F;
            int starColor = (int) (160 + 80 * pulse) << 24 | (slime ? 0xC8F2FF : 0xFFE0F4);
            for (int k = 0; k < 4; k++) {
                graphics.pose().pushPose();
                graphics.pose().translate(cx, cy, 0.0F);
                graphics.pose().mulPose(Axis.ZP.rotationDegrees(spin + k * 90.0F + 45.0F));
                int rIn = Math.round(radius + 10.0F);
                int rOut = Math.round(radius + 24.0F + 7.0F * pulse);
                graphics.fill(rIn, -1, rOut, 1, starColor);
                graphics.fill(rOut - 7, -2, rOut - 4, 2, starColor);
                graphics.pose().popPose();
            }
        }
    }

    private static int chargeRgb(float f, boolean slime) {
        f = Mth.clamp(f, 0.0F, 1.0F);
        float r, g, b;
        if (slime) {
            // Slime variant: deep blue -> cyan -> white-hot blue.
            if (f < 0.55F) {
                float u = f / 0.55F;
                r = Mth.lerp(u, 0.16F, 0.18F);
                g = Mth.lerp(u, 0.40F, 0.78F);
                b = Mth.lerp(u, 0.94F, 1.00F);
            } else {
                float u = (f - 0.55F) / 0.45F;
                r = Mth.lerp(u, 0.18F, 0.86F);
                g = Mth.lerp(u, 0.78F, 0.97F);
                b = 1.00F;
            }
        } else if (f < 0.55F) {
            // Excalibur Morgan (Fate): blackened crimson -> blood red -> burning rose.
            float u = f / 0.55F;
            r = Mth.lerp(u, 0.34F, 1.00F);
            g = Mth.lerp(u, 0.02F, 0.06F);
            b = Mth.lerp(u, 0.08F, 0.18F);
        } else {
            float u = (f - 0.55F) / 0.45F;
            r = 1.00F;
            g = Mth.lerp(u, 0.06F, 0.72F);
            b = Mth.lerp(u, 0.18F, 0.82F);
        }
        return ((int) (r * 255.0F) << 16) | ((int) (g * 255.0F) << 8) | (int) (b * 255.0F);
    }

    // ------------------------------------------------------------------ cinematic overlay

    private static void renderCinematic(Minecraft mc, GuiGraphics graphics, float t, int w, int h) {
        if (t < 0.0F || t > ExcaliburTimeline.END + 12) {
            return;
        }
        boolean localAttacker = ExcaliburFx.isLocalAttacker(mc);
        if (!localAttacker) {
            // Screen-space cinematic belongs strictly to the caster; others keep their HUD/view.
            return;
        }

        // 1) Edge glows / tint layers.
        renderVignettes(graphics, t, w, h);

        // 2) Radial anime speed lines (behind flashes and letterbox).
        float lineStrength = 0.0F;
        lineStrength = Math.max(lineStrength, window(t, 96.0F, 100.0F, 108.0F, 126.0F) * 0.78F);   // 1:20 burst
        lineStrength = Math.max(lineStrength, window(t, 138.0F, 146.0F, 176.0F, 186.0F) * 0.86F); // swing
        lineStrength = Math.max(lineStrength, window(t, 240.0F, 252.0F, 430.0F, 450.0F) * 0.95F); // flight
        lineStrength = Math.max(lineStrength, window(t, 476.0F, 484.0F, 494.0F, 518.0F) * 1.00F); // beam strike
        lineStrength = Math.max(lineStrength, window(t, 498.0F, 514.0F, 662.0F, 690.0F) * 0.34F); // beam sustain crackle
        lineStrength = Math.max(lineStrength, window(t, 696.0F, 702.0F, 714.0F, 734.0F) * 0.52F); // beam dispersal
        if (lineStrength > 0.02F) {
            renderSpeedLines(graphics, t, w, h, lineStrength);
        }

        // 3) Screen-space auras around the hand and at contact.
        renderScreenAuras(graphics, mc, t, w, h, localAttacker);

        // 4) Wind lines and drifting embers after the beam (1:50 onward, plus light tail-in before).
        float wind = window(t, 700.0F, 714.0F, 762.0F, 780.0F);
        if (wind > 0.01F) {
            renderWind(graphics, t, w, h, wind);
        }

        // 4b) Crimson storm arcs lashing in from the screen border at impact and during the beam.
        float storm = Math.max(window(t, 438.0F, 444.0F, 464.0F, 486.0F) * 0.85F,
                window(t, 478.0F, 488.0F, 694.0F, 718.0F));
        if (storm > 0.03F) {
            renderStormBolts(graphics, t, w, h, storm);
        }

        // 5) Flash frames on top of effects, below letterbox bars.
        renderFlashes(graphics, t, w, h);

        // 6) Letterbox bars with neon trim.
        float slideIn = smooth01(t / 16.0F);
        float slideOut = 1.0F - smooth01((t - (ExcaliburTimeline.END - 20.0F)) / 20.0F);
        int bar = Math.round(h * 0.105F * slideIn * slideOut);
        if (bar > 0) {
            graphics.fill(0, 0, w, bar, 0xF4000000);
            graphics.fill(0, h - bar, w, h, 0xF4000000);
            if (bar > 3) {
                int pulseRgb = chargeRgb(0.45F + 0.45F * (float) Math.sin(t * 0.05D), false);
                int accent = 0xD0000000 | pulseRgb;
                graphics.fill(0, bar, w, bar + 1, accent);
                graphics.fill(0, bar + 1, w, bar + 2, 0x70FF3D7A);
                graphics.fill(0, h - bar - 1, w, h - bar, accent);
                graphics.fill(0, h - bar - 2, w, h - bar - 1, 0x70FF3D7A);
            }
        }
    }

    private static void renderVignettes(GuiGraphics graphics, float t, int w, int h) {
        float budget = Math.min(w, h);

        float weakAura = window(t, 58.0F, 88.0F, 100.0F, 120.0F);
        if (weakAura > 0.01F) {
            edgeGlow(graphics, w, h, 0xB4102E, (int) (55.0F * weakAura), budget * 0.20F);
        }

        float slow = window(t, 176.0F, 185.0F, 232.0F, 248.0F);
        if (slow > 0.01F) {
            // Darkened slow-motion frame with a blood-crimson rim and black shadows.
            int dark = (int) (72.0F * slow);
            graphics.fill(0, 0, w, h, (dark << 24));
            edgeGlow(graphics, w, h, 0xE01028, (int) (175.0F * slow), budget * 0.42F);
            edgeGlow(graphics, w, h, 0x6A081C, (int) (105.0F * slow), budget * 0.28F);
        }

        float flight = window(t, 238.0F, 252.0F, 446.0F, 470.0F);
        if (flight > 0.01F) {
            edgeGlow(graphics, w, h, 0xE01830, (int) (130.0F * flight), budget * 0.30F);
        }

        float land = window(t, 436.0F, 446.0F, 470.0F, 486.0F);
        if (land > 0.01F) {
            edgeGlow(graphics, w, h, 0xE82020, (int) (235.0F * land), budget * 0.48F);
            edgeGlow(graphics, w, h, 0xFFFFFF, (int) (95.0F * land), budget * 0.20F);
        }

        float beam = window(t, 478.0F, 488.0F, 696.0F, 718.0F);
        if (beam > 0.01F) {
            float pulse = 0.80F + 0.20F * (float) Math.sin(t * 0.55D);
            float flicker = 0.90F + 0.10F * (float) Math.sin(t * 2.3D + 0.6D);
            // Dark storm veil, blood-crimson rim, rose highlight and a thin white-hot pulse.
            graphics.fill(0, 0, w, h, ((int) (30.0F * beam) << 24) | 0x8A0618);
            edgeGlow(graphics, w, h, 0xC4102A, (int) (200.0F * beam * pulse * flicker), budget * 0.44F);
            edgeGlow(graphics, w, h, 0xFF2038, (int) (165.0F * beam * pulse), budget * 0.28F);
            edgeGlow(graphics, w, h, 0xFF90A4, (int) (80.0F * beam * pulse * flicker), budget * 0.15F);
        }

        float tail = window(t, 700.0F, 706.0F, 760.0F, 780.0F);
        if (tail > 0.01F) {
            edgeGlow(graphics, w, h, 0x8A1426, (int) (80.0F * tail), budget * 0.24F);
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
        flash(graphics, t, w, h, ExcaliburTimeline.BURST, 14.0F, 0xFFD2DC, 0.42F);
        flash(graphics, t, w, h, ExcaliburTimeline.BURST + 1.0F, 16.0F, 0xE01830, 0.28F);
        flash(graphics, t, w, h, ExcaliburTimeline.SWING_START, 6.0F, 0xFFFFFF, 0.16F);
        flash(graphics, t, w, h, ExcaliburTimeline.CONTACT, 9.0F, 0xFFFFFF, 0.90F);
        flash(graphics, t, w, h, ExcaliburTimeline.CONTACT + 2.0F, 26.0F, 0xFF1634, 0.48F);
        flash(graphics, t, w, h, ExcaliburTimeline.LAUNCH, 10.0F, 0xFFD0D8, 0.58F);
        flash(graphics, t, w, h, ExcaliburTimeline.LAUNCH + 2.0F, 22.0F, 0xD81028, 0.30F);
        flash(graphics, t, w, h, ExcaliburTimeline.LAND, 7.0F, 0xFFFFFF, 0.95F);
        flash(graphics, t, w, h, ExcaliburTimeline.LAND + 2.0F, 28.0F, 0xFF1A28, 0.60F);
        flash(graphics, t, w, h, ExcaliburTimeline.BEAM_START, 6.0F, 0xFFFFFF, 1.00F);
        flash(graphics, t, w, h, ExcaliburTimeline.BEAM_START + 1.0F, 18.0F, 0xFF2038, 0.86F);
        flash(graphics, t, w, h, ExcaliburTimeline.BEAM_START + 4.0F, 42.0F, 0xC8102A, 0.52F);
        flash(graphics, t, w, h, ExcaliburTimeline.BEAM_START + 8.0F, 24.0F, 0xFFD8E0, 0.52F);
        flash(graphics, t, w, h, ExcaliburTimeline.BEAM_END, 12.0F, 0xE03050, 0.34F);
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
        Random rnd = new Random(tick * 7919L + 17L);
        int count = 28 + Math.round(18.0F * strength);
        float cx = w * 0.5F;
        float cy = h * 0.5F;
        float maxRadius = (float) Math.sqrt((double) w * w + (double) h * h) * 0.5F;
        int[] palette = {0xFFFFFF, 0xFF6A7E, 0xE0142C, 0xFFC2CC, 0x8A0C24, 0xD020FF};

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

    // ------------------------------------------------------------------ screen auras

    private static void renderScreenAuras(GuiGraphics graphics, Minecraft mc, float t, int w, int h, boolean localAttacker) {
        float budget = Math.min(w, h);

        // Contact eruption centered on screen for everyone.
        float contact = window(t, 176.0F, 182.0F, 234.0F, 252.0F);
        if (contact > 0.01F) {
            float pulse = 0.90F + 0.10F * (float) Math.sin(t * 0.9D);
            drawDiamondAura(graphics, w * 0.5F, h * 0.52F, budget * 0.24F * pulse, contact * 0.82F, t, true);
        }

        // Hand aura follows the local attacker's swing pose and then bursts at the center.
        if (localAttacker && t >= 56.0F && t < 274.0F) {
            float early = smooth01((t - 58.0F) / 46.0F) * 0.30F;
            float post;
            if (t < 100.0F) {
                post = 0.0F;
            } else if (t < 112.0F) {
                post = 0.55F + 0.25F * smooth01((t - 100.0F) / 8.0F);
            } else if (t < 140.0F) {
                post = 0.82F + 0.06F * (float) Math.sin(t * 0.4D);
            } else if (t < 180.0F) {
                post = 0.86F + 0.14F * ((t - 140.0F) / 40.0F);
            } else if (t < 240.0F) {
                post = 1.00F + 0.10F * (float) Math.sin(t * 0.5D);
            } else {
                post = 1.10F * (1.0F - smooth01((t - 240.0F) / 30.0F));
            }
            float intensity = Math.max(early, post);
            if (intensity > 0.01F) {
                float sx = w * 0.68F;
                float sy = h * 0.72F;
                if (t >= 140.0F) {
                    float u = Mth.clamp((t - 140.0F) / 40.0F, 0.0F, 1.0F);
                    float e = u * u * (3.0F - 2.0F * u);
                    sx = Mth.lerp(e, sx, w * 0.5F);
                    sy = Mth.lerp(e, sy, h * 0.52F);
                }
                float jx = (float) Math.sin(t * 1.9D) * intensity * 3.0F;
                float jy = (float) Math.cos(t * 2.3D) * intensity * 2.5F;
                float size = budget * (0.15F + 0.14F * intensity) * (1.0F + 0.05F * (float) Math.sin(t * 0.35D));
                drawDiamondAura(graphics, sx + jx, sy + jy, size, intensity * 0.88F, t, false);
            }
        }
    }

    private static void drawDiamondAura(GuiGraphics graphics, float x, float y, float size, float intensity, float t, boolean hot) {
        if (size < 4.0F || intensity <= 0.005F) {
            return;
        }
        // Outer glow lobes.
        int layers = 7;
        for (int i = 0; i < layers; i++) {
            float f = i / (float) (layers - 1);
            float half = size * (1.0F - 0.115F * i);
            float rot = 45.0F + 9.0F * (float) Math.sin(t * 0.12D + i * 0.7D) + (i % 2 == 0 ? 0.0F : 14.0F);
            float r, g, b;
            if (hot) {
                r = 1.0F;
                g = Mth.lerp(f, 0.10F, 0.84F);
                b = Mth.lerp(f, 0.18F, 0.90F);
            } else {
                // Blackened crimson core -> blood red -> rose-white edge.
                r = Mth.lerp(f, 0.42F, 1.0F);
                g = Mth.lerp(f, 0.02F, 0.16F);
                b = Mth.lerp(f, 0.06F, 0.24F);
            }
            int alpha = Math.min(170, (int) (255.0F * intensity * (0.022F + 0.050F * f)));
            if (alpha <= 1) {
                continue;
            }
            int color = (alpha << 24) | ((int) (r * 255.0F) << 16) | ((int) (g * 255.0F) << 8) | (int) (b * 255.0F);
            graphics.pose().pushPose();
            graphics.pose().translate(x, y, 0.0F);
            graphics.pose().mulPose(Axis.ZP.rotationDegrees(rot));
            graphics.fill(Math.round(-half), Math.round(-half), Math.round(half), Math.round(half), color);
            graphics.pose().popPose();
        }

        // Rotating energy rays when the aura is strong (after the 1:20 burst / at contact).
        if (intensity > 0.62F) {
            float rayStrength = Mth.clamp((intensity - 0.62F) / 0.38F, 0.0F, 1.0F);
            int rays = 8;
            for (int k = 0; k < rays; k++) {
                float angle = t * 2.4F + k * (360.0F / rays);
                float len = size * (0.72F + 0.28F * (float) Math.sin(t * 0.31D + k * 1.7D));
                float half = 1.5F + 2.0F * rayStrength;
                int a = Math.min(150, (int) (150.0F * rayStrength * (0.55F + 0.35F * (float) Math.sin(t * 0.5D + k))));
                if (a <= 2) {
                    continue;
                }
                int color = (a << 24) | (hot ? 0xFFD0DC : (k % 2 == 0 ? 0xFF1830 : 0xC8102A));
                graphics.pose().pushPose();
                graphics.pose().translate(x, y, 0.0F);
                graphics.pose().mulPose(Axis.ZP.rotationDegrees(angle));
                graphics.fill(Math.round(size * 0.42F), Math.round(-half), Math.round(size * 0.42F + len), Math.round(half), color);
                graphics.pose().popPose();
            }
        }

        // Small orbiting spark diamonds.
        int sparks = 6;
        for (int k = 0; k < sparks; k++) {
            double ang = t * 0.11D + k * (Math.PI * 2.0D / sparks);
            float radius = size * (1.08F + 0.14F * (float) Math.sin(t * 0.23D + k));
            float px = x + (float) Math.cos(ang) * radius;
            float py = y + (float) Math.sin(ang) * radius * 0.72F;
            float half = 2.0F + 2.5F * intensity;
            int a = Math.min(220, (int) (220.0F * intensity));
            int color = (a << 24) | (k % 2 == 0 ? 0xFFC8D2 : 0xE02848);
            graphics.pose().pushPose();
            graphics.pose().translate(px, py, 0.0F);
            graphics.pose().mulPose(Axis.ZP.rotationDegrees(45.0F + (float) Math.toDegrees(ang)));
            graphics.fill(Math.round(-half), Math.round(-half), Math.round(half), Math.round(half), color);
            graphics.pose().popPose();
        }
    }

    // ------------------------------------------------------------------ closing wind / dust

    private static void renderWind(GuiGraphics graphics, float t, int w, int h, float strength) {
        int tick = Mth.floor(t);
        Random rnd = new Random(9871L + tick * 131L);
        int[] streakPalette = {0xFFE0C0, 0xFF6A8A, 0xC090FF, 0xFFFFFF, 0xFFB07A};

        int streaks = 26;
        for (int i = 0; i < streaks; i++) {
            float y = rnd.nextFloat() * h;
            float speed = 18.0F + rnd.nextFloat() * 34.0F;
            float len = 40.0F + rnd.nextFloat() * 130.0F;
            float x = ((rnd.nextFloat() * (w + 240.0F) + t * speed) % (w + 240.0F)) - 120.0F;
            float alpha = strength * (0.08F + 0.22F * rnd.nextFloat());
            int a = Math.min(255, (int) (255.0F * alpha));
            if (a <= 2) {
                continue;
            }
            int rgb = streakPalette[rnd.nextInt(streakPalette.length)];
            int half = rnd.nextFloat() < 0.3F ? 2 : 1;
            graphics.fill(Math.round(x), Math.round(y), Math.round(x + len), Math.round(y + half), (a << 24) | rgb);
        }

        int embers = 34;
        for (int i = 0; i < embers; i++) {
            float bx = rnd.nextFloat() * w;
            float by = rnd.nextFloat() * (h + 30.0F);
            float driftX = 8.0F + rnd.nextFloat() * 16.0F;
            float rise = 8.0F + rnd.nextFloat() * 16.0F;
            float px = (bx + t * driftX) % w;
            float py = h + 10.0F - ((by + t * rise) % (h + 20.0F));
            float size = 1.0F + rnd.nextFloat() * 2.4F;
            float twinkle = 0.6F + 0.4F * (float) Math.sin(t * 0.4D + i * 1.9D);
            float alpha = strength * (0.28F + 0.5F * rnd.nextFloat()) * twinkle;
            int a = Math.min(255, (int) (255.0F * alpha));
            if (a <= 2) {
                continue;
            }
            int rgb = i % 3 == 0 ? 0xFFD0A0 : (i % 3 == 1 ? 0xFF6A8A : 0xFF9A5E);
            graphics.fill(Math.round(px), Math.round(py), Math.round(px + size), Math.round(py + size), (a << 24) | rgb);
        }
    }

    // ------------------------------------------------------------------ crimson storm arcs

    private static void renderStormBolts(GuiGraphics graphics, float t, int w, int h, float strength) {
        int tick = Mth.floor(t * 0.5F);
        Random rnd = new Random(tick * 6151L + 29L);
        int bolts = 6 + Math.round(3.0F * strength);
        float scale = Math.min(w, h);
        for (int b = 0; b < bolts; b++) {
            int edge = rnd.nextInt(4);
            float sx;
            float sy;
            if (edge == 0) {
                sx = rnd.nextFloat() * w;
                sy = 0.0F;
            } else if (edge == 1) {
                sx = w;
                sy = rnd.nextFloat() * h;
            } else if (edge == 2) {
                sx = rnd.nextFloat() * w;
                sy = h;
            } else {
                sx = 0.0F;
                sy = rnd.nextFloat() * h;
            }
            float targetX = w * (0.25F + 0.5F * rnd.nextFloat());
            float targetY = h * (0.25F + 0.5F * rnd.nextFloat());
            float reach = 0.35F + 0.5F * rnd.nextFloat();
            float ex = Mth.lerp(reach, sx, targetX);
            float ey = Mth.lerp(reach, sy, targetY);
            int segments = 5 + rnd.nextInt(3);
            float px = sx;
            float py = sy;
            int rgb = (b & 1) == 0 ? 0xFF2438 : (b % 3 == 0 ? 0xFF8A9C : 0xC4102A);
            float alpha = strength * (0.35F + 0.45F * rnd.nextFloat());
            int coreAlpha = Math.min(220, (int) (alpha * 255.0F));
            for (int s = 1; s <= segments; s++) {
                float q = s / (float) segments;
                float nx = Mth.lerp(q, sx, ex) + (rnd.nextFloat() - 0.5F) * scale * 0.07F;
                float ny = Mth.lerp(q, sy, ey) + (rnd.nextFloat() - 0.5F) * scale * 0.07F;
                float dx = nx - px;
                float dy = ny - py;
                float len = (float) Math.sqrt(dx * dx + dy * dy);
                if (len > 1.0F) {
                    float thick = 1.0F + 2.6F * strength * (1.0F - q * 0.6F);
                    graphics.pose().pushPose();
                    graphics.pose().translate(px, py, 0.0F);
                    graphics.pose().mulPose(Axis.ZP.rotationDegrees((float) Math.toDegrees(Math.atan2(dy, dx))));
                    graphics.fill(0, Math.round(-thick * 1.7F), Math.round(len), Math.round(thick * 1.7F),
                            ((coreAlpha / 3) << 24) | rgb);
                    graphics.fill(0, Math.round(-thick * 0.5F), Math.round(len), Math.round(thick * 0.5F),
                            (coreAlpha << 24) | rgb);
                    graphics.pose().popPose();
                }
                px = nx;
                py = ny;
            }
        }
    }

    // ------------------------------------------------------------------ helpers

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

    private ExcaliburOverlay() {}
}

package com.mrdim.slapmod.client;

import com.mojang.math.Axis;
import com.mrdim.slapmod.common.SlapStyle;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import java.util.Random;

/**
 * Client-side cinematic feedback for landed slaps, all client-local:
 * <ul>
 *     <li>camera focus that eases onto the target's butt at contact tick, holds, then eases back;</li>
 *     <li>impact burst ring at the crosshair (where the butt is locked);</li>
 *     <li>camera shake, FOV punch-in, screen flash, anime speed lines and letterbox.</li>
 * </ul>
 */
public final class SlapFx {
    private static final int MAX_LINES = 48;
    private static final int PALETTE_PINK = 0xFF6FA8;
    private static final int PALETTE_CYAN = 0x7DF9FF;
    private static final int PALETTE_GOLD = 0xFFE45E;

    private static int shakeTicks;
    private static int shakeTotal;
    private static float shakeIntensity;

    private static int flashTicks;
    private static int flashTotal;
    private static float flashMaxAlpha;
    private static int flashRgb;

    private static int linesTicks;
    private static int linesTotal;
    private static int lineCount;
    private static final float[] LINE_ANGLES = new float[MAX_LINES];
    private static final float[] LINE_INNER = new float[MAX_LINES];
    private static final float[] LINE_OUTER = new float[MAX_LINES];
    private static final float[] LINE_WIDTH = new float[MAX_LINES];
    private static final float[] LINE_OPACITY = new float[MAX_LINES];
    private static final int[] LINE_RGB = new int[MAX_LINES];

    private static int fovTicks;
    private static int fovTotal;
    private static float fovPunch;

    private static int letterboxTicks;
    private static int letterboxTotal;

    // Camera focus ("lock onto the butt") state
    private static int focusTicks;
    private static int focusTotal;
    private static int focusRampIn;
    private static int focusHold;
    private static int focusOut;
    private static int focusTargetId = -1;
    private static Vec3 focusPoint;

    // Crosshair impact burst state
    private static int impactTicks;
    private static int impactTotal;
    private static int impactSegments;
    private static int impactPrimary;
    private static int impactAccent;
    private static float impactMaxRadius;
    private static float impactRotation;
    private static boolean impactStar;

    // Hit feedback (flash/shake/lines/FOV/ring) starts exactly on the hand contact tick
    private static int pendingTicks;
    private static SlapStyle pendingStyle = SlapStyle.NORMAL;
    private static boolean pendingRear;

    public static void trigger(SlapStyle style, boolean rearHit, boolean hit,
                               int targetEntityId, double impactX, double impactY, double impactZ) {
        if (!hit) {
            return;
        }

        // Camera focus starts immediately and eases onto the butt by the contact tick (3).
        focusTargetId = targetEntityId;
        focusPoint = new Vec3(impactX, impactY, impactZ);
        focusRampIn = Math.max(1, style.getContactTick());
        focusHold = style.getFocusHoldTicks();
        focusOut = style.getFocusOutTicks();
        focusTotal = focusRampIn + focusHold + focusOut;
        focusTicks = focusTotal;

        // Impact feedback (shake, flash, lines, burst) is armed to start at contact.
        pendingStyle = style;
        pendingRear = rearHit;
        pendingTicks = Math.max(1, style.getContactTick());
    }

    private static void startHitFx(SlapStyle style, boolean rearHit) {
        Random rnd = new Random();
        switch (style) {
            case NORMAL -> {
                triggerShake(4, rearHit ? 0.9F : 0.7F);
                triggerImpact(6, 14, 0xFFFFFFFF, 0xFFFF8FA8, 34.0F, false, rnd);
            }
            case JUMP -> {
                triggerShake(7, 1.7F);
                triggerFlash(3, 0.10F, 0xFFFFFF);
                triggerSpeedLines(8, 12, 0.24F, 1.2F, 2.8F, 0xFFFFFF, 0xFFFFD27A, rnd);
                triggerFov(7, 0.04F);
                triggerImpact(7, 16, 0xFFFFFFFF, 0xFFFFC46B, 44.0F, false, rnd);
            }
            case SPRINT -> {
                triggerShake(11, 2.8F);
                triggerFlash(5, 0.18F, 0xFFF0F5);
                triggerSpeedLines(11, 20, 0.30F, 1.4F, 3.6F, 0xFFFFFF, 0xFFFF7AA8, rnd);
                triggerFov(11, 0.07F);
                triggerImpact(10, 22, 0xFFFFFFFF, 0xFFFF5E93, 58.0F, false, rnd);
            }
            default -> {
                int[] palette = {PALETTE_PINK, PALETTE_CYAN, PALETTE_GOLD};
                int flashRgb = palette[rnd.nextInt(palette.length)];
                int accent = palette[rnd.nextInt(palette.length)];
                int accent2 = palette[rnd.nextInt(palette.length)];
                triggerShake(20, 5.4F);
                triggerFlash(12, 0.50F, flashRgb);
                triggerSpeedLines(24, 40, 0.34F, 1.4F, 6.0F, 0xFFFFFF, accent, rnd);
                triggerFov(26, 0.18F);
                triggerLetterbox(34);
                triggerImpact(16, 28, 0xFFFFFFFF, accent2, 92.0F, true, rnd);
            }
        }
    }

    private static void triggerShake(int ticks, float intensity) {
        shakeTotal = ticks;
        shakeTicks = ticks;
        shakeIntensity = intensity;
    }

    private static void triggerFlash(int ticks, float maxAlpha, int rgb) {
        flashTotal = ticks;
        flashTicks = ticks;
        flashMaxAlpha = maxAlpha;
        flashRgb = rgb;
    }

    private static void triggerFov(int ticks, float punch) {
        fovTotal = ticks;
        fovTicks = ticks;
        fovPunch = punch;
    }

    private static void triggerLetterbox(int ticks) {
        letterboxTotal = ticks;
        letterboxTicks = ticks;
    }

    private static void triggerSpeedLines(int ticks, int count, float minInner, float minWidth, float maxWidth,
                                          int rgb, int accentRgb, Random rnd) {
        linesTotal = ticks;
        linesTicks = ticks;
        lineCount = Math.min(count, MAX_LINES);
        for (int i = 0; i < lineCount; i++) {
            float baseAngle = 360.0F * i / lineCount;
            LINE_ANGLES[i] = baseAngle + (rnd.nextFloat() - 0.5F) * (300.0F / lineCount);
            LINE_INNER[i] = minInner + rnd.nextFloat() * 0.26F;
            LINE_OUTER[i] = 1.15F + rnd.nextFloat() * 0.35F;
            LINE_WIDTH[i] = minWidth + rnd.nextFloat() * (maxWidth - minWidth);
            LINE_OPACITY[i] = 0.55F + rnd.nextFloat() * 0.45F;
            LINE_RGB[i] = (accentRgb != 0 && i % 4 == 0) ? accentRgb : rgb;
        }
    }

    private static void triggerImpact(int ticks, int segments, int primary, int accent,
                                      float maxRadius, boolean star, Random rnd) {
        impactTotal = ticks;
        impactTicks = ticks;
        impactSegments = segments;
        impactPrimary = primary;
        impactAccent = accent;
        impactMaxRadius = maxRadius;
        impactRotation = rnd.nextFloat() * 60.0F;
        impactStar = star;
    }

    public static void tick() {
        if (shakeTicks > 0) shakeTicks--;
        if (flashTicks > 0) flashTicks--;
        if (linesTicks > 0) linesTicks--;
        if (fovTicks > 0) fovTicks--;
        if (letterboxTicks > 0) letterboxTicks--;
        if (focusTicks > 0) focusTicks--;
        if (impactTicks > 0) impactTicks--;

        if (pendingTicks > 0) {
            pendingTicks--;
            if (pendingTicks == 0) {
                startHitFx(pendingStyle, pendingRear);
            }
        }
    }

    public static void reset() {
        shakeTicks = 0;
        flashTicks = 0;
        linesTicks = 0;
        fovTicks = 0;
        letterboxTicks = 0;
        focusTicks = 0;
        focusTargetId = -1;
        focusPoint = null;
        impactTicks = 0;
        pendingTicks = 0;
    }

    public static boolean isShaking() {
        return shakeTicks > 0;
    }

    public static float getShakeIntensity() {
        return shakeIntensity;
    }

    public static float getShakeRemaining(float partial) {
        return remainingFraction(shakeTicks, shakeTotal, partial);
    }

    public static boolean isFovPunching() {
        return fovTicks > 0;
    }

    public static float getFovPunch() {
        return fovPunch;
    }

    public static float getFovRemaining(float partial) {
        return remainingFraction(fovTicks, fovTotal, partial);
    }

    /** The entity/part whose butt the camera should aim at, or -1 when no focus is active. */
    public static int getFocusTargetId() {
        return focusTargetId;
    }

    /** Server-computed butt/impact point used as a static fallback when the live target can't be tracked. */
    public static Vec3 getFocusPoint() {
        return focusPoint;
    }

    /**
     * 0..1 camera-focus weight: eases in from 0 at click to 1 at the contact tick,
     * holds on the butt, then eases back to 0 so the player's own view returns smoothly.
     */
    public static float getFocusWeight(float partialTick) {
        if (focusTicks <= 0 || focusTotal <= 0 || focusPoint == null) {
            return 0.0F;
        }
        float elapsed = (focusTotal - focusTicks) + partialTick;
        if (elapsed <= 0.0F) {
            return 0.0F;
        }
        if (elapsed < focusRampIn) {
            float t = Mth.clamp(elapsed / focusRampIn, 0.0F, 1.0F);
            return t * t * (3.0F - 2.0F * t);
        }
        float held = focusRampIn + focusHold;
        if (elapsed < held) {
            return 1.0F;
        }
        float out = Mth.clamp((elapsed - held) / Math.max(1, focusOut), 0.0F, 1.0F);
        if (out >= 1.0F) {
            return 0.0F;
        }
        float inv = 1.0F - out;
        return inv * inv * (3.0F - 2.0F * inv);
    }

    private static float remainingFraction(int ticks, int total, float partial) {
        if (ticks <= 0 || total <= 0) {
            return 0.0F;
        }
        return Mth.clamp((ticks - partial) / total, 0.0F, 1.0F);
    }

    public static void renderOverlay(GuiGraphics graphics, float partialTick, int screenWidth, int screenHeight) {
        renderFlash(graphics, partialTick, screenWidth, screenHeight);
        renderImpactBurst(graphics, partialTick, screenWidth, screenHeight);
        renderSpeedLines(graphics, partialTick, screenWidth, screenHeight);
        renderLetterbox(graphics, partialTick, screenWidth, screenHeight);
    }

    private static void renderFlash(GuiGraphics graphics, float partialTick, int w, int h) {
        if (flashTicks <= 0) {
            return;
        }
        float remaining = remainingFraction(flashTicks, flashTotal, partialTick);
        float alpha = flashMaxAlpha * remaining * remaining;
        int a = Mth.clamp((int) (alpha * 255.0F), 0, 255);
        if (a > 0) {
            graphics.fill(0, 0, w, h, (a << 24) | (flashRgb & 0xFFFFFF));
        }
    }

    /** Expanding radial burst around the crosshair at the moment the palm connects with the butt. */
    private static void renderImpactBurst(GuiGraphics graphics, float partialTick, int w, int h) {
        if (impactTicks <= 0 || impactSegments <= 0) {
            return;
        }
        float remaining = remainingFraction(impactTicks, impactTotal, partialTick);
        float elapsed = 1.0F - remaining;
        float expand = Mth.clamp(elapsed * 1.25F, 0.0F, 1.0F);
        float eased = 1.0F - (1.0F - expand) * (1.0F - expand) * (1.0F - expand);
        float fade = Mth.clamp(remaining * 1.8F, 0.0F, 1.0F);
        float radius = Mth.lerp(eased, impactMaxRadius * 0.30F, impactMaxRadius);
        int alpha = Mth.clamp((int) (fade * 235.0F), 0, 255);
        if (alpha <= 2) {
            return;
        }
        float cx = w * 0.5F;
        float cy = h * 0.5F;
        float thick = Math.max(1.0F, 2.0F + 3.0F * remaining);

        for (int i = 0; i < impactSegments; i++) {
            float angle = impactRotation + 360.0F * i / impactSegments;
            boolean strong = (i % 2 == 0);
            float barLength = radius * (strong ? 0.30F : 0.16F) + 2.0F;
            float inner = radius - barLength * (strong ? 0.55F : 1.0F) * 0.80F;
            int rgb = (strong ? impactPrimary : impactAccent) & 0xFFFFFF;
            int color = (alpha << 24) | rgb;
            float half = strong ? thick : Math.max(1.0F, thick * 0.7F);
            graphics.pose().pushPose();
            graphics.pose().translate(cx, cy, 0.0F);
            graphics.pose().mulPose(Axis.ZP.rotationDegrees(angle));
            graphics.fill(Math.round(inner), Math.round(-half), Math.round(radius), Math.round(half), color);
            graphics.pose().popPose();
        }

        if (impactStar) {
            int starAlpha = Mth.clamp((int) (fade * fade * 220.0F), 0, 255);
            int color = (starAlpha << 24) | (impactPrimary & 0xFFFFFF);
            float len = radius * 0.95F;
            float t = Math.max(1.0F, 2.5F * remaining);
            for (int k = 0; k < 4; k++) {
                boolean diag = (k % 2 == 1);
                float l = diag ? len * 0.62F : len;
                float hw = diag ? t * 0.7F : t;
                graphics.pose().pushPose();
                graphics.pose().translate(cx, cy, 0.0F);
                graphics.pose().mulPose(Axis.ZP.rotationDegrees(diag ? 45.0F : 0.0F));
                graphics.fill(Math.round(-l), Math.round(-hw), Math.round(l), Math.round(hw), color);
                graphics.pose().popPose();
            }
        }
    }

    private static void renderSpeedLines(GuiGraphics graphics, float partialTick, int w, int h) {
        if (linesTicks <= 0 || lineCount <= 0) {
            return;
        }
        float remaining = remainingFraction(linesTicks, linesTotal, partialTick);
        float fade = Mth.clamp(remaining * 1.4F, 0.0F, 1.0F);
        float cx = w * 0.5F;
        float cy = h * 0.5F;
        float maxRadius = (float) Math.sqrt((double) w * w + (double) h * h) * 0.5F;

        for (int i = 0; i < lineCount; i++) {
            int alpha = Mth.clamp((int) (fade * LINE_OPACITY[i] * 255.0F), 0, 255);
            if (alpha <= 2) {
                continue;
            }
            int r1 = Math.max(1, (int) (LINE_INNER[i] * maxRadius));
            int r2 = (int) (LINE_OUTER[i] * maxRadius);
            int half = Math.max(1, Math.round(LINE_WIDTH[i]));
            int color = (alpha << 24) | (LINE_RGB[i] & 0xFFFFFF);

            graphics.pose().pushPose();
            graphics.pose().translate(cx, cy, 0.0F);
            graphics.pose().mulPose(Axis.ZP.rotationDegrees(LINE_ANGLES[i]));
            graphics.fill(r1, -half, r2, half, color);
            graphics.pose().popPose();
        }
    }

    private static void renderLetterbox(GuiGraphics graphics, float partialTick, int w, int h) {
        if (letterboxTicks <= 0) {
            return;
        }
        float remaining = remainingFraction(letterboxTicks, letterboxTotal, partialTick);
        float elapsed = 1.0F - remaining;

        float slideIn = Mth.clamp(elapsed / 0.12F, 0.0F, 1.0F);
        slideIn = 1.0F - (1.0F - slideIn) * (1.0F - slideIn) * (1.0F - slideIn);
        float slideOut = Mth.clamp((1.0F - elapsed) / 0.30F, 0.0F, 1.0F);
        slideOut = slideOut * slideOut * slideOut;

        int bar = Math.round(h * 0.105F * slideIn * slideOut);
        if (bar > 0) {
            graphics.fill(0, 0, w, bar, 0xF2000000);
            graphics.fill(0, h - bar, w, h, 0xF2000000);
            if (bar > 2) {
                graphics.fill(0, bar, w, bar + 1, 0xCCFF4D7A);
                graphics.fill(0, h - bar - 1, w, h - bar, 0xCCFF4D7A);
            }
        }
    }

    private SlapFx() {}
}

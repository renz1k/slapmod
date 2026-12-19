package com.mrdim.slapmod.client;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mrdim.slapmod.common.SlimeTimeline;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/**
 * Procedural additive world-space VFX for the charged "That Time I Got Reincarnated As A Slime"
 * slap: blue orb growing between the raised hands, flash tails in four directions, 20 blue energy
 * lines on different trajectories, bright blue contact stars, the colossal explosion and the ash
 * mountain / falling ash. Everything is derived from {@link SlimeFx} and {@link SlimeTimeline}.
 */
public final class SlimeRenderer {
    private static final Vec3 WORLD_UP = new Vec3(0.0D, 1.0D, 0.0D);
    private static final double GOLDEN_ANGLE = 2.399963229728653D;

    @SubscribeEvent
    public static void onRenderStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !SlimeFx.isActive()) {
            return;
        }
        float t = SlimeFx.elapsed(event.getPartialTick());
        if (t < 0.0F || t > SlimeTimeline.END + 12.0F) {
            return;
        }

        Camera camera = event.getCamera();
        Vec3 cam = camera.getPosition();
        Vec3 look = Vec3.directionFromRotation(camera.getXRot(), camera.getYRot());
        if (look.lengthSqr() < 1.0E-6D) {
            look = new Vec3(0.0D, 0.0D, 1.0D);
        } else {
            look = look.normalize();
        }
        Vec3 right = look.cross(WORLD_UP);
        if (right.lengthSqr() < 1.0E-6D) {
            right = new Vec3(1.0D, 0.0D, 0.0D);
        } else {
            right = right.normalize();
        }
        Vec3 up = right.cross(look);
        if (up.lengthSqr() < 1.0E-6D) {
            up = new Vec3(0.0D, 1.0D, 0.0D);
        } else {
            up = up.normalize();
        }
        FxCanvas c = new FxCanvas(event.getPoseStack().last().pose(), cam, right, up);

        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        RenderSystem.enableBlend();
        RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE);
        RenderSystem.disableCull();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(false);
        try {
            drawOrbAndTails(c, t);
            drawEnergyLines(c, t);
            drawImpactStars(c, t);
            drawExplosion(c, t);
            drawAshMountain(c, t);
            drawAshFall(c, t);
        } finally {
            RenderSystem.depthMask(true);
            RenderSystem.defaultBlendFunc();
            RenderSystem.enableCull();
            RenderSystem.disableBlend();
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        }
    }

    // ------------------------------------------------------------------ 2:09-2:15 orb & flash tails

    private static void drawOrbAndTails(FxCanvas c, float t) {
        if (t < SlimeTimeline.ORB_START || t >= SlimeTimeline.EXPLOSION) {
            return;
        }
        c.begin();
        Vec3 orb = SlimeFx.energyCenter(t);
        float radius = (float) SlimeTimeline.orbRadius(t);
        float endFade = 1.0F - smooth01((t - (SlimeTimeline.EXPLOSION - 10.0F)) / 10.0F);

        if (t < SlimeTimeline.BURST) {
            // 2:09 - a small blue orb between the hands; little lines gradually radiate from it.
            float p = Mth.clamp((t - SlimeTimeline.ORB_START)
                    / (float) (SlimeTimeline.BURST - SlimeTimeline.ORB_START), 0.0F, 1.0F);
            float appear = smooth01(p * 2.2F);
            float r = Math.max(0.03F, radius * appear);
            c.softOrb(orb, r * 2.6D, 0.12F, 0.42F, 1.00F, 0.58F * appear);
            c.softOrb(orb, r * 1.55D, 0.35F, 0.74F, 1.00F, 0.62F * appear);
            c.softOrb(orb, r * 0.85D, 0.86F, 0.96F, 1.00F, 0.86F * appear);
            c.billboardRing(orb, r * 1.9D, 0.022D, 26, t * 3.0F, 360.0F, 0.55F, 0.85F, 1.0F, 0.42F * appear);

            // Thin rays appear one by one in all camera-plane directions and keep extending.
            int active = 3 + Mth.floor(p * 15.0F);
            for (int i = 0; i < active && i < SlimeTimeline.LINE_COUNT; i++) {
                double ang = i * GOLDEN_ANGLE + 0.18D * Math.sin(t * 0.13D + i * 1.9D);
                double inner = r * 0.85D;
                double len = r * (2.0D + 2.2D * (((i * 7) % 5) / 4.0D)) * (0.45D + 0.75D * p);
                float a = (0.52F + 0.20F * (float) Math.sin(t * 0.7D + i)) * appear;
                c.ray(orb, (float) ang, inner, inner + len, 0.035D + 0.015D * (1.0F - p), 0.0D,
                        0.35F, 0.72F, 1.0F, a * 0.72F);
                c.ray(orb, (float) ang, inner, inner + len * 0.85D, 0.018D, 0.0D,
                        0.86F, 0.96F, 1.0F, a);
            }
            c.end();
            return;
        }

        if (t < SlimeTimeline.AIM) {
            // 2:10 - the orb grows sharply into a huge glowing blue sphere with flash-like tails
            // left/right/up/down; at 2:14 the hands start lowering and the sphere compresses.
            float grow = (float) SlimeTimeline.growAmount(t);
            float tailStrength = window(t, SlimeTimeline.BURST, SlimeTimeline.BURST + 4.0F,
                    SlimeTimeline.LOWER_START - 6.0F, SlimeTimeline.AIM - 2.0F);
            float lower = smooth01((t - SlimeTimeline.LOWER_START)
                    / (float) (SlimeTimeline.AIM - SlimeTimeline.LOWER_START));
            float breathe = 1.0F + 0.035F * (float) Math.sin(t * 0.48D) + 0.018F * (float) Math.sin(t * 1.3D + 0.7D);

            if (tailStrength > 0.01F) {
                drawFlashTails(c, orb, radius, t, tailStrength * endFade);
            }

            float r = radius * breathe;
            c.softOrb(orb, r * 1.48D, 0.08F, 0.32F, 1.00F, 0.52F * endFade);
            c.softOrb(orb, r * 1.15D, 0.22F, 0.62F, 1.00F, 0.54F * endFade);
            c.softOrb(orb, r * 0.86D, 0.48F, 0.84F, 1.00F, 0.50F * endFade);
            c.softOrb(orb, r * 0.50D, 0.88F, 0.97F, 1.00F, 0.68F * endFade);

            // Rotating partial rings around the giant sphere.
            c.billboardRing(orb, r * 1.10D, 0.055D, 44, t * 2.4F, 300.0F, 0.42F, 0.78F, 1.0F, 0.52F * endFade);
            c.billboardRing(orb, r * 1.22D, 0.040D, 40, -t * 3.1F + 90.0F, 250.0F, 0.68F, 0.90F, 1.0F, 0.44F * endFade);
            c.billboardRing(orb, r * 1.36D, 0.032D, 36, t * 4.0F + 180.0F, 210.0F, 0.30F, 0.62F, 1.0F, 0.36F * endFade);

            // Energy flares around the rim: long at the huge sphere, overflowing while lowering.
            int flares = 22;
            for (int i = 0; i < flares; i++) {
                double ang = i * GOLDEN_ANGLE + t * 0.045D * (i % 2 == 0 ? 1.0D : -1.0D);
                double base = r * (1.0D + 0.015D * Math.sin(t * 0.7D + i));
                double spike = (0.18D + 0.72D * grow) * (0.55D + 0.45D * Math.sin(t * 0.9D + i * 2.3D))
                        * (1.0D - 0.35D * lower);
                float a = (0.26F + 0.23F * (float) Math.sin(t * 1.4D + i * 1.7D)) * endFade;
                c.ray(orb, (float) ang, base, base + spike, 0.16D * (0.4D + grow), 0.0D,
                        0.24F, 0.65F, 1.0F, Math.max(0.0F, a));
            }
            // Small drifting sparks in camera plane around the sphere.
            for (int i = 0; i < 16; i++) {
                double ang = i * GOLDEN_ANGLE + t * 0.06D * (i % 2 == 0 ? 1.0D : -1.0D);
                double orbit = r * (1.45D + 0.28D * Math.sin(t * 0.21D + i * 1.3D));
                double sx = Math.cos(ang) * orbit;
                double sy = Math.sin(ang) * orbit;
                Vec3 p = orb.add(c.right.scale(sx)).add(c.up.scale(sy));
                float size = 0.055F + 0.045F * (float) Math.sin(t * 1.6D + i);
                c.billboardQuad(p, c.right, c.up, size, size, 0.72F, 0.92F, 1.0F,
                        0.58F * endFade * Math.max(0.3F, (float) Math.sin(t * 0.8D + i * 0.9D) * 0.5F + 0.5F));
            }
            c.end();
            return;
        }

        // 2:15-2:18 - hands aimed at the target with overflowing blue energy before the blast.
        float pressure = Mth.clamp((t - SlimeTimeline.AIM) / (float) (SlimeTimeline.EXPLOSION - SlimeTimeline.AIM), 0.0F, 1.0F);
        float r = radius * (1.0F + 0.06F * (float) Math.sin(t * 1.15D)) * endFade;
        c.softOrb(orb, r * 1.7D, 0.10F, 0.36F, 1.0F, 0.48F * endFade);
        c.softOrb(orb, r * 1.25D, 0.28F, 0.68F, 1.0F, 0.54F * endFade);
        c.softOrb(orb, r * 0.82D, 0.58F, 0.90F, 1.0F, 0.56F * endFade);
        c.softOrb(orb, r * 0.46D, 0.90F, 0.98F, 1.0F, 0.72F * endFade);

        c.billboardRing(orb, r * 1.18D, 0.050D, 34, t * 5.0F, 300.0F, 0.42F, 0.78F, 1.0F, 0.50F * endFade);
        c.billboardRing(orb, r * 1.42D, 0.036D, 30, -t * 6.4F + 120.0F, 240.0F, 0.72F, 0.92F, 1.0F, 0.44F * endFade);

        // Overflowing energy: fast erratic rays around the hands; they flicker stronger as lines fly.
        int rays = 26;
        for (int i = 0; i < rays; i++) {
            double ang = i * GOLDEN_ANGLE + t * 0.08D * ((i % 3) - 1);
            double len = r * (0.42D + 0.85D * (0.5D + 0.5D * Math.sin(t * 1.6D + i * 2.1D))) * (0.8D + 0.5D * pressure);
            float a = (0.30F + 0.32F * (float) (0.5D + 0.5D * Math.sin(t * 2.0D + i * 1.37D))) * endFade;
            c.ray(orb, (float) ang, r * 0.95D, r * 0.95D + len, 0.055D, 0.0D,
                    0.34F, 0.74F, 1.0F, a);
        }
        // Short lightning arcs leaping off the hand cluster.
        for (int i = 0; i < 4; i++) {
            double ang = t * 0.21D + i * (Math.PI * 0.5D) + 0.4D * Math.sin(t * 0.55D + i);
            drawJaggedBolt(c, orb, ang, r * (1.15D + 0.15D * i), r * (2.2D + 0.55D * i), 0.055D,
                    t, i + 5, 0.62F * endFade);
        }
        c.end();
    }

    private static void drawFlashTails(FxCanvas c, Vec3 orb, float radius, float t, float strength) {
        float grow = (float) SlimeTimeline.growAmount(t);
        double start = radius * 0.62D;
        double baseLen = 2.6D + 3.6D * grow;
        // Four main flash-like tails: left, right, up, down in the camera plane.
        drawOneTail(c, orb, c.right, c.up, start, baseLen * (0.92D + 0.12D * Math.sin(t * 0.7D)), 0.34D,
                t, 1, strength * 0.86F, 0.24F, 0.62F, 1.0F);
        drawOneTail(c, orb, c.right.scale(-1.0D), c.up, start, baseLen * (0.90D + 0.12D * Math.sin(t * 0.6D + 1.2D)), 0.34D,
                t, 2, strength * 0.86F, 0.24F, 0.62F, 1.0F);
        drawOneTail(c, orb, c.up, c.right, start, baseLen * (0.95D + 0.12D * Math.sin(t * 0.8D + 2.1D)), 0.34D,
                t, 3, strength * 0.90F, 0.30F, 0.68F, 1.0F);
        drawOneTail(c, orb, c.up.scale(-1.0D), c.right, start, baseLen * (0.86D + 0.12D * Math.sin(t * 0.65D + 0.4D)), 0.32D,
                t, 4, strength * 0.84F, 0.24F, 0.62F, 1.0F);
        // Four shorter diagonal flash tails for a richer burst.
        Vec3 d1 = c.right.add(c.up).normalize();
        Vec3 d2 = c.right.subtract(c.up).normalize();
        Vec3 p1 = c.right.subtract(c.up).normalize();
        Vec3 p2 = c.right.add(c.up).normalize();
        drawOneTail(c, orb, d1, p1, start, baseLen * 0.62D, 0.24D, t, 5, strength * 0.66F, 0.26F, 0.64F, 1.0F);
        drawOneTail(c, orb, d1.scale(-1.0D), p1, start, baseLen * 0.60D, 0.24D, t, 6, strength * 0.66F, 0.26F, 0.64F, 1.0F);
        drawOneTail(c, orb, d2, p2, start, baseLen * 0.60D, 0.24D, t, 7, strength * 0.66F, 0.26F, 0.64F, 1.0F);
        drawOneTail(c, orb, d2.scale(-1.0D), p2, start, baseLen * 0.62D, 0.24D, t, 8, strength * 0.66F, 0.26F, 0.64F, 1.0F);
    }

    private static void drawOneTail(FxCanvas c, Vec3 origin, Vec3 dir, Vec3 perp,
                                    double startDist, double length, double baseHalf,
                                    float t, int seed, float alpha, float r, float g, float b) {
        if (alpha <= 0.005F || length <= 0.05D) {
            return;
        }
        int n = 15;
        Vec3[] pts = new Vec3[n];
        double[] outer = new double[n];
        double[] inner = new double[n];
        for (int i = 0; i < n; i++) {
            double s = i / (double) (n - 1);
            double dist = startDist + length * s;
            double wobble = length * 0.085D * Math.sin(s * 9.5D + seed * 1.7D + t * 0.42D) * s;
            double taper = Math.pow(Math.max(0.0D, 1.0D - s), 0.72D);
            pts[i] = origin.add(dir.scale(dist)).add(perp.scale(wobble));
            double pulse = 0.82D + 0.18D * Math.sin(s * 15.0D - t * 1.4D + seed);
            outer[i] = baseHalf * 2.35D * taper * pulse + 0.025D;
            inner[i] = baseHalf * 0.86D * taper * pulse + 0.012D;
        }
        c.ribbon(pts, n, outer, r * 0.75F, g * 0.85F, b, alpha * 0.46F, alpha * 0.46F, false);
        c.ribbon(pts, n, inner, 0.72F, 0.92F, 1.0F, alpha * 0.95F, alpha * 0.95F, false);
        Vec3 tip = pts[n - 1];
        c.softOrb(tip, 0.20D + 0.10D * Math.sin(t * 0.9D + seed), 0.45F, 0.80F, 1.0F, alpha * 0.55F);
    }

    private static void drawJaggedBolt(FxCanvas c, Vec3 origin, double angle, double rIn, double rOut,
                                       double half, float t, int seed, float alpha) {
        if (alpha <= 0.005F || rOut <= rIn) {
            return;
        }
        int n = 12;
        Vec3[] pts = new Vec3[n];
        double[] outer = new double[n];
        double[] inner = new double[n];
        Vec3 dir = c.right.scale(Math.cos(angle)).add(c.up.scale(Math.sin(angle)));
        Vec3 perp = c.right.scale(-Math.sin(angle)).add(c.up.scale(Math.cos(angle)));
        for (int i = 0; i < n; i++) {
            double s = i / (double) (n - 1);
            double jag = Math.sin(s * 19.0D + seed * 2.3D + t * 0.55D) * (rOut - rIn) * 0.075D * s;
            pts[i] = origin.add(dir.scale(Mth.lerp(s, rIn, rOut))).add(perp.scale(jag));
            double taper = 1.0D - 0.75D * s;
            outer[i] = half * 2.2D * taper + 0.02D;
            inner[i] = half * 0.8D * taper + 0.012D;
        }
        c.ribbon(pts, n, outer, 0.18F, 0.50F, 1.0F, alpha * 0.50F, alpha * 0.50F, false);
        c.ribbon(pts, n, inner, 0.78F, 0.94F, 1.0F, alpha, alpha, false);
    }

    // ------------------------------------------------------------------ 2:15-2:17 blue energy lines

    private static int lineStart(int i) {
        return SlimeTimeline.AIM + (i % 3);
    }

    private static int lineArrival(int i) {
        return SlimeTimeline.IMPACT - 3 + (i % 4);
    }

    private static void drawEnergyLines(FxCanvas c, float t) {
        if (t < SlimeTimeline.AIM || t > SlimeTimeline.IMPACT + 1.0F) {
            return;
        }
        Vec3 origin = SlimeFx.energyCenterAtLaunch();
        Vec3 impact = SlimeFx.impactPos();
        c.begin();
        boolean drew = false;
        for (int i = 0; i < SlimeTimeline.LINE_COUNT; i++) {
            int start = lineStart(i);
            int arrive = lineArrival(i);
            if (t < start || t >= arrive) {
                continue;
            }
            float raw = Mth.clamp((t - start) / (float) (arrive - start), 0.0F, 1.0F);
            float headU = raw;
            float tailU = Mth.clamp(raw - 0.30F + 0.08F * raw, 0.0F, 1.0F);
            if (headU - tailU < 0.01F) {
                continue;
            }
            int n = 18;
            Vec3[] pts = new Vec3[n];
            double[] outer = new double[n];
            double[] inner = new double[n];
            double baseHalf = 0.075D + 0.035D * ((i % 5) / 4.0D);
            for (int j = 0; j < n; j++) {
                double q = j / (double) (n - 1);
                double u = Mth.lerp(q, tailU, headU);
                pts[j] = SlimeTimeline.linePoint(origin, impact, i, u);
                double bell = Math.pow(Math.max(0.0D, Math.sin(Math.PI * q)), 0.45D) * 0.65D + 0.35D;
                outer[j] = baseHalf * 3.3D * bell;
                inner[j] = baseHalf * 1.0D * bell;
            }
            c.ribbon(pts, n, outer, 0.14F, 0.46F, 1.0F, 0.10F, 0.56F, false);
            c.ribbon(pts, n, inner, 0.62F, 0.89F, 1.0F, 0.30F, 0.96F, false);
            // Bright white-hot core line.
            double[] core = new double[n];
            for (int j = 0; j < n; j++) {
                core[j] = Math.max(0.012D, inner[j] * 0.38D);
            }
            c.ribbon(pts, n, core, 0.94F, 0.98F, 1.0F, 0.25F, 0.88F, false);

            Vec3 head = SlimeTimeline.linePoint(origin, impact, i, headU);
            c.softOrb(head, 0.28D + baseHalf, 0.30F, 0.68F, 1.0F, 0.62F);
            c.softOrb(head, 0.14D + baseHalf * 0.5D, 0.90F, 0.97F, 1.0F, 0.86F);
            drew = true;
        }
        if (drew) {
            c.end();
        } else {
            c.end();
        }
    }

    // ------------------------------------------------------------------ 2:17 blue contact stars

    private static void drawImpactStars(FxCanvas c, float t) {
        if (t < SlimeTimeline.IMPACT - 4.0F || t > SlimeTimeline.EXPLOSION + 14.0F) {
            return;
        }
        Vec3 impact = SlimeFx.impactPos();
        c.begin();
        for (int i = 0; i < SlimeTimeline.LINE_COUNT; i++) {
            float born = lineArrival(i);
            if (t < born) {
                continue;
            }
            float age = t - born;
            float pop = easeOutCubic(Math.min(1.0F, (age + 0.5F) / 3.5F));
            float settle = 1.0F; // all stars are at full brightness by 2:17 (t=200)
            float flash = 0.0F;
            if (t >= SlimeTimeline.EXPLOSION) {
                float e = (t - SlimeTimeline.EXPLOSION) / 14.0F;
                settle = 1.0F - smooth01(e * 1.4F);
                flash = (1.0F - smooth01(e * 2.5F)) * 0.9F;
            }
            float visibility = Math.max(settle, flash) * pop;
            if (visibility <= 0.01F) {
                continue;
            }
            Vec3 off = SlimeTimeline.starOffset(i, 1.0D + 0.015D * Math.min(age, 8.0F));
            Vec3 center = impact.add(off);
            float twinkle = 0.84F + 0.16F * (float) Math.sin(t * 1.15D + i * 1.9D);
            float len = (0.62F + 0.48F * (((i * 5) % 4) / 3.0F)) * pop * twinkle * (1.0F + 0.4F * flash);
            float alpha = visibility * (0.86F + 0.14F * twinkle);

            // Soft blue halo.
            c.softOrb(center, 0.34D + len * 0.42D, 0.22F, 0.58F, 1.0F, 0.50F * alpha);
            c.softOrb(center, 0.18D + len * 0.18D, 0.72F, 0.92F, 1.0F, 0.58F * alpha);

            // Big four-point star: vertical/horizontal spikes plus smaller diagonal ones.
            float wOuter = 0.030F + 0.020F * len;
            for (int k = 0; k < 4; k++) {
                float ang = k * (float) (Math.PI * 0.5D);
                c.ray(center, ang, 0.0D, len, 0.11D + 0.03D * len, 0.0D,
                        0.40F, 0.76F, 1.0F, 0.78F * alpha);
                c.ray(center, ang, 0.0D, len * 0.82D, 0.052D + 0.012F * len, 0.0D,
                        0.92F, 0.98F, 1.0F, alpha);
            }
            for (int k = 0; k < 4; k++) {
                float ang = (float) (Math.PI * 0.25D) + k * (float) (Math.PI * 0.5D);
                c.ray(center, ang, 0.0D, len * 0.52D, 0.070D, 0.0D,
                        0.50F, 0.82F, 1.0F, 0.64F * alpha);
                c.ray(center, ang, 0.0D, len * 0.42D, wOuter, 0.0D,
                        0.95F, 0.99F, 1.0F, 0.86F * alpha);
            }
            // White heart of the star.
            c.billboardQuad(center, c.right, c.up, 0.065D + 0.035D * pop, 0.065D + 0.035D * pop,
                    1.0F, 1.0F, 1.0F, 0.86F * alpha);
        }
        c.end();
    }

    // ------------------------------------------------------------------ 2:18 colossal explosion

    private static void drawExplosion(FxCanvas c, float t) {
        if (t < SlimeTimeline.EXPLOSION || t > SlimeTimeline.END + 12.0F) {
            return;
        }
        float age = t - SlimeTimeline.EXPLOSION;
        float endFade = 1.0F - smooth01((t - SlimeTimeline.END) / 12.0F);
        Vec3 impact = SlimeFx.impactPos();
        Vec3 center = impact.add(0.0D, 0.6D, 0.0D);
        Vec3 ground = new Vec3(impact.x, impact.y - 0.55D, impact.z);

        c.begin();
        // Fireball: expands violently over the first 22 ticks then fades into a blue glow.
        float blastGrow = Mth.clamp(age / 22.0F, 0.0F, 1.0F);
        float blastFade = 1.0F - smooth01((age - 10.0F) / 34.0F);
        double r = 2.4D + 16.5D * easeOutCubic(blastGrow);
        if (blastFade > 0.004F) {
            c.softOrb(center, r * 1.42D, 0.08F, 0.34F, 1.0F, 0.55F * blastFade);
            c.softOrb(center, r * 1.06D, 0.22F, 0.62F, 1.0F, 0.56F * blastFade);
            c.softOrb(center, r * 0.80D, 0.55F, 0.85F, 1.0F, 0.54F * blastFade);
            c.softOrb(center, r * 0.46D, 0.93F, 0.98F, 1.0F, 0.76F * blastFade);
            if (age < 9.0F) {
                float white = 1.0F - smooth01(age / 9.0F);
                c.softOrb(center, 16.0D + 3.0D * age, 0.92F, 0.97F, 1.0F, 0.62F * white);
            }
        }

        // Vertical sky pillar of blue light, fading quickly.
        float pillar = (1.0F - smooth01(age / 30.0F)) * endFade;
        if (pillar > 0.01F) {
            double height = 14.0D + 22.0D * easeOutCubic(Math.min(1.0F, age / 12.0F));
            double width = 2.2D + 4.4D * blastGrow;
            Vec3 mid = new Vec3(center.x, center.y + height * 0.42D, center.z);
            c.billboardQuad(mid, c.right, c.up, width * 1.55D, height * 0.95D, 0.12F, 0.42F, 1.0F, 0.30F * pillar);
            c.billboardQuad(mid, c.right, c.up, width, height * 0.92D, 0.42F, 0.76F, 1.0F, 0.38F * pillar);
            c.billboardQuad(mid, c.right, c.up, width * 0.48D, height * 0.88D, 0.90F, 0.97F, 1.0F, 0.42F * pillar);
        }

        // Colossal blue flash spikes radiating in the camera plane.
        float spikes = 1.0F - smooth01(age / 18.0F);
        if (spikes > 0.01F) {
            for (int i = 0; i < 18; i++) {
                float ang = (float) (i * GOLDEN_ANGLE + 0.12D * Math.sin(i * 1.7D));
                double len = (6.0D + 22.0D * easeOutCubic(Math.min(1.0F, age / 9.0F)))
                        * (0.55D + 0.45D * (((i * 7) % 5) / 4.0D));
                double inner = 1.2D + age * 0.25D;
                float a = spikes * (0.42F + 0.22F * (float) Math.sin(i * 2.1D));
                c.ray(center, ang, inner, inner + len, 0.42D + 0.22D * (i % 3), 0.0D,
                        0.28F, 0.68F, 1.0F, a);
                c.ray(center, ang, inner, inner + len * 0.78D, 0.18D + 0.08D * (i % 2), 0.0D,
                        0.88F, 0.97F, 1.0F, a * 1.35F);
            }
        }

        // Ground shockwave rings rolling outward across the crater rim.
        for (int k = 0; k < 4; k++) {
            float delay = k * 2.4F;
            float u = Mth.clamp((age - delay) / (42.0F + k * 6.0F), 0.0F, 1.0F);
            if (age < delay || u >= 1.0F) {
                continue;
            }
            double radius = 3.0D + (36.0D + k * 4.0D) * easeOutCubic(u);
            float a = (1.0F - u) * (1.0F - u) * endFade;
            double y = ground.y + 0.10D + k * 0.06D;
            Vec3 rc = new Vec3(ground.x, y, ground.z);
            c.groundRing(rc, radius, 0.55D + 1.15D * (1.0F - u), 64,
                    0.24F + k * 0.08F, 0.64F + k * 0.04F, 1.0F, 0.72F * a);
            c.groundRing(rc, radius + 0.55D, 0.26D + 0.40D * (1.0F - u), 64,
                    0.86F, 0.96F, 1.0F, 0.66F * a);
        }

        // Radial ground blast wedges right at detonation.
        float wedge = 1.0F - smooth01(age / 14.0F);
        if (wedge > 0.01F) {
            for (int i = 0; i < 28; i++) {
                double ang = i * GOLDEN_ANGLE;
                double rIn = 2.0D + 3.0D * easeOutCubic(age / 10.0F);
                double rOut = rIn + (8.0D + 24.0D * easeOutCubic(Math.min(1.0F, age / 12.0F)))
                        * (0.55D + 0.45D * (((i * 11) % 7) / 6.0D));
                c.groundRay(ground, ang, rIn, rOut, 0.42D + 0.35D * (i % 3), 0.05D,
                        i % 3 == 0 ? 0.86F : 0.30F, i % 3 == 0 ? 0.95F : 0.68F, 1.0F, 0.52F * wedge);
            }
        }

        // Lingering blue glow in the crater after the fireball fades.
        float after = window(age, 26.0F, 48.0F, 82.0F, 126.0F);
        if (after > 0.01F) {
            c.softOrb(new Vec3(impact.x, impact.y + 1.5D, impact.z), 9.0D + 2.0D * Math.sin(t * 0.3D),
                    0.18F, 0.48F, 1.0F, 0.26F * after * endFade);
        }
        c.end();
    }

    // ------------------------------------------------------------------ 2:18+ mountain of ash

    private static void drawAshMountain(FxCanvas c, float t) {
        if (t < SlimeTimeline.EXPLOSION || t > SlimeTimeline.END + 12.0F) {
            return;
        }
        float age = t - SlimeTimeline.EXPLOSION;
        float fade = 1.0F - smooth01((t - SlimeTimeline.END) / 12.0F);
        float grow = easeOutCubic(Mth.clamp(age / 26.0F, 0.0F, 1.0F));
        if (fade <= 0.005F || grow <= 0.005F) {
            return;
        }
        Vec3 impact = SlimeFx.impactPos();
        Vec3 base = new Vec3(impact.x, impact.y - 0.55D, impact.z);

        c.begin();
        // Billowing ash cloud cones: layered gray puffs forming a jagged mountain around the crater.
        int puffs = 62;
        for (int i = 0; i < puffs; i++) {
            double frac = (i * 0.61803398875D) % 1.0D;
            double rNorm = Math.sqrt(frac);
            double ang = i * GOLDEN_ANGLE + 0.30D * Math.sin(i * 1.3D);
            double heightNorm = Math.pow(Math.max(0.0D, 1.0D - rNorm), 0.86D);
            double mountainH = 24.0D * grow;
            double dist = 15.5D * rNorm * grow;
            double wave = 1.0D + 0.10D * Math.sin(ang * 3.0D + 0.7D) + 0.06D * Math.sin(ang * 7.0D + age * 0.04D);
            double y = base.y + heightNorm * mountainH * wave + 0.8D + 1.3D * Math.sin(age * 0.045D + i * 1.7D) * grow;
            double x = base.x + Math.cos(ang) * dist * wave;
            double z = base.z + Math.sin(ang) * dist * wave;
            Vec3 center = new Vec3(x, y, z);
            float size = (1.7F + 2.8F * (float) heightNorm + 0.7F * (float) Math.sin(i * 2.7D)) * (0.55F + 0.45F * grow);
            float shade = 0.28F + 0.18F * (float) Math.abs(Math.sin(i * 1.37D + 0.4D)) + 0.07F * (float) heightNorm;
            float alpha = (0.15F + 0.10F * (float) Math.abs(Math.sin(i * 0.73D + 1.1D))) * grow * fade;
            // Early blast still lights the ash from inside with a blue rim.
            float blue = (float) Math.exp(-age / 26.0D) * 0.22F;
            c.softOrb(center, size, shade * (0.86F + blue), shade * (0.90F + blue * 1.4F), shade * 1.10F + blue, alpha);
        }

        // Tall central ash plume rising above the peak.
        double plumeH = 10.0D + 25.0D * grow;
        Vec3 peak = new Vec3(base.x, base.y + 22.0D * grow + plumeH * 0.35D, base.z);
        c.billboardQuad(peak, c.right, c.up, 4.8D * grow + 1.2D, plumeH * 0.62D,
                0.42F, 0.43F, 0.47F, 0.13F * grow * fade);
        c.billboardQuad(peak.add(0.0D, 3.0D * grow, 0.0D), c.right, c.up, 3.0D * grow + 0.8D, plumeH * 0.52D,
                0.50F, 0.51F, 0.55F, 0.10F * grow * fade);
        c.end();
    }

    private static void drawAshFall(FxCanvas c, float t) {
        if (t < SlimeTimeline.EXPLOSION || t > SlimeTimeline.END + 12.0F) {
            return;
        }
        float age = t - SlimeTimeline.EXPLOSION;
        float fade = 1.0F - smooth01((t - SlimeTimeline.END) / 12.0F);
        if (fade <= 0.005F) {
            return;
        }
        Vec3 impact = SlimeFx.impactPos();
        c.begin();
        int count = 84;
        for (int i = 0; i < count; i++) {
            double frac = (i * 0.61803398875D) % 1.0D;
            double ang = i * GOLDEN_ANGLE;
            double dist = 2.0D + 23.0D * Math.sqrt(frac);
            double speed = 0.085D + 0.065D * ((i % 5) / 4.0D);
            double initial = (i * 0.137D) % 1.0D;
            double fall = (initial + age * speed) % 1.0D;
            double top = 30.0D;
            double y = impact.y + 27.0D - fall * top;
            if (y < impact.y - 3.0D) {
                continue;
            }
            double drift = Math.sin(age * 0.045D + i * 1.3D) * 1.8D * fall;
            double x = impact.x + Math.cos(ang) * (dist + drift) + fall * 2.0D * Math.cos(ang + 0.7D);
            double z = impact.z + Math.sin(ang) * (dist + drift) + fall * 2.0D * Math.sin(ang + 0.7D);
            Vec3 p = new Vec3(x, y, z);
            float size = 0.06F + 0.075F * (float) ((i * 7) % 5) / 4.0F;
            float tw = 0.7F + 0.3F * (float) Math.sin(t * 0.9D + i * 1.9D);
            boolean ember = age < 44.0F && (i % 6 == 0);
            if (ember) {
                float warm = 1.0F - smooth01(age / 44.0F);
                c.billboardQuad(p, c.right, c.up, size * 1.2D, size * 1.2D,
                        0.45F, 0.82F, 1.0F, (0.42F + 0.34F * warm) * fade * tw);
            } else {
                float gray = 0.48F + 0.14F * ((i % 4) / 3.0F);
                c.billboardQuad(p, c.right, c.up, size, size, gray, gray * 1.02F, gray * 1.08F,
                        0.40F * fade * tw);
            }
        }
        c.end();
    }

    // ------------------------------------------------------------------ helpers

    private static float smooth01(float t) {
        float u = Mth.clamp(t, 0.0F, 1.0F);
        return u * u * (3.0F - 2.0F * u);
    }

    private static float easeOutCubic(float t) {
        float u = Mth.clamp(t, 0.0F, 1.0F);
        float inv = 1.0F - u;
        return 1.0F - inv * inv * inv;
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

    private SlimeRenderer() {}
}

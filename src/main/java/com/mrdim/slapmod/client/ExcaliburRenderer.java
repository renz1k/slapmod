package com.mrdim.slapmod.client;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mrdim.slapmod.common.ExcaliburTimeline;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import org.joml.Matrix4f;

/**
 * Procedural, additive world-space VFX for the Excalibur Alter cinematic.
 *
 * <p>Everything is generated from {@link ExcaliburFx} session geometry and the shared timeline:
 * the wrist/hand aura (1:18 weak -> 1:20 burst -> swing -> 1:24 contact eruption), the red attack
 * trail and comet during the long flight (1:27-1:37), the landing explosion (1:37), the giant
 * red-purple neon sky beam (1:39-1:50) and the residual wind/embers after 1:50.
 * No textures, particle types or extra assets are required.
 */
public final class ExcaliburRenderer {
    private static final Vec3 WORLD_UP = new Vec3(0.0D, 1.0D, 0.0D);

    @SubscribeEvent
    public static void onRenderStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !ExcaliburFx.isActive()) {
            return;
        }
        float t = ExcaliburFx.elapsed(event.getPartialTick());
        if (t < 0.0F || t > ExcaliburTimeline.END + 4.0F) {
            return;
        }

        PoseStack poseStack = event.getPoseStack();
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
        Canvas canvas = new Canvas(poseStack.last().pose(), cam, right, up);

        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        RenderSystem.enableBlend();
        RenderSystem.disableCull();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(false);
        try {
            // 1) Dark ink/miasma/storm-smoke pass (normal alpha blending): the black-purple
            //    shadows of Excalibur Morgan settle on the world first, then the crimson light
            //    is added on top of them so the bright core burns through the dark shroud.
            RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.SRC_ALPHA,
                    GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                    GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
            drawDarkMiasma(canvas, t);

            // 2) Additive crimson/pink/white energy pass.
            RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE);
            drawHandAura(canvas, t);
            drawFateCharge(canvas, t);
            drawFlightTrail(canvas, t);
            drawFateFlight(canvas, t);
            drawLandingBurst(canvas, t);
            drawFateLanding(canvas, t);
            drawSkyBeam(canvas, t);
            drawFateBeam(canvas, t);
            drawWindTail(canvas, t);
            drawFateAftermath(canvas, t);
        } finally {
            RenderSystem.depthMask(true);
            RenderSystem.defaultBlendFunc();
            RenderSystem.enableCull();
            RenderSystem.disableBlend();
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        }
    }

    // ------------------------------------------------------------------ 1:18 - 1:24 hand / butt aura

    private static void drawHandAura(Canvas c, float t) {
        if (t < ExcaliburTimeline.AURA_START || t > 300.0F) {
            return;
        }
        float early = smooth01((t - ExcaliburTimeline.AURA_START) / 40.0F) * 0.36F;
        float post;
        if (t < ExcaliburTimeline.BURST) {
            post = 0.0F;
        } else if (t < 140.0F) {
            post = 0.72F + 0.28F * smooth01((t - ExcaliburTimeline.BURST) / 16.0F);
        } else if (t < ExcaliburTimeline.CONTACT) {
            post = 0.85F + 0.15F * ((t - 140.0F) / 40.0F);
        } else if (t < ExcaliburTimeline.LAUNCH) {
            post = 1.0F;
        } else {
            post = 1.0F - smooth01((t - ExcaliburTimeline.LAUNCH) / 60.0F);
        }
        float level = Math.max(early, post);
        if (level <= 0.015F) {
            return;
        }
        float fadeTail = t > ExcaliburTimeline.LAUNCH
                ? 1.0F - smooth01((t - ExcaliburTimeline.LAUNCH) / 60.0F) : 1.0F;
        float burstKick = t >= ExcaliburTimeline.BURST
                ? (float) Math.exp(-(t - ExcaliburTimeline.BURST) / 9.0D) : 0.0F;

        c.begin();
        Vec3 hand = ExcaliburFx.handPos(t);
        double orbR = 0.24D + 0.52D * level + 0.45D * burstKick;

        // Core orb layers: black-crimson bloom + magenta/red halo + bright pink/white heart.
        c.softOrb(hand, orbR * 1.55D, 0.86F, 0.05F, 0.36F, (0.30F * level + 0.16F * burstKick) * fadeTail);
        c.softOrb(hand, orbR * 1.35D, 1.0F, 0.10F, 0.22F, (0.44F * level + 0.26F * burstKick) * fadeTail);
        c.softOrb(hand, orbR * 0.85D, 1.0F, 0.68F, 0.88F, (0.36F * level + 0.20F * burstKick) * fadeTail);
        c.softOrb(hand, orbR * 0.58D, 1.0F, 0.90F, 0.97F, (0.34F * level + 0.18F * burstKick) * fadeTail);

        // Wrist rings + rotating energy arcs.
        c.billboardRing(hand, orbR * 1.55D, 0.032D + 0.020D * level, 28, 0.0F, 360.0F,
                1.0F, 0.62F, 0.88F, 0.52F * level * fadeTail);
        c.billboardRing(hand, orbR * 2.08D, 0.022D + 0.015D * level, 30, 0.0F, 360.0F,
                0.72F, 0.34F, 1.0F, 0.34F * level * fadeTail);
        for (int i = 0; i < 3; i++) {
            float start = t * (i % 2 == 0 ? 5.5F : -4.2F) + i * 120.0F;
            float r = (float) (orbR * (1.85D + 0.12D * i)) + 0.05F * (float) Math.sin(t * 0.35D + i);
            c.billboardRing(hand, r, 0.038D + 0.02D * level, 9, start, 74.0F,
                    i == 0 ? 1.0F : (i == 1 ? 1.0F : 0.75F),
                    i == 0 ? 0.80F : (i == 1 ? 0.22F : 0.36F),
                    i == 0 ? 0.92F : (i == 1 ? 0.36F : 1.0F),
                    (0.50F - 0.08F * i) * level * fadeTail);
        }

        // 1:20 burst: radial rays exploding out of the hand.
        if (t >= ExcaliburTimeline.BURST && t < ExcaliburTimeline.BURST + 20.0F) {
            float u = (t - ExcaliburTimeline.BURST) / 20.0F;
            float inv = 1.0F - u;
            int rays = 20;
            for (int i = 0; i < rays; i++) {
                float ang = (float) Math.toRadians(i * (360.0F / rays) + t * 2.5F);
                float len = 0.55F + (2.3F * (1.0F - inv * inv) + 0.7F) * (0.75F + 0.35F * (float) Math.sin(i * 2.1D));
                boolean alt = (i & 1) == 0;
                c.ray(hand, ang, orbR * 0.65F, orbR * 0.65F + len, 0.075D * inv + 0.012D, 0.010D,
                        alt ? 1.0F : 1.0F, alt ? 0.86F : 0.16F, alt ? 0.94F : 0.32F,
                        0.58F * inv * inv + 0.12F * inv);
            }
        }

        // Continuous aura rays after the burst.
        if (t >= ExcaliburTimeline.BURST) {
            int rays = 8;
            for (int i = 0; i < rays; i++) {
                float ang = (float) Math.toRadians(i * (360.0F / rays) + t * 1.8F);
                float len = (float) (orbR * (1.35D + 0.45D * Math.sin(t * 0.21D + i * 1.7D)));
                if (len <= 0.08F) {
                    continue;
                }
                c.ray(hand, ang, (float) orbR * 0.75F, (float) orbR * 0.75F + len, 0.028D, 0.006D,
                        i % 2 == 0 ? 1.0F : 0.78F, i % 2 == 0 ? 0.74F : 0.30F, i % 2 == 0 ? 0.9F : 1.0F,
                        0.30F * level * fadeTail);
            }
        }

        // Orbiting sparks spiralling around the wrist.
        int sparks = 20;
        Vec3 d1 = c.right.add(c.up).normalize();
        Vec3 d2 = c.right.subtract(c.up).normalize();
        for (int i = 0; i < sparks; i++) {
            double ang = i * (Math.PI * 2.0D / sparks) + t * (i % 2 == 0 ? 0.19D : -0.13D);
            double rr = orbR * (1.45D + 0.42D * Math.sin(t * 0.17D + i * 1.9D));
            Vec3 p = hand.add(c.right.scale(Math.cos(ang) * rr)).add(c.up.scale(Math.sin(ang) * rr * 0.86D));
            double size = 0.045D + 0.032D * level + 0.018D * Math.sin(t * 0.5D + i);
            int pick = i % 4;
            float cr = pick == 0 ? 1.0F : (pick == 1 ? 1.0F : (pick == 2 ? 1.0F : 0.78F));
            float cg = pick == 0 ? 0.92F : (pick == 1 ? 0.16F : (pick == 2 ? 0.14F : 0.38F));
            float cb = pick == 0 ? 0.98F : (pick == 1 ? 0.30F : (pick == 2 ? 0.30F : 1.0F));
            float alpha = (0.55F + 0.25F * (float) Math.sin(t * 0.4D + i * 2.3D)) * level * fadeTail;
            c.billboardQuad(p, d1, d2, size, size, cr, cg, cb, alpha);
        }

        // Motion trail of the hand through the 1:22 swing (accelerating arc).
        if (t >= ExcaliburTimeline.SWING_START && t <= ExcaliburTimeline.CONTACT + 5.0F) {
            int n = 8;
            Vec3[] pts = new Vec3[n];
            double[] hw = new double[n];
            for (int k = 0; k < n; k++) {
                pts[k] = ExcaliburFx.handPos(Math.max((float) ExcaliburTimeline.SWING_START, t - k * 1.15F));
                hw[k] = 0.03D + 0.15D * (1.0D - k / (double) n);
            }
            c.ribbon(pts, n, hw, 1.0F, 0.52F, 0.78F, 0.03F, 0.40F, false);
            for (int k = 0; k < n; k++) {
                pts[k] = ExcaliburFx.handPos(Math.max((float) ExcaliburTimeline.SWING_START, t - k * 0.8F));
                hw[k] = 0.015D + 0.05D * (1.0D - k / (double) n);
            }
            c.ribbon(pts, n, hw, 1.0F, 0.92F, 0.98F, 0.02F, 0.45F, false);
        }

        // 1:24 contact: energy erupts around the butt and streams out from under the hand.
        if (t >= ExcaliburTimeline.CONTACT && t <= 290.0F) {
            float contactFade = t < ExcaliburTimeline.LAUNCH
                    ? 1.0F : Math.max(0.0F, 1.0F - (t - ExcaliburTimeline.LAUNCH) / 50.0F);
            float contact = contactFade * (t < ExcaliburTimeline.LAUNCH
                    ? 1.0F + 0.08F * (float) Math.sin(t * 0.55D) : 1.0F);
            Vec3 butt = ExcaliburFx.buttPos(ExcaliburTimeline.CONTACT);

            c.softOrb(butt, 0.85D + 0.70D * contact, 1.0F, 0.18F, 0.44F, 0.46F * contact);
            c.softOrb(butt, 0.50D + 0.42D * contact, 1.0F, 0.68F, 0.88F, 0.42F * contact);

            // Eruption rings.
            for (int k = 0; k < 5; k++) {
                float age = t - (ExcaliburTimeline.CONTACT + k * 6.0F);
                if (age < 0.0F || age > 38.0F) {
                    continue;
                }
                float u = age / 38.0F;
                double radius = 0.35D + 2.8D * easeOutCubic(u);
                float alpha = 0.55F * (1.0F - u) * (1.0F - u) * contactFade;
                float rr = k % 3 == 0 ? 1.0F : (k % 3 == 1 ? 1.0F : 0.74F);
                float gg = k % 3 == 0 ? 0.72F : (k % 3 == 1 ? 0.16F : 0.34F);
                float bb = k % 3 == 0 ? 0.9F : (k % 3 == 1 ? 0.32F : 1.0F);
                c.billboardRing(butt, radius, 0.035D + 0.065D * (1.0D - u), 32, 0.0F, 360.0F, rr, gg, bb, alpha);
            }

            // Swirling energy streams wrapping the impact.
            for (int i = 0; i < 9; i++) {
                double radius = 0.42D + 0.155D * i + 0.08D * Math.sin(t * 0.3D + i * 1.3D);
                float start = t * (i % 2 == 0 ? 5.2F : -3.6F) + i * 47.0F;
                float rr = i % 3 == 0 ? 1.0F : (i % 3 == 1 ? 1.0F : 0.72F);
                float gg = i % 3 == 0 ? 0.62F : (i % 3 == 1 ? 0.14F : 0.36F);
                float bb = i % 3 == 0 ? 0.88F : (i % 3 == 1 ? 0.30F : 1.0F);
                c.billboardRing(butt, radius, 0.035D, 10, start, 80.0F, rr, gg, bb, 0.40F * contact);
            }

            // Energy streaming outward from under the hand.
            for (int i = 0; i < 12; i++) {
                float ang = (float) Math.toRadians(i * 30.0F + t * 2.2F);
                float outer = 1.25F + 0.75F * (float) Math.sin(t * 0.13D + i * 1.7D) + 0.35F * i * 0.12F;
                c.ray(butt, ang, 0.20F, 0.20F + Math.max(0.35F, outer), 0.030D, 0.008D,
                        i % 2 == 0 ? 1.0F : 1.0F, i % 2 == 0 ? 0.78F : 0.22F, i % 2 == 0 ? 0.92F : 0.42F,
                        0.34F * contact);
            }

            // Spiralling sparks around the butt (bursts outward from under the palm).
            for (int i = 0; i < 26; i++) {
                double ang = i * (Math.PI * 2.0D / 26.0D) + t * (i % 2 == 0 ? 0.16D : -0.11D);
                double rr = 0.32D + (i % 7) * 0.20D + 0.13D * Math.sin(t * 0.27D + i * 1.4D);
                double yy = Math.sin(t * 0.22D + i * 1.7D) * 0.35D * (0.4D + (i % 5) * 0.16D);
                Vec3 p = butt.add(c.right.scale(Math.cos(ang) * rr)).add(c.up.scale(Math.sin(ang) * rr + yy));
                double size = 0.045D + 0.035D * (i % 3);
                int pick = i % 4;
                float cr = 1.0F;
                float cg = pick == 0 ? 0.92F : (pick == 1 ? 0.62F : (pick == 2 ? 0.20F : 0.38F));
                float cb = pick == 0 ? 0.97F : (pick == 1 ? 0.86F : (pick == 2 ? 0.34F : 1.0F));
                c.billboardQuad(p, d1, d2, size, size, cr, cg, cb,
                        (0.48F + 0.24F * (float) Math.sin(t * 0.5D + i * 2.1D)) * contact);
            }

            // Ground shock ring on contact.
            float age = t - ExcaliburTimeline.CONTACT;
            if (age >= 0.0F && age < 44.0F) {
                float u = age / 44.0F;
                double radius = 0.8D + 5.4D * easeOutCubic(u);
                float alpha = 0.34F * (1.0F - u) * (1.0F - u);
                Vec3 ground = new Vec3(butt.x, butt.y - 0.72D, butt.z);
                c.groundRing(ground, radius, 0.12D + 0.25D * (1.0D - u), 40, 1.0F, 0.22F, 0.42F, alpha);
                c.groundRing(ground, radius * 0.72D, 0.06D + 0.12D * (1.0D - u), 36, 0.72F, 0.32F, 1.0F, alpha * 0.8F);
            }
        }
        c.end();
    }

    // ------------------------------------------------------------------ 1:27 - 1:37 flight trail

    private static void drawFlightTrail(Canvas c, float t) {
        if (t < ExcaliburTimeline.LAUNCH || t > ExcaliburTimeline.LAND + 105.0F) {
            return;
        }
        float fade = t <= ExcaliburTimeline.LAND
                ? 1.0F : Math.max(0.0F, 1.0F - (t - ExcaliburTimeline.LAND) / 100.0F);
        float f = (float) ExcaliburTimeline.flightProgress(t);
        float head = t >= ExcaliburTimeline.LAND ? 1.0F : Math.max(0.0F, f);
        double trailLen = 0.64D;
        float tail = (float) Math.max(0.0D, head - trailLen);
        if (head - tail < 0.004F) {
            return;
        }
        Vec3 a = ExcaliburFx.attackerPos();
        // Use the same anchors the flight math uses: target anchor = z path start; recover via
        // the stored landing/attacker-independent points from ExcaliburFx.
        Vec3 start = ExcaliburFx.targetAnchor();
        Vec3 land = ExcaliburFx.landingPos();
        float bodyY = ExcaliburFx.bodyHeight() * 0.48F;
        float arc = (float) ExcaliburTimeline.FLIGHT_ARC;

        c.begin();
        int n = 32;
        Vec3[] pts = new Vec3[n];
        double[] hwOuter = new double[n];
        double[] hwMid = new double[n];
        double[] hwCore = new double[n];
        for (int k = 0; k < n; k++) {
            float q = k / (float) (n - 1);
            double u = tail + (head - tail) * q;
            double x = Mth.lerp(u, start.x, land.x);
            double z = Mth.lerp(u, start.z, land.z);
            double y = Mth.lerp(u, start.y, land.y) + arc * Math.sin(Math.PI * u) + bodyY;
            y += 0.14D * Math.sin(t * 0.25D + q * 13.0D) * (1.0D - q * 0.4D);
            pts[k] = new Vec3(x, y, z);
            double base = 0.10D + 1.02D * smooth01(q);
            double pulse = 1.0D + 0.09D * Math.sin(t * 0.42D + k * 0.7D);
            hwOuter[k] = base * pulse;
            hwMid[k] = base * 0.60D * pulse;
            hwCore[k] = base * 0.24D * pulse;
        }

        c.ribbon(pts, n, hwOuter, 1.0F, 0.07F, 0.14F, 0.0F, 0.42F * fade, false);
        c.ribbon(pts, n, hwMid, 1.0F, 0.22F, 0.46F, 0.0F, 0.48F * fade, false);
        c.ribbon(pts, n, hwCore, 1.0F, 0.86F, 0.94F, 0.0F, 0.56F * fade, false);

        // Comet head around the flying target.
        if (t < ExcaliburTimeline.LAND + 14.0F) {
            float headFade = t <= ExcaliburTimeline.LAND
                    ? 1.0F : Math.max(0.0F, 1.0F - (t - ExcaliburTimeline.LAND) / 14.0F);
            Vec3 p = ExcaliburFx.targetPos(t);
            Vec3 center = new Vec3(p.x, p.y + bodyY, p.z);
            float pulse = 1.0F + 0.10F * (float) Math.sin(t * 0.55D);
            c.softOrb(center, 1.70D * pulse, 1.0F, 0.12F, 0.24F, 0.45F * headFade);
            c.softOrb(center, 1.05D * pulse, 1.0F, 0.48F, 0.72F, 0.42F * headFade);
            c.softOrb(center, 0.55D * pulse, 1.0F, 0.90F, 0.97F, 0.55F * headFade);
            // Head flare streaks pointing backward.
            for (int i = 0; i < 6; i++) {
                float ang = (float) Math.toRadians(i * 60.0F + t * 3.0F);
                c.ray(center, ang, 0.55D, 1.9D + 0.4D * (float) Math.sin(t * 0.4D + i), 0.11D, 0.012D,
                        i % 2 == 0 ? 1.0F : 1.0F, i % 2 == 0 ? 0.55F : 0.18F, i % 2 == 0 ? 0.82F : 0.34F,
                        0.30F * headFade);
            }
        }

        // Fire/ember sparks streaming along the trail.
        Vec3 d1 = c.right.add(c.up).normalize();
        Vec3 d2 = c.right.subtract(c.up).normalize();
        Vec3 side = new Vec3(-(land.z - start.z), 0.0D, land.x - start.x);
        if (side.lengthSqr() > 1.0E-6D) {
            side = side.normalize();
        } else {
            side = new Vec3(1.0D, 0.0D, 0.0D);
        }
        int sparks = 46;
        for (int i = 0; i < sparks; i++) {
            double cycle = ((t * 0.028D + i * 0.371D) % 1.0D);
            double u = head - cycle * trailLen;
            if (u < 0.0D || u > head) {
                continue;
            }
            double x = Mth.lerp(u, start.x, land.x);
            double z = Mth.lerp(u, start.z, land.z);
            double y = Mth.lerp(u, start.y, land.y) + arc * Math.sin(Math.PI * u) + bodyY;
            double lateral = Math.sin(i * 2.7D + u * 43.0D) * (0.35D + 0.85D * cycle);
            double vertical = Math.cos(i * 1.3D + u * 27.0D) * (0.30D + 0.75D * cycle);
            Vec3 p = new Vec3(x + side.x * lateral, y + vertical, z + side.z * lateral);
            double size = 0.045D + 0.05D * ((i * 37 % 11) / 10.0D) + 0.04D * (1.0D - cycle);
            int pick = i % 4;
            float cr = 1.0F;
            float cg = pick == 0 ? 0.90F : (pick == 1 ? 0.56F : (pick == 2 ? 0.16F : 0.36F));
            float cb = pick == 0 ? 0.96F : (pick == 1 ? 0.86F : (pick == 2 ? 0.34F : 1.0F));
            float alpha = (1.0F - (float) cycle) * 0.68F * fade;
            c.billboardQuad(p, d1, d2, size, size, cr, cg, cb, alpha);
        }

        // Lingering fire-coloured embers rising from the burned path after landing.
        if (t >= ExcaliburTimeline.LAND) {
            int embers = 30;
            for (int i = 0; i < embers; i++) {
                double u = 0.25D + (i / (double) embers) * 0.7D + 0.02D * Math.sin(t * 0.05D + i);
                double rise = ((t - ExcaliburTimeline.LAND) * (0.045D + (i % 5) * 0.012D) + i * 0.33D) % 7.0D;
                double x = Mth.lerp(u, start.x, land.x) + side.x * Math.sin(i * 2.1D) * 1.1D;
                double z = Mth.lerp(u, start.z, land.z) + side.z * Math.sin(i * 2.1D) * 1.1D;
                double y = Mth.lerp(u, start.y, land.y) + arc * 0.18D * Math.sin(Math.PI * u) + 0.15D + rise;
                Vec3 p = new Vec3(x, y, z);
                float alpha = (1.0F - (float) (rise / 7.0D)) * 0.34F * fade;
                double size = 0.045D + 0.045D * (i % 3);
                c.billboardQuad(p, d1, d2, size, size, 1.0F, i % 2 == 0 ? 0.52F : 0.24F, i % 2 == 0 ? 0.18F : 0.34F, alpha);
            }
        }
        c.end();
    }

    // ------------------------------------------------------------------ 1:37 landing explosion

    private static void drawLandingBurst(Canvas c, float t) {
        if (t < ExcaliburTimeline.LAND || t > ExcaliburTimeline.LAND + 70.0F) {
            return;
        }
        float age = t - ExcaliburTimeline.LAND;
        float fade = Math.max(0.0F, 1.0F - age / 60.0F);
        float burst = (float) Math.exp(-age / 9.0D);
        if (fade <= 0.005F) {
            return;
        }
        Vec3 base = ExcaliburFx.landingPos();
        Vec3 center = new Vec3(base.x, base.y + 1.3D, base.z);

        c.begin();
        // Blinding red/pink/white bloom.
        float pulse = 1.0F + 0.08F * (float) Math.sin(age * 0.5D);
        c.softOrb(center, (2.0D + 2.6D * burst) * pulse, 1.0F, 0.15F, 0.26F, 0.52F * fade + 0.30F * burst);
        c.softOrb(center, (1.25D + 1.3D * burst) * pulse, 1.0F, 0.58F, 0.80F, 0.46F * fade + 0.28F * burst);
        c.softOrb(center, (0.62D + 0.6D * burst) * pulse, 1.0F, 0.92F, 0.98F, 0.52F * fade + 0.25F * burst);
        c.softOrb(new Vec3(base.x, base.y + 0.5D, base.z), 2.8D + 1.0D * burst, 1.0F, 0.42F, 0.18F, 0.22F * fade);

        // Expanding ground shock rings.
        for (int k = 0; k < 4; k++) {
            float a = age - k * 4.0F;
            if (a < 0.0F || a >= 38.0F) {
                continue;
            }
            float u = a / 38.0F;
            double radius = 1.0D + 13.5D * easeOutCubic(u);
            float alpha = 0.44F * (1.0F - u) * (1.0F - u);
            float rr = k % 2 == 0 ? 1.0F : 1.0F;
            float gg = k % 2 == 0 ? 0.18F : 0.62F;
            float bb = k % 2 == 0 ? 0.30F : 0.86F;
            Vec3 ground = new Vec3(base.x, base.y + 0.12D, base.z);
            c.groundRing(ground, radius, 0.16D + 0.36D * (1.0D - u), 56, rr, gg, bb, alpha);
            c.groundRing(ground, radius * 0.78D, 0.10D + 0.20D * (1.0D - u), 48,
                    k % 2 == 0 ? 0.72F : 1.0F, k % 2 == 0 ? 0.34F : 0.22F, k % 2 == 0 ? 1.0F : 0.42F, alpha * 0.8F);
        }
        // Vertical shock torus facing the camera.
        float vU = Mth.clamp(age / 32.0F, 0.0F, 1.0F);
        if (vU < 1.0F) {
            double radius = 1.0D + 5.2D * easeOutCubic(vU);
            c.billboardRing(center, radius, 0.06D + 0.11D * (1.0D - vU), 44, 0.0F, 360.0F,
                    1.0F, 0.62F, 0.86F, 0.34F * (1.0F - vU) * (1.0F - vU) * fade);
        }

        // Erupting fire pillar.
        if (age < 48.0F) {
            float u = age / 48.0F;
            float h = 16.0F * (1.0F - (float) Math.pow(u, 1.6D)) * (1.0F - (float) Math.exp(-age / 2.2D));
            float w = (1.0F - 0.45F * u) * (1.0F - (float) Math.exp(-age / 2.0D));
            if (h > 0.2F && w > 0.01F) {
                Vec3 bottom = new Vec3(base.x, base.y + 0.1D, base.z);
                Vec3 top = new Vec3(base.x + 0.5D * Math.sin(age * 0.33D), base.y + 0.1D + h, base.z + 0.4D * Math.cos(age * 0.27D));
                Vec3 side1 = horizontalSide(c.right);
                Vec3 side2 = rotateY(side1, 58.0F);
                float a = (1.0F - u) * (1.0F - u);
                drawBeamLayer(c, bottom, top, side1, 2.5D * w, 3.4D * w, 1.0F, 0.12F, 0.24F, 0.32F * a, 0.14F * a, age);
                drawBeamLayer(c, bottom, top, side1, 1.55D * w, 2.15D * w, 1.0F, 0.36F, 0.66F, 0.34F * a, 0.16F * a, age);
                drawBeamLayer(c, bottom, top, side1, 0.72D * w, 1.0D * w, 1.0F, 0.86F, 0.94F, 0.44F * a, 0.20F * a, age);
                drawBeamLayer(c, bottom, top, side2, 1.8D * w, 2.4D * w, 1.0F, 0.20F, 0.42F, 0.20F * a, 0.08F * a, age);
            }
        }

        // Debris streaks / glowing fragments thrown outward.
        Vec3 d1 = c.right.add(c.up).normalize();
        Vec3 d2 = c.right.subtract(c.up).normalize();
        int debris = 44;
        for (int i = 0; i < debris; i++) {
            double ang = i * 2.39996D + 0.4D;
            double speed = 0.20D + (i % 6) * 0.055D;
            double dist = age * speed;
            if (dist > 15.5D) {
                continue;
            }
            double y = base.y + 0.55D + age * (0.10D + (i % 4) * 0.045D) * (0.6D + 0.4D * Math.sin(i * 1.9D)) - 0.0055D * age * age;
            if (y < base.y - 0.4D) {
                y = base.y - 0.4D;
            }
            Vec3 p = new Vec3(base.x + Math.cos(ang) * dist, y, base.z + Math.sin(ang) * dist);
            double size = 0.07D + 0.065D * (i % 3) + 0.05D * Math.exp(-age / 14.0D);
            int pick = i % 4;
            float cr = 1.0F;
            float cg = pick == 0 ? 0.58F : (pick == 1 ? 0.92F : (pick == 2 ? 0.20F : 0.36F));
            float cb = pick == 0 ? 0.20F : (pick == 1 ? 0.94F : (pick == 2 ? 0.32F : 1.0F));
            float alpha = (0.30F + 0.35F * (float) Math.exp(-age / 16.0D)) * Math.max(0.0F, 1.0F - (float) (dist / 16.5D));
            c.billboardQuad(p, d1, d2, size, size, cr, cg, cb, alpha);
        }
        c.end();
    }

    // ------------------------------------------------------------------ 1:39 - 1:50 sky beam

    private static void drawSkyBeam(Canvas c, float t) {
        if (t < ExcaliburTimeline.BEAM_START || t > ExcaliburTimeline.BEAM_END + 20.0F) {
            return;
        }
        float age = t - ExcaliburTimeline.BEAM_START;
        float fadeIn = smooth01(age / 3.0F);
        float fadeOut = t > ExcaliburTimeline.BEAM_END
                ? 1.0F - smooth01((t - ExcaliburTimeline.BEAM_END) / 18.0F) : 1.0F;
        float strength = fadeIn * fadeOut;
        if (strength <= 0.01F) {
            return;
        }

        Vec3 base = ExcaliburFx.landingPos();
        Vec3 bottom = new Vec3(base.x, base.y + 1.0D, base.z);
        double height = 150.0D;
        double swayX = Math.sin(t * 0.045D) * 2.3D + Math.sin(t * 0.11D) * 0.9D;
        double swayZ = Math.cos(t * 0.038D) * 2.1D + Math.cos(t * 0.09D) * 0.7D;
        Vec3 top = new Vec3(base.x + swayX, base.y + height, base.z + swayZ);

        // Strike descends from the sky during the first 8 ticks.
        float strike;
        if (age < 8.0F) {
            strike = easeOutCubic(age / 8.0F);
        } else {
            strike = 1.0F;
        }
        Vec3 currentBottom = top.lerp(bottom, strike);
        Vec3 currentTop = top;
        float glow = 0.88F + 0.12F * (float) Math.sin(t * 0.42D) + 0.08F * (float) Math.sin(t * 1.3D);
        float widthScale = 0.62F + 0.38F * strength;

        c.begin();
        Vec3 side1 = horizontalSide(c.right);
        Vec3 side2 = rotateY(side1, 45.0F);
        Vec3 side3 = rotateY(side1, 90.0F);
        Vec3 side4 = rotateY(side1, 135.0F);

        // Outer dark-violet/violet halo -> blood crimson -> magenta -> pink-crimson -> white-hot core.
        // Wide outer layers are drawn on four horizontal cross directions so the column reads as
        // a fat volumetric pillar of black-crimson light.
        float[][] layers = {
                // wb, wt, r, g, b, alpha bottom, alpha top, 4-side flag
                {17.2F, 20.4F, 0.62F, 0.05F, 0.46F, 0.046F, 0.022F, 1.0F},
                {12.2F, 14.6F, 1.00F, 0.06F, 0.20F, 0.056F, 0.030F, 1.0F},
                {8.4F, 10.3F, 0.94F, 0.08F, 0.66F, 0.076F, 0.042F, 1.0F},
                {5.4F, 6.8F, 1.00F, 0.16F, 0.44F, 0.096F, 0.054F, 1.0F},
                {3.2F, 4.0F, 1.00F, 0.54F, 0.72F, 0.142F, 0.082F, 0.0F},
                {1.5F, 2.0F, 1.00F, 0.92F, 0.99F, 0.330F, 0.260F, 0.0F},
        };
        for (float[] layer : layers) {
            double wb = layer[0] * widthScale;
            double wt = layer[1] * widthScale;
            float r = layer[2], g = layer[3], b = layer[4];
            float ab = layer[5] * strength * glow;
            float at = layer[6] * strength * glow;
            drawBeamLayer(c, currentBottom, currentTop, side1, wb, wt, r, g, b, ab, at, t * 0.5F);
            if (layer[7] > 0.5F) {
                drawBeamLayer(c, currentBottom, currentTop, side2, wb * 0.90D, wt * 0.90D,
                        r, g, b, ab * 0.72F, at * 0.72F, t * 0.5F + 1.3F);
                drawBeamLayer(c, currentBottom, currentTop, side3, wb * 0.80D, wt * 0.80D,
                        r, g, b, ab * 0.52F, at * 0.52F, t * 0.5F + 2.7F);
                drawBeamLayer(c, currentBottom, currentTop, side4, wb * 0.90D, wt * 0.90D,
                        r, g, b, ab * 0.72F, at * 0.72F, t * 0.5F + 4.1F);
            } else {
                drawBeamLayer(c, currentBottom, currentTop, side2, wb * 0.86D, wt * 0.86D,
                        r, g, b, ab * 0.55F, at * 0.55F, t * 0.5F + 1.7F);
            }
        }

        // Bright descending strike tip.
        if (age < 10.0F) {
            // Strike tip: black-crimson bloom with a white-pink heart.
            float tipPulse = 1.0F + 0.18F * (float) Math.sin(t * 1.7D);
            c.softOrb(currentBottom, 6.4D * tipPulse, 0.74F, 0.06F, 0.30F, 0.48F);
            c.softOrb(currentBottom, 5.4D * tipPulse, 1.0F, 0.10F, 0.22F, 0.55F);
            c.softOrb(currentBottom, 3.2D * tipPulse, 1.0F, 0.56F, 0.82F, 0.62F);
            c.softOrb(currentBottom, 1.5D * tipPulse, 1.0F, 0.94F, 0.98F, 0.72F);
            c.softOrb(currentBottom, 0.7D * tipPulse, 1.0F, 0.98F, 1.0F, 0.75F);
            float tipFade = Math.max(0.0F, 1.0F - age / 10.0F);
            c.billboardRing(currentBottom, 2.4D + age * 0.55D, 0.36D + 0.2D * tipFade, 36, 0.0F, 360.0F,
                    1.0F, 0.72F, 0.98F, 0.45F * tipFade);
        }

        // Helical neon ribbons winding up the beam (six outer + three tight inner strands).
        if (strike >= 0.999F) {
            int strands = 6;
            int samples = 30;
            float[] strandR = {1.0F, 1.0F, 0.78F, 1.0F, 0.88F, 0.62F};
            float[] strandG = {1.0F, 0.92F, 0.82F, 0.72F, 0.22F, 0.34F};
            float[] strandB = {0.42F, 0.22F, 1.00F, 0.86F, 0.68F, 0.96F};
            Vec3[] pts = new Vec3[samples];
            double[] hw = new double[samples];
            double pulse = 0.88D + 0.12D * Math.sin(t * 0.6D);
            for (int s = 0; s < strands; s++) {
                for (int k = 0; k < samples; k++) {
                    double u = k / (double) (samples - 1);
                    double y = bottom.y + (height - 1.0D) * u;
                    double centerX = bottom.x + swayX * u;
                    double centerZ = bottom.z + swayZ * u;
                    double angle = u * 17.5D + t * 0.32D + s * (Math.PI * 2.0D / strands);
                    double radius = 6.6D + 2.4D * u
                            + 1.3D * Math.sin(u * 12.0D + t * 0.22D + s * 2.1D);
                    pts[k] = new Vec3(centerX + Math.cos(angle) * radius, y, centerZ + Math.sin(angle) * radius);
                    hw[k] = (0.24D + 0.24D * Math.sin(Math.PI * u)) * pulse;
                }
                c.ribbonFadeEnds(pts, samples, hw, strandR[s], strandG[s], strandB[s], 0.42F * strength * glow);
            }
            int inner = 3;
            for (int s = 0; s < inner; s++) {
                for (int k = 0; k < samples; k++) {
                    double u = k / (double) (samples - 1);
                    double y = bottom.y + (height - 2.0D) * u;
                    double centerX = bottom.x + swayX * u;
                    double centerZ = bottom.z + swayZ * u;
                    double angle = -u * 21.0D + t * 0.55D + s * (Math.PI * 2.0D / inner);
                    double radius = 3.1D + 1.1D * u
                            + 0.6D * Math.sin(u * 15.0D - t * 0.4D + s * 1.7D);
                    pts[k] = new Vec3(centerX + Math.cos(angle) * radius, y, centerZ + Math.sin(angle) * radius);
                    hw[k] = 0.09D + 0.10D * Math.sin(Math.PI * u);
                }
                c.ribbonFadeEnds(pts, samples, hw, 1.0F, s == 1 ? 0.72F : 0.94F, 1.0F, 0.48F * strength * glow);
            }
        }

        // Jagged crackling lightning ribbons snapping up the outside of the column.
        if (strike >= 0.999F) {
            int bolts = 8;
            int bn = 20;
            long flick = (long) Math.floor(t * 0.85D);
            float crackle = 0.55F + 0.45F * (float) Math.sin(t * 1.9D + 0.7D);
            Vec3[] bpts = new Vec3[bn];
            double[] bhw = new double[bn];
            for (int b = 0; b < bolts; b++) {
                double seed = b * 17.37D + flick * 3.11D;
                double startU = (Math.sin(seed * 0.31D) * 0.5D + 0.5D) * 0.52D;
                double spanU = 0.26D + 0.30D * (Math.sin(seed * 0.73D) * 0.5D + 0.5D);
                double baseAng = b * 2.39996D + t * (b % 2 == 0 ? 0.16D : -0.14D);
                double dir = b % 2 == 0 ? 1.0D : -1.0D;
                for (int k = 0; k < bn; k++) {
                    double q = k / (double) (bn - 1);
                    double u = startU + spanU * q;
                    double y = bottom.y + height * u;
                    double centerX = bottom.x + swayX * u;
                    double centerZ = bottom.z + swayZ * u;
                    double jitter = Math.sin(k * 3.7D + seed * 9.1D) * 1.5D
                            + Math.sin(k * 8.3D + seed * 4.7D) * 0.55D;
                    double ang = baseAng + dir * q * 2.4D + Math.sin(k * 5.1D + seed * 6.3D) * 0.18D;
                    double radius = Math.max(0.8D, 6.0D + 2.6D * Math.sin(q * Math.PI) + jitter);
                    bpts[k] = new Vec3(centerX + Math.cos(ang) * radius, y, centerZ + Math.sin(ang) * radius);
                    bhw[k] = 0.055D + 0.095D * Math.sin(Math.PI * q);
                }
                float rr = b % 3 == 0 ? 1.0F : (b % 3 == 1 ? 1.0F : 1.0F);
                float gg = b % 3 == 0 ? 0.93F : (b % 3 == 1 ? 0.16F : 0.36F);
                float bb = b % 3 == 0 ? 0.98F : (b % 3 == 1 ? 0.34F : 0.92F);
                float alpha = (0.25F + 0.30F * crackle)
                        * (0.55F + 0.45F * (float) Math.abs(Math.sin(seed * 2.3D))) * strength * glow;
                c.ribbonFadeEnds(bpts, bn, bhw, rr, gg, bb, alpha);
            }
        }

        // Energy rings climbing around the beam.
        if (strike >= 0.999F) {
            int rings = 12;
            for (int k = 0; k < rings; k++) {
                double up = ((t * 1.35D + k * 12.5D) % 150.0D);
                double u = up / height;
                if (u > 1.0D) {
                    continue;
                }
                double centerX = bottom.x + swayX * u;
                double centerZ = bottom.z + swayZ * u;
                double y = bottom.y + up + 1.0D;
                double radius = 6.6D + 3.0D * Math.sin(up * 0.085D + t * 0.14D + k * 1.3D)
                        + 1.2D * Math.sin(t * 0.3D + k * 1.7D);
                if (radius < 1.2D) {
                    radius = 1.2D;
                }
                Vec3 center = new Vec3(centerX, y, centerZ);
                float env = (float) Math.pow(Math.max(0.0D, Math.sin(Math.PI * u)), 0.55D);
                float alpha = 0.42F * strength * env * glow;
                float rr, gg, bb;
                switch (k % 4) {
                    case 0 -> { rr = 1.0F; gg = 0.74F; bb = 0.92F; }
                    case 1 -> { rr = 1.0F; gg = 0.12F; bb = 0.28F; }
                    case 2 -> { rr = 0.74F; gg = 0.30F; bb = 1.0F; }
                    default -> { rr = 1.0F; gg = 0.28F; bb = 0.56F; }
                }
                c.billboardRing(center, radius, 0.18D + 0.12D * env, 32, 0.0F, 360.0F, rr, gg, bb, alpha);
                c.billboardRing(center, radius * 0.70D, 0.07D + 0.06D * env, 26, 0.0F, 360.0F,
                        1.0F, 0.86F, 0.95F, alpha * 0.7F);
                c.groundRing(center, radius * 1.18D, 0.14D, 32, rr, gg, bb, alpha * 0.42F);
            }
            // Fast inner pulse rings racing up the core.
            for (int k = 0; k < 4; k++) {
                double up = ((t * 2.4D + k * 37.5D) % 150.0D);
                double u = up / height;
                if (u > 1.0D) {
                    continue;
                }
                Vec3 center = new Vec3(bottom.x + swayX * u, bottom.y + up + 1.0D, bottom.z + swayZ * u);
                float env = (float) Math.pow(Math.max(0.0D, Math.sin(Math.PI * u)), 0.45D);
                c.billboardRing(center, 2.8D + 1.2D * Math.sin(t * 0.5D + k * 2.1D), 0.10D + 0.08D * env, 22,
                        0.0F, 360.0F, 1.0F, 0.78F, 0.96F, 0.36F * strength * env * glow);
            }
        }

        // Sparkling motes swirling inside and around the wider column.
        Vec3 d1 = c.right.add(c.up).normalize();
        Vec3 d2 = c.right.subtract(c.up).normalize();
        int motes = 84;
        for (int i = 0; i < motes; i++) {
            double u = ((t * 0.021D + i * 0.171D) % 1.0D);
            double y = bottom.y + 1.0D + (height - 2.0D) * u;
            double centerX = bottom.x + swayX * u;
            double centerZ = bottom.z + swayZ * u;
            double angle = t * (i % 3 == 0 ? 0.28D : -0.20D) + i * 1.37D;
            double radius = 1.4D + (i % 9) * 0.95D + 0.55D * Math.sin(t * 0.17D + i);
            Vec3 p = new Vec3(centerX + Math.cos(angle) * radius, y, centerZ + Math.sin(angle) * radius);
            double size = 0.09D + 0.075D * (i % 4);
            float alpha = 0.56F * (float) Math.pow(Math.max(0.0D, Math.sin(Math.PI * u)), 0.4D) * strength
                    * (0.62F + 0.38F * (float) Math.sin(t * 0.6D + i * 2.2D));
            int pick = i % 5;
            float cr = 1.0F;
            float cg = pick == 0 ? 0.94F : (pick == 1 ? 0.62F : (pick == 2 ? 0.20F : (pick == 3 ? 0.40F : 0.82F)));
            float cb = pick == 0 ? 0.98F : (pick == 1 ? 0.86F : (pick == 2 ? 0.32F : (pick == 3 ? 1.0F : 1.0F)));
            c.billboardQuad(p, d1, d2, size, size, cr, cg, cb, alpha);
            if (i % 9 == 0) {
                c.softOrb(p, size * 2.6D, cr, cg, cb, alpha * 0.5F);
            }
        }

        // Base glow where the beam meets the crater (black-crimson bloom + white-pink core).
        float basePulse = 0.88F + 0.16F * (float) Math.sin(t * 0.6D) + 0.05F * (float) Math.sin(t * 1.7D);
        Vec3 baseGlow = new Vec3(base.x, base.y + 1.6D, base.z);
        c.softOrb(baseGlow, 9.2D * basePulse, 0.82F, 0.05F, 0.30F, 0.34F * strength);
        c.softOrb(baseGlow, 7.4D * basePulse, 1.0F, 0.08F, 0.20F, 0.40F * strength);
        c.softOrb(baseGlow, 5.2D * basePulse, 1.0F, 0.20F, 0.46F, 0.42F * strength);
        c.softOrb(baseGlow, 3.3D * basePulse, 1.0F, 0.44F, 0.80F, 0.48F * strength);
        c.softOrb(baseGlow, 1.8D * basePulse, 1.0F, 0.88F, 0.98F, 0.56F * strength);
        c.softOrb(baseGlow, 0.9D * basePulse, 1.0F, 0.97F, 1.0F, 0.62F * strength);
        c.softOrb(new Vec3(base.x, base.y + 5.0D, base.z), 5.6D * basePulse, 1.0F, 0.10F, 0.26F, 0.22F * strength);
        c.softOrb(new Vec3(base.x + swayX * 0.04D, base.y + 11.0D, base.z + swayZ * 0.04D),
                3.8D * basePulse, 1.0F, 0.34F, 0.66F, 0.14F * strength);

        // Ground shock rings pulsing out from the beam foot.
        if (strike >= 0.999F) {
            int waves = 6;
            double period = 40.0D;
            for (int k = 0; k < waves; k++) {
                double phase = ((t - ExcaliburTimeline.BEAM_START - 8.0D + k * (period / waves)) % period) / period;
                if (phase < 0.0D) {
                    phase += 1.0D;
                }
                double radius = 2.4D + phase * 22.0D;
                float alpha = 0.36F * (float) (1.0D - phase) * (float) (1.0D - phase) * strength;
                Vec3 ground = new Vec3(base.x, base.y + 0.11D, base.z);
                boolean warm = (k & 1) == 0;
                c.groundRing(ground, radius, 0.16D + 0.42D * (float) (1.0D - phase), 56,
                        warm ? 1.0F : 0.72F, warm ? 0.20F : 0.34F, warm ? 0.42F : 1.0F, alpha);
                c.groundRing(ground, radius * 0.82D, 0.07D + 0.14D * (float) (1.0D - phase), 48,
                        1.0F, 0.80F, 0.95F, alpha * 0.55F);
            }

            // Horizontal ground rays sweeping out across the crater rim.
            Vec3 ground = new Vec3(base.x, base.y + 0.12D, base.z);
            int grays = 22;
            for (int i = 0; i < grays; i++) {
                double ang = i * (Math.PI * 2.0D / grays)
                        + t * 0.028D * (i % 2 == 0 ? 1.0D : -1.0D);
                double len = 11.0D + 5.0D * Math.sin(t * 0.23D + i * 1.9D) + (i % 4) * 1.1D;
                double phase = 0.5D + 0.5D * Math.sin(t * 0.6D + i * 2.1D);
                float alpha = (0.20F + 0.16F * (float) phase) * strength * glow;
                float rr = i % 3 == 0 ? 1.0F : 0.86F;
                float gg = i % 3 == 0 ? 0.28F : (i % 3 == 1 ? 0.52F : 0.20F);
                float bb = i % 3 == 0 ? 0.76F : (i % 3 == 1 ? 0.92F : 1.0F);
                c.groundRay(ground, ang, 3.2D + 0.6D * phase, 3.2D + Math.max(3.0D, len),
                        0.10D, 0.75D + 0.35D * phase, rr, gg, bb, alpha);
            }

            // Crown of vertical flare rays around the base of the pillar.
            Vec3 crown = new Vec3(base.x, base.y + 2.0D, base.z);
            int rays = 18;
            for (int i = 0; i < rays; i++) {
                float ang = (float) Math.toRadians(i * (360.0F / rays) + t * 0.9F);
                float len = 7.0F + 4.0F * (float) Math.sin(t * 0.37D + i * 1.7D) + 2.0F * (i % 3);
                boolean alt = (i & 1) == 0;
                c.ray(crown, ang, 2.2D, 2.2D + len, 0.34D, 0.035D,
                        alt ? 1.0F : 0.76F, alt ? 0.42F : 0.26F, alt ? 0.88F : 1.0F,
                        0.26F * strength * glow);
            }
        }

        // Impact rings the instant the tip hits the ground (age ~8).
        float hitAge = age - 8.0F;
        if (hitAge >= 0.0F && hitAge < 30.0F) {
            float u = hitAge / 30.0F;
            float inv = 1.0F - u;
            float radius = 1.8F + 16.0F * easeOutCubic(u);
            float alpha = 0.58F * inv * inv * strength;
            c.billboardRing(baseGlow, radius, 0.28D + 0.5D * inv, 52, 0.0F, 360.0F,
                    1.0F, 0.80F, 0.96F, alpha);
            c.billboardRing(baseGlow, radius * 0.72F, 0.12D + 0.2D * inv, 44, 0.0F, 360.0F,
                    1.0F, 0.34F, 0.62F, alpha * 0.8F);
            c.groundRing(new Vec3(base.x, base.y + 0.14D, base.z), radius * 0.8F, 0.2D + 0.5D * inv, 52,
                    1.0F, 0.26F, 0.50F, alpha * 0.7F);
            c.softOrb(baseGlow, 2.0D + 9.0D * inv, 1.0F, 0.42F, 0.86F, 0.5F * inv * inv * strength);
        }
        c.end();
    }

    private static void drawBeamLayer(Canvas c, Vec3 bottom, Vec3 top, Vec3 side, double wb, double wt,
                                      float r, float g, float b, float ab, float at, float phase) {
        int segs = 12;
        for (int s = 0; s < segs; s++) {
            double u0 = s / (double) segs;
            double u1 = (s + 1) / (double) segs;
            Vec3 p0 = bottom.lerp(top, u0);
            Vec3 p1 = bottom.lerp(top, u1);
            double w0 = Mth.lerp(u0, wb, wt) * (1.0D + 0.07D * Math.sin(phase + s * 0.9D));
            double w1 = Mth.lerp(u1, wb, wt) * (1.0D + 0.07D * Math.sin(phase + (s + 1) * 0.9D));
            float a0 = Mth.lerp((float) u0, ab, at);
            float a1 = Mth.lerp((float) u1, ab, at);
            c.verticalQuad(p0, p1, side, w0, w1, r, g, b, a0, a1);
        }
    }

    // ------------------------------------------------------------------ 1:50+ residual wind & embers

    private static void drawWindTail(Canvas c, float t) {
        if (t < ExcaliburTimeline.BEAM_END || t > ExcaliburTimeline.END + 3.0F) {
            return;
        }
        float k = smooth01((t - ExcaliburTimeline.BEAM_END) / 14.0F)
                * (1.0F - smooth01((t - (ExcaliburTimeline.END - 14.0F)) / 14.0F));
        if (k <= 0.01F) {
            return;
        }
        Vec3 base = ExcaliburFx.landingPos();
        Vec3 wind = new Vec3(1.0D, 0.0D, 0.35D).normalize();
        Vec3 d1 = c.right.add(c.up).normalize();
        Vec3 d2 = c.right.subtract(c.up).normalize();

        c.begin();
        // Low dust haze drifting off the crater.
        c.softOrb(new Vec3(base.x + 2.0D, base.y + 1.4D, base.z + 0.7D), 7.5D, 0.62F, 0.32F, 0.82F, 0.055F * k);
        c.softOrb(new Vec3(base.x + 5.0D, base.y + 2.2D, base.z + 1.8D), 6.0D, 1.0F, 0.52F, 0.26F, 0.045F * k);

        // World-space wind dust streaks blowing across the landing site.
        int streaks = 26;
        for (int i = 0; i < streaks; i++) {
            double seed = i * 12.9898D;
            double ox = ((Math.sin(seed) * 43758.5453D) % 1.0D + 1.0D) % 1.0D;
            double oz = ((Math.sin(seed * 1.73D) * 24634.6345D) % 1.0D + 1.0D) % 1.0D;
            double oy = ((Math.sin(seed * 2.31D) * 18274.2371D) % 1.0D + 1.0D) % 1.0D;
            double speed = 0.22D + (i % 5) * 0.06D;
            double travel = ((t - 700.0D) * speed + ox * 26.0D) % 26.0D;
            double px = base.x - 13.0D + travel + wind.x * 0.0D;
            double pz = base.z - 9.0D + oz * 18.0D + wind.z * travel * 0.5D;
            double py = base.y + 0.8D + oy * 9.0D + 0.3D * Math.sin(t * 0.15D + i);
            double len = 1.2D + (i % 4) * 0.75D;
            Vec3 a = new Vec3(px, py, pz);
            Vec3 b = a.add(wind.scale(len));
            boolean dip = (i & 1) == 0;
            Vec3[] pts = {dip ? a : b, dip ? b : a};
            double[] hw = {0.035D + 0.02D * (i % 3), 0.035D + 0.02D * (i % 3)};
            float alpha = 0.17F * k * (0.55F + 0.45F * (float) Math.sin(t * 0.17D + i * 1.7D));
            if (i % 3 == 0) {
                c.ribbon(pts, 2, hw, 1.0F, 0.62F, 0.35F, 0.0F, alpha, false);
            } else if (i % 3 == 1) {
                c.ribbon(pts, 2, hw, 0.86F, 0.72F, 1.0F, 0.0F, alpha, false);
            } else {
                c.ribbon(pts, 2, hw, 1.0F, 0.88F, 0.94F, 0.0F, alpha, false);
            }
        }

        // Swirling embers lifting from the scorched path.
        int embers = 46;
        for (int i = 0; i < embers; i++) {
            double ang = i * 2.39996D + t * 0.035D * (i % 2 == 0 ? 1.0D : -0.6D);
            double rr = 1.2D + (i % 11) * 0.95D + 0.5D * Math.sin(t * 0.09D + i * 1.4D);
            double lift = 0.3D + ((i * 0.37D) % 1.0D) * 8.0D + 0.45D * Math.sin(t * 0.11D + i);
            double drift = (t - 700.0D) * (0.045D + (i % 4) * 0.018D);
            Vec3 p = new Vec3(
                    base.x + Math.cos(ang) * rr + wind.x * drift,
                    base.y + lift,
                    base.z + Math.sin(ang) * rr + wind.z * drift
            );
            double size = 0.055D + 0.075D * ((i * 29 % 7) / 6.0D);
            float twinkle = 0.55F + 0.45F * (float) Math.sin(t * 0.3D + i * 2.1D);
            float alpha = 0.52F * k * twinkle;
            int pick = i % 4;
            float cr = 1.0F;
            float cg = pick == 0 ? 0.62F : (pick == 1 ? 0.90F : (pick == 2 ? 0.24F : 0.40F));
            float cb = pick == 0 ? 0.22F : (pick == 1 ? 0.92F : (pick == 2 ? 0.36F : 1.0F));
            c.billboardQuad(p, d1, d2, size, size, cr, cg, cb, alpha);
            c.softOrb(p, size * 2.2D, cr, cg, cb, alpha * 0.35F);
        }
        c.end();
    }

    // ------------------------------------------------------------------ Fate / Excalibur Morgan extras

    /**
     * Normal-blend "ink" pass: black-violet miasma shrouding the charging hand, sooty smoke
     * behind the launched target, the mushrooming dark plume after landing and the black storm
     * pillar/cloud that frames the crimson sky beam. Drawn before the additive pass so the
     * crimson light burns on top of the darkness.
     */
    private static void drawDarkMiasma(Canvas c, float t) {
        if (t < ExcaliburTimeline.AURA_START || t > ExcaliburTimeline.END + 4.0F) {
            return;
        }
        float bodyY = ExcaliburFx.bodyHeight() * 0.48F;
        Vec3 landing = ExcaliburFx.landingPos();
        Vec3 anchor = ExcaliburFx.targetAnchor();
        c.begin();

        // A) Hand / contact miasma.
        if (t < ExcaliburTimeline.LAUNCH + 60.0F) {
            Vec3 center = t < ExcaliburTimeline.CONTACT
                    ? ExcaliburFx.handPos(t)
                    : ExcaliburFx.buttPos(ExcaliburTimeline.CONTACT);
            float env;
            if (t < ExcaliburTimeline.BURST) {
                env = 0.42F * smooth01((t - ExcaliburTimeline.AURA_START) / 34.0F);
            } else if (t < ExcaliburTimeline.CONTACT) {
                env = 0.78F + 0.22F * smooth01((t - ExcaliburTimeline.BURST) / 24.0F);
            } else {
                env = 1.0F - smooth01((t - ExcaliburTimeline.LAUNCH) / 60.0F);
            }
            float kick = t >= ExcaliburTimeline.BURST
                    ? (float) Math.exp(-(t - ExcaliburTimeline.BURST) / 14.0D) : 0.0F;
            float contactKick = t >= ExcaliburTimeline.CONTACT
                    ? (float) Math.exp(-(t - ExcaliburTimeline.CONTACT) / 18.0D) : 0.0F;
            float spread = 0.55F + 0.55F * smooth01((t - ExcaliburTimeline.AURA_START) / 140.0F)
                    + 0.7F * kick + 0.6F * contactKick;
            int puffs = 16;
            for (int i = 0; i < puffs; i++) {
                double ang = i * 2.39996D + t * 0.07D * ((i & 1) == 0 ? 1.0D : -1.0D);
                double rr = spread * (0.35D + 0.75D * ((i * 7) % 11) / 10.0D)
                        + 0.16D * Math.sin(t * 0.21D + i * 1.7D);
                Vec3 p = center.add(c.right.scale(Math.cos(ang) * rr))
                        .add(c.up.scale(Math.sin(ang) * rr * 0.86D));
                double size = 0.36D + 0.22D * (i % 4) + 0.22D * spread
                        + 0.35D * kick + 0.3D * contactKick;
                boolean violet = (i & 1) == 0;
                float r = violet ? 0.10F : 0.22F;
                float b = violet ? 0.20F : 0.06F;
                float alpha = (0.20F + 0.07F * (float) Math.sin(t * 0.19D + i)) * env;
                c.softOrb(p, size, r, 0.0F, b, alpha);
            }
            // Churning dark tendrils spiralling into the palm.
            int tendrils = 6;
            int tn = 9;
            Vec3[] tp = new Vec3[tn];
            double[] thw = new double[tn];
            for (int s = 0; s < tendrils; s++) {
                double base = s * (Math.PI * 2.0D / tendrils)
                        + t * 0.09D * ((s & 1) == 0 ? 1.0D : -1.0D);
                for (int k = 0; k < tn; k++) {
                    double q = k / (double) (tn - 1);
                    double ang = base + q * 1.9D;
                    double rr = (0.35D + 1.15D * q) * (0.75D + 0.5D * spread);
                    tp[k] = center.add(c.right.scale(Math.cos(ang) * rr))
                            .add(c.up.scale(Math.sin(ang) * rr * 0.85D));
                    thw[k] = 0.05D + 0.14D * Math.sin(Math.PI * q);
                }
                c.ribbonFadeEnds(tp, tn, thw, s % 2 == 0 ? 0.07F : 0.16F, 0.0F,
                        s % 2 == 0 ? 0.15F : 0.05F, 0.46F * env);
            }
        }

        // B) Sooty smoke trail + dark shroud during the flight.
        if (t >= ExcaliburTimeline.LAUNCH && t <= ExcaliburTimeline.LAND + 140.0F) {
            float head = t >= ExcaliburTimeline.LAND ? 1.0F : (float) ExcaliburTimeline.flightProgress(t);
            float fade = t <= ExcaliburTimeline.LAND
                    ? 1.0F : Math.max(0.0F, 1.0F - (t - ExcaliburTimeline.LAND) / 140.0F);
            float arc = (float) ExcaliburTimeline.FLIGHT_ARC;
            int trailPuffs = 26;
            for (int i = 0; i < trailPuffs; i++) {
                double phase = (t * 0.0045D + i / (double) trailPuffs) % 1.0D;
                double u = head - phase * 0.66D;
                if (u < 0.0D) {
                    continue;
                }
                double x = Mth.lerp(u, anchor.x, landing.x);
                double z = Mth.lerp(u, anchor.z, landing.z);
                double y = Mth.lerp(u, anchor.y, landing.y) + arc * Math.sin(Math.PI * u) + bodyY;
                double rise = phase * 3.2D;
                double sway = Math.sin(i * 2.3D + t * 0.11D) * (0.5D + phase * 1.2D);
                Vec3 p = new Vec3(x + sway * 0.7D, y + 0.5D + rise, z + sway * 0.5D);
                double size = 0.7D + 1.5D * phase + 0.4D * (i % 4);
                float q = (float) (1.0D - phase);
                float alpha = (0.22F * fade * q * q + 0.05F * fade);
                c.softOrb(p, size, i % 3 == 0 ? 0.20F : 0.07F, 0.0F,
                        i % 3 == 0 ? 0.07F : 0.14F, alpha);
            }
            if (t < ExcaliburTimeline.LAND + 24.0F) {
                float hf = t <= ExcaliburTimeline.LAND ? 1.0F
                        : Math.max(0.0F, 1.0F - (t - ExcaliburTimeline.LAND) / 24.0F);
                Vec3 tp = ExcaliburFx.targetPos(t);
                Vec3 cc = new Vec3(tp.x, tp.y + bodyY, tp.z);
                for (int i = 0; i < 6; i++) {
                    double ang = i * 1.0472D + t * 0.17D;
                    double rr = 1.0D + 0.5D * Math.sin(t * 0.23D + i);
                    Vec3 p = cc.add(c.right.scale(Math.cos(ang) * rr))
                            .add(c.up.scale(Math.sin(ang) * rr * 0.8D));
                    c.softOrb(p, 0.95D + 0.25D * (i % 3), i % 2 == 0 ? 0.10F : 0.20F, 0.0F,
                            i % 2 == 0 ? 0.17F : 0.05F, 0.22F * hf);
                }
            }
        }

        // C) Black-crimson mushroom plume after landing.
        if (t >= ExcaliburTimeline.LAND && t <= ExcaliburTimeline.LAND + 150.0F) {
            float age = t - ExcaliburTimeline.LAND;
            float rise = smooth01(age / 26.0F);
            float fade = 1.0F - smooth01((age - 55.0F) / 95.0F);
            if (fade > 0.01F && rise > 0.01F) {
                int stem = 12;
                for (int i = 0; i < stem; i++) {
                    double q = i / (double) (stem - 1);
                    double y = landing.y + 0.8D + q * (3.0D + 11.0D * rise);
                    double swayX = Math.sin(age * 0.09D + q * 4.0D) * (0.4D + 1.4D * q);
                    double swayZ = Math.cos(age * 0.08D + q * 3.3D) * (0.4D + 1.4D * q);
                    Vec3 p = new Vec3(landing.x + swayX, y, landing.z + swayZ);
                    double size = (1.9D + 0.5D * q) * (0.55D + 0.55D * rise);
                    boolean hotCol = q > 0.55D;
                    c.softOrb(p, size, hotCol ? 0.21F : 0.08F, 0.0F, hotCol ? 0.07F : 0.13F, 0.22F * fade);
                }
                int cap = 14;
                double capY = landing.y + 2.6D + 11.5D * rise;
                double capR = 1.2D + 4.6D * rise + 0.4D * Math.sin(age * 0.1D);
                for (int i = 0; i < cap; i++) {
                    double ang = i * (Math.PI * 2.0D / cap)
                            + age * 0.012D * ((i & 1) == 0 ? 1.0D : -1.0D);
                    double rr = capR * (0.55D + 0.5D * ((i * 5) % 7) / 6.0D);
                    Vec3 p = new Vec3(landing.x + Math.cos(ang) * rr,
                            capY + 0.7D * Math.sin(i * 1.7D + age * 0.07D),
                            landing.z + Math.sin(ang) * rr);
                    double size = 2.1D + 0.6D * (i % 3) + 0.8D * rise;
                    c.softOrb(p, size, i % 3 == 0 ? 0.22F : 0.08F, 0.0F,
                            i % 3 == 0 ? 0.07F : 0.14F, 0.20F * fade);
                }
            }
        }

        // D) Black storm pillar + eclipse cloud framing the crimson sky beam.
        if (t >= ExcaliburTimeline.BEAM_START && t <= ExcaliburTimeline.BEAM_END + 20.0F) {
            float age = t - ExcaliburTimeline.BEAM_START;
            float strength = smooth01(age / 3.0F) * (t > ExcaliburTimeline.BEAM_END
                    ? 1.0F - smooth01((t - ExcaliburTimeline.BEAM_END) / 18.0F) : 1.0F);
            if (strength > 0.01F) {
                Vec3 bottom = new Vec3(landing.x, landing.y + 1.0D, landing.z);
                double height = 150.0D;
                double swayX = Math.sin(t * 0.045D) * 2.3D + Math.sin(t * 0.11D) * 0.9D;
                double swayZ = Math.cos(t * 0.038D) * 2.1D + Math.cos(t * 0.09D) * 0.7D;
                Vec3 top = new Vec3(landing.x + swayX, landing.y + height, landing.z + swayZ);
                Vec3 side1 = horizontalSide(c.right);
                Vec3 side2 = rotateY(side1, 45.0F);
                Vec3 side3 = rotateY(side1, 90.0F);
                Vec3 side4 = rotateY(side1, 135.0F);
                double[][] dark = {
                        {27.0D, 33.0D, 0.12D, 0.060D},
                        {20.5D, 25.0D, 0.15D, 0.070D},
                };
                for (double[] layer : dark) {
                    float ab = (float) layer[2] * strength;
                    float at = (float) layer[3] * strength;
                    drawBeamLayer(c, bottom, top, side1, layer[0], layer[1], 0.06F, 0.0F, 0.10F, ab, at, t * 0.33F);
                    drawBeamLayer(c, bottom, top, side3, layer[0] * 0.92D, layer[1] * 0.92D,
                            0.06F, 0.0F, 0.10F, ab * 0.8F, at * 0.8F, t * 0.33F + 1.7F);
                    drawBeamLayer(c, bottom, top, side2, layer[0] * 0.88D, layer[1] * 0.88D,
                            0.15F, 0.0F, 0.05F, ab * 0.8F, at * 0.8F, t * 0.33F + 3.1F);
                    drawBeamLayer(c, bottom, top, side4, layer[0] * 0.88D, layer[1] * 0.88D,
                            0.15F, 0.0F, 0.05F, ab * 0.8F, at * 0.8F, t * 0.33F + 4.3F);
                }
                int cloud = 16;
                for (int i = 0; i < cloud; i++) {
                    double ang = i * (Math.PI * 2.0D / cloud)
                            + t * 0.012D * ((i & 1) == 0 ? 1.0D : -1.0D);
                    double rr = (i % 3 == 0 ? 4.0D : 11.0D) * (0.8D + 0.35D * ((i * 3) % 5) / 4.0D);
                    Vec3 p = new Vec3(top.x + Math.cos(ang) * rr,
                            top.y - 4.0D + 4.5D * Math.sin(i * 1.3D + t * 0.05D),
                            top.z + Math.sin(ang) * rr);
                    c.softOrb(p, 10.0D + 4.5D * (i % 4), i % 2 == 0 ? 0.10F : 0.22F, 0.0F,
                            i % 2 == 0 ? 0.18F : 0.06F, 0.22F * strength);
                }
                c.softOrb(top.add(0.0D, -3.0D, 0.0D), 21.0D, 0.04F, 0.0F, 0.08F, 0.40F * strength);
                int haze = 12;
                for (int i = 0; i < haze; i++) {
                    double ang = i * (Math.PI * 2.0D / haze) + t * 0.02D;
                    double rr = 9.5D + 4.5D * Math.sin(i * 1.9D + t * 0.07D);
                    Vec3 p = new Vec3(landing.x + Math.cos(ang) * rr,
                            landing.y + 2.2D + 1.4D * Math.sin(i * 2.3D),
                            landing.z + Math.sin(ang) * rr);
                    c.softOrb(p, 4.6D + 1.6D * (i % 3), i % 2 == 0 ? 0.08F : 0.18F, 0.0F,
                            i % 2 == 0 ? 0.13F : 0.05F, 0.19F * strength);
                }
            }
        }

        // E) Residual black smoke drifting off the crater after the beam ends.
        if (t >= ExcaliburTimeline.BEAM_END) {
            float k = smooth01((t - ExcaliburTimeline.BEAM_END) / 14.0F)
                    * (1.0F - smooth01((t - (ExcaliburTimeline.END - 14.0F)) / 14.0F));
            if (k > 0.01F) {
                float dt = t - ExcaliburTimeline.BEAM_END;
                for (int i = 0; i < 8; i++) {
                    double ang = i * 0.7854D + 0.4D;
                    double rr = 4.0D + 2.0D * (i % 4) + dt * 0.035D;
                    Vec3 p = new Vec3(landing.x + Math.cos(ang) * rr,
                            landing.y + 2.2D + (i % 3) * 1.6D + dt * 0.05D,
                            landing.z + Math.sin(ang) * rr);
                    c.softOrb(p, 3.4D + 0.7D * (i % 3), i % 2 == 0 ? 0.10F : 0.20F, 0.0F,
                            i % 2 == 0 ? 0.13F : 0.06F, 0.16F * k);
                }
            }
        }
        c.end();
    }

    /**
     * Additive Fate-style charge effects on top of the generic hand aura: the Morgan crest
     * (rotating broken crimson/violet rings, radial ticks and diamond runes), inward-pulled
     * energy threads, spiral sparks and jagged crimson arcs around the slow-motion contact.
     */
    private static void drawFateCharge(Canvas c, float t) {
        if (t < ExcaliburTimeline.AURA_START || t > 315.0F) {
            return;
        }
        float early = smooth01((t - ExcaliburTimeline.AURA_START) / 40.0F) * 0.42F;
        float post;
        if (t < ExcaliburTimeline.BURST) {
            post = 0.0F;
        } else if (t < ExcaliburTimeline.SWING_START) {
            post = 0.74F + 0.26F * smooth01((t - ExcaliburTimeline.BURST) / 18.0F);
        } else if (t < ExcaliburTimeline.CONTACT) {
            post = 0.90F + 0.10F * ((t - ExcaliburTimeline.SWING_START) / 40.0F);
        } else if (t < ExcaliburTimeline.LAUNCH) {
            post = 1.0F;
        } else {
            post = 1.0F - smooth01((t - ExcaliburTimeline.LAUNCH) / 60.0F);
        }
        float level = Math.max(early, post);
        if (level <= 0.015F) {
            return;
        }
        boolean onButt = t >= ExcaliburTimeline.CONTACT;
        Vec3 center = onButt ? ExcaliburFx.buttPos(ExcaliburTimeline.CONTACT) : ExcaliburFx.handPos(t);
        float crestFade = t < ExcaliburTimeline.LAUNCH
                ? 1.0F : Math.max(0.0F, 1.0F - (t - ExcaliburTimeline.LAUNCH) / 55.0F);
        Vec3 d1 = c.right.add(c.up).normalize();
        Vec3 d2 = c.right.subtract(c.up).normalize();
        double baseR = 0.55D + 0.55D * smooth01((t - ExcaliburTimeline.AURA_START) / 110.0F);

        c.begin();

        // 1:20 burst and 1:24 contact shock rings.
        if (t >= ExcaliburTimeline.BURST && t < ExcaliburTimeline.BURST + 20.0F) {
            float u = (t - ExcaliburTimeline.BURST) / 20.0F;
            float inv = 1.0F - u;
            double radius = 0.45D + 4.4D * easeOutCubic(u);
            c.billboardRing(center, radius, 0.16D + 0.42D * inv, 42, 0.0F, 360.0F, 1.0F, 0.10F, 0.24F, 0.60F * inv * inv);
            c.billboardRing(center, radius * 0.76D, 0.10D + 0.22D * inv, 36, 0.0F, 360.0F, 1.0F, 0.52F, 0.78F, 0.52F * inv * inv);
        }
        if (t >= ExcaliburTimeline.CONTACT && t < ExcaliburTimeline.CONTACT + 22.0F) {
            float u = (t - ExcaliburTimeline.CONTACT) / 22.0F;
            float inv = 1.0F - u;
            double radius = 0.5D + 4.8D * easeOutCubic(u);
            c.billboardRing(center, radius, 0.18D + 0.46D * inv, 44, 0.0F, 360.0F, 1.0F, 0.92F, 0.98F, 0.68F * inv * inv);
            c.billboardRing(center, radius * 0.72D, 0.12D + 0.28D * inv, 38, 0.0F, 360.0F, 1.0F, 0.14F, 0.34F, 0.60F * inv * inv);
        }

        // Morgan crest: rotating broken rings, spoke ticks and diamond runes.
        if (t >= ExcaliburTimeline.BURST && crestFade > 0.01F) {
            float spin = t * 2.3F;
            float env = level * crestFade;
            double r1 = (1.10D + 0.42D * level) * (baseR / 0.72D);
            double r2 = r1 * 1.42D;
            double r3 = r1 * 1.86D;
            c.billboardRing(center, r1, 0.030D + 0.020D * level, 36, 0.0F, 360.0F, 1.0F, 0.12F, 0.26F, 0.34F * env);
            double pulseR2 = r2 * (1.0D + 0.025D * Math.sin(t * 0.4D));
            for (int i = 0; i < 6; i++) {
                c.billboardRing(center, pulseR2, 0.055D + 0.030D * level, 10, spin * 1.6F + i * 60.0F, 36.0F,
                        1.0F, i % 2 == 0 ? 0.12F : 0.26F, i % 2 == 0 ? 0.30F : 0.72F, 0.52F * env);
            }
            for (int i = 0; i < 12; i++) {
                c.billboardRing(center, r3, 0.036D + 0.020D * level, 6, -spin * 1.15F + i * 30.0F, 17.0F,
                        0.78F, 0.26F, 1.0F, 0.36F * env);
            }
            for (int i = 0; i < 8; i++) {
                float ang = spin * 15.0F + i * 45.0F;
                c.billboardRing(center, pulseR2 * 1.10D, 0.030D, 4, ang, 4.0F, 1.0F, 0.84F, 0.96F, 0.48F * env);
                double a = Math.toRadians(ang);
                Vec3 p = center.add(c.right.scale(Math.cos(a) * r3 * 1.06D)).add(c.up.scale(Math.sin(a) * r3 * 0.92D));
                c.billboardQuad(p, d1, d2, 0.085D + 0.04D * Math.sin(t * 0.45D + i), 0.085D, 1.0F,
                        i % 2 == 0 ? 0.52F : 0.18F, i % 2 == 0 ? 0.82F : 0.42F, 0.58F * env);
            }
        }

        // Energy drawn inward in crimson/magenta threads.
        int inflow = t < ExcaliburTimeline.BURST ? 12 : 28;
        double flowMax = 3.4D + 2.0D * level + 0.3D * Math.sin(t * 0.27D);
        for (int i = 0; i < inflow; i++) {
            double phase = (t * (0.032D + (i % 3) * 0.007D) + i * 0.61803D) % 1.0D;
            double ang = i * 2.39996D + t * 0.09D * ((i & 1) == 0 ? 1.0D : -1.0D) + phase * 0.9D;
            double r = flowMax * (1.0D - phase) * (1.0D - 0.22D * phase);
            if (r < 0.18D) {
                continue;
            }
            double len = 0.22D + 0.62D * (1.0D - phase);
            float a = (float) Math.pow(1.0D - phase, 1.5D) * 0.56F * level;
            int pick = i % 5;
            float gg = pick == 0 ? 0.10F : (pick == 1 ? 0.26F : (pick == 2 ? 0.16F : (pick == 3 ? 0.62F : 0.88F)));
            float bb = pick == 0 ? 0.24F : (pick == 1 ? 0.64F : (pick == 2 ? 0.94F : (pick == 3 ? 0.88F : 0.96F)));
            c.ray(center, (float) ang, r, r + len, 0.014D + 0.016D * (1.0D - phase), 0.003D, 1.0F, gg, bb, a);
        }

        // Spiralling sparks falling into the palm / impact.
        int sparks = 24;
        for (int i = 0; i < sparks; i++) {
            double phase = (t * (0.040D + (i % 4) * 0.008D) + i * 0.371D) % 1.0D;
            double rr = flowMax * 0.92D * Math.pow(1.0D - phase, 1.25D);
            double ang = i * 2.39996D + phase * 3.4D * ((i & 1) == 0 ? 1.0D : -1.0D) + t * 0.05D;
            Vec3 p = center.add(c.right.scale(Math.cos(ang) * rr)).add(c.up.scale(Math.sin(ang) * rr * 0.86D));
            double size = 0.035D + 0.050D * (i % 3) + 0.025D * (1.0D - phase);
            float a = (float) Math.pow(Math.max(0.0D, Math.sin(Math.PI * phase)), 0.6D) * 0.62F * level;
            int pick = i % 4;
            float cg = pick == 0 ? 0.10F : (pick == 1 ? 0.24F : (pick == 2 ? 0.62F : 0.86F));
            float cb = pick == 0 ? 0.24F : (pick == 1 ? 0.66F : (pick == 2 ? 0.90F : 0.96F));
            c.billboardQuad(p, d1, d2, size, size, 1.0F, cg, cb, a);
        }

        // Jagged crimson arcs snapping around the contact point during the slow-motion hold.
        if (t >= ExcaliburTimeline.CONTACT && t < ExcaliburTimeline.LAUNCH + 40.0F) {
            float boltFade = t < ExcaliburTimeline.LAUNCH
                    ? 1.0F : Math.max(0.0F, 1.0F - (t - ExcaliburTimeline.LAUNCH) / 40.0F);
            long flick = (long) Math.floor(t * 0.7D);
            int bolts = 8;
            int bn = 9;
            Vec3[] bp = new Vec3[bn];
            double[] bw = new double[bn];
            for (int b = 0; b < bolts; b++) {
                double seed = b * 9.13D + flick * 2.71D;
                double ang = b * (Math.PI * 2.0D / bolts) + t * 0.05D * ((b & 1) == 0 ? 1.0D : -1.0D);
                double reach = 1.2D + 1.7D * (0.5D + 0.5D * Math.sin(seed * 1.7D));
                double baseAng = ang + 0.25D * Math.sin(seed * 2.3D);
                for (int k = 0; k < bn; k++) {
                    double q = k / (double) (bn - 1);
                    double r = 0.24D + reach * q;
                    double jag = Math.sin(k * 3.1D + seed * 5.3D) * 0.22D * q;
                    double a2 = baseAng + 0.5D * q * (b % 2 == 0 ? 1.0D : -1.0D);
                    bp[k] = center.add(c.right.scale(Math.cos(a2) * r - Math.sin(a2) * jag))
                            .add(c.up.scale((Math.sin(a2) * r + Math.cos(a2) * jag) * 0.86D));
                    bw[k] = 0.012D + 0.052D * Math.sin(Math.PI * q);
                }
                float a = (0.38F + 0.28F * (float) Math.abs(Math.sin(seed * 3.1D))) * boltFade;
                if (b % 3 == 0) {
                    c.ribbonFadeEnds(bp, bn, bw, 1.0F, 0.10F, 0.24F, a);
                } else if (b % 3 == 1) {
                    c.ribbonFadeEnds(bp, bn, bw, 1.0F, 0.28F, 0.62F, a);
                } else {
                    c.ribbonFadeEnds(bp, bn, bw, 1.0F, 0.74F, 0.90F, a);
                }
            }
        }
        c.end();
    }

    /**
     * Extra Fate-style flight VFX: launch shock rings, sonic-boom bubbles along the trajectory,
     * crackling crimson lightning braided through the comet trail and world-space speed streaks.
     */
    private static void drawFateFlight(Canvas c, float t) {
        if (t < ExcaliburTimeline.LAUNCH || t > ExcaliburTimeline.LAND + 90.0F) {
            return;
        }
        float fade = t <= ExcaliburTimeline.LAND ? 1.0F : Math.max(0.0F, 1.0F - (t - ExcaliburTimeline.LAND) / 90.0F);
        Vec3 start = ExcaliburFx.targetAnchor();
        Vec3 land = ExcaliburFx.landingPos();
        float bodyY = ExcaliburFx.bodyHeight() * 0.48F;
        float head = t >= ExcaliburTimeline.LAND ? 1.0F : (float) ExcaliburTimeline.flightProgress(t);
        Vec3 side = new Vec3(-(land.z - start.z), 0.0D, land.x - start.x);
        side = side.lengthSqr() > 1.0E-6D ? side.normalize() : new Vec3(1.0D, 0.0D, 0.0D);
        c.begin();

        // Launch shock ring at the attacker-side anchor.
        float launchAge = t - ExcaliburTimeline.LAUNCH;
        if (launchAge >= 0.0F && launchAge < 30.0F) {
            Vec3 origin = flightPoint(start, land, bodyY, 0.0D, 0.0D);
            float u = launchAge / 30.0F;
            float inv = 1.0F - u;
            double radius = 0.5D + 5.6D * easeOutCubic(u);
            c.billboardRing(origin, radius, 0.10D + 0.35D * inv, 36, 0.0F, 360.0F, 1.0F, 0.10F, 0.24F, 0.55F * inv * inv);
            c.billboardRing(origin, radius * 0.72D, 0.07D + 0.18D * inv, 30, 0.0F, 360.0F, 1.0F, 0.55F, 0.78F, 0.50F * inv * inv);
            c.groundRing(new Vec3(origin.x, origin.y - bodyY + 0.12D, origin.z), radius * 1.05D,
                    0.12D + 0.30D * inv, 36, 1.0F, 0.20F, 0.42F, 0.42F * inv * inv);
        }

        // Sonic-boom bubbles left along the trajectory.
        double[] stops = {0.16D, 0.34D, 0.53D, 0.72D, 0.88D};
        for (int s = 0; s < stops.length; s++) {
            float hitT = flightTimeForU(stops[s]);
            float age = t - hitT;
            if (age < 0.0F || age >= 30.0F) {
                continue;
            }
            float u = age / 30.0F;
            float inv = 1.0F - u;
            Vec3 p = flightPoint(start, land, bodyY, stops[s], 0.0D);
            double radius = 0.6D + (4.2D + s * 0.5D) * easeOutCubic(u);
            boolean warm = (s & 1) == 0;
            c.billboardRing(p, radius, 0.08D + 0.24D * inv, 30, 0.0F, 360.0F, 1.0F,
                    warm ? 0.12F : 0.45F, warm ? 0.26F : 0.80F, 0.44F * inv * inv);
            c.billboardRing(p, radius * 0.68D, 0.06D + 0.12D * inv, 24, 0.0F, 360.0F,
                    1.0F, 0.78F, 0.92F, 0.34F * inv * inv);
            c.groundRing(new Vec3(p.x, p.y - bodyY + 0.12D, p.z), radius * 0.9D,
                    0.12D + 0.20D * inv, 30, 1.0F, 0.24F, 0.46F, 0.34F * inv * inv);
        }

        // Jagged crimson lightning braided through the comet trail.
        long flick = (long) Math.floor(t * 0.75D);
        int trailBolts = 4;
        int bn = 16;
        Vec3[] bp = new Vec3[bn];
        double[] bw = new double[bn];
        for (int b = 0; b < trailBolts; b++) {
            double seed = b * 13.71D + flick * 2.37D;
            double span = 0.26D + 0.16D * ((b * 3) % 4) / 3.0D;
            double endU = Math.min(head, 1.0F);
            double startU = Math.max(0.0D, endU - span);
            if (endU - startU < 0.02D) {
                continue;
            }
            for (int k = 0; k < bn; k++) {
                double q = k / (double) (bn - 1);
                double u = startU + (endU - startU) * q;
                double jitterLat = Math.sin(k * 3.3D + seed * 4.1D) * (0.45D + 1.5D * q) * (0.6D + 0.4D * Math.sin(seed));
                double jitterY = Math.cos(k * 4.7D + seed * 2.9D) * (0.35D + 1.2D * q);
                bp[k] = flightPoint(start, land, bodyY, u, jitterY).add(side.scale(jitterLat));
                bw[k] = 0.035D + 0.085D * Math.sin(Math.PI * q);
            }
            if (b % 3 == 0) {
                c.ribbonFadeEnds(bp, bn, bw, 1.0F, 0.10F, 0.24F, 0.52F * fade);
            } else if (b % 3 == 1) {
                c.ribbonFadeEnds(bp, bn, bw, 1.0F, 0.30F, 0.68F, 0.50F * fade);
            } else {
                c.ribbonFadeEnds(bp, bn, bw, 1.0F, 0.72F, 0.90F, 0.48F * fade);
            }
        }

        // World-space speed streaks racing along the flight path.
        int streaks = 26;
        double[] shw = {0.020D, 0.012D};
        for (int i = 0; i < streaks; i++) {
            double phase = (t * (0.055D + (i % 4) * 0.012D) + i * 0.137D) % 1.0D;
            double u = head - phase * 0.62D;
            if (u < 0.02D || u > 1.0D) {
                continue;
            }
            double lat = (i % 2 == 0 ? 1.0D : -1.0D) * (0.7D + 2.4D * ((i * 7) % 13) / 12.0D);
            double yo = Math.sin(i * 2.1D + t * 0.17D) * 0.9D;
            double uTail = Math.max(0.0D, u - (0.05D + 0.055D * (i % 3)));
            if (head - uTail > 0.66D) {
                continue;
            }
            Vec3 hp = flightPoint(start, land, bodyY, u, yo).add(side.scale(lat));
            Vec3 tp = flightPoint(start, land, bodyY, uTail, yo * 0.85D).add(side.scale(lat * 1.12D));
            Vec3[] sp = {tp, hp};
            int pick = i % 4;
            float cg = pick == 0 ? 0.10F : (pick == 1 ? 0.26F : (pick == 2 ? 0.60F : 0.88F));
            float cb = pick == 0 ? 0.24F : (pick == 1 ? 0.62F : (pick == 2 ? 0.92F : 0.98F));
            c.ribbon(sp, 2, shw, 1.0F, cg, cb, 0.05F * fade, 0.50F * fade, false);
        }
        c.end();
    }

    private static Vec3 flightPoint(Vec3 start, Vec3 land, double bodyY, double u, double yOffset) {
        double q = Mth.clamp(u, 0.0D, 1.0D);
        double arc = ExcaliburTimeline.FLIGHT_ARC * Math.sin(Math.PI * q);
        return new Vec3(Mth.lerp(q, start.x, land.x), Mth.lerp(q, start.y, land.y) + arc + bodyY + yOffset,
                Mth.lerp(q, start.z, land.z));
    }

    private static float flightTimeForU(double target) {
        double lo = ExcaliburTimeline.LAUNCH;
        double hi = ExcaliburTimeline.LAND;
        for (int i = 0; i < 18; i++) {
            double mid = (lo + hi) * 0.5D;
            if (ExcaliburTimeline.flightProgress(mid) < target) {
                lo = mid;
            } else {
                hi = mid;
            }
        }
        return (float) ((lo + hi) * 0.5D);
    }

    /**
     * Extra Fate-style impact VFX: colossal outer shock rings, a web of glowing crimson
     * fissures across the terrain, crimson-black energy spires, branching lightning and a
     * burning core bloom over the crater.
     */
    private static void drawFateLanding(Canvas c, float t) {
        if (t < ExcaliburTimeline.LAND || t > ExcaliburTimeline.LAND + 120.0F) {
            return;
        }
        float age = t - ExcaliburTimeline.LAND;
        float fade = Math.max(0.0F, 1.0F - age / 110.0F);
        if (fade <= 0.01F) {
            return;
        }
        Vec3 base = ExcaliburFx.landingPos();
        c.begin();

        // Colossal outer shock rings sweeping across the terrain.
        for (int k = 0; k < 2; k++) {
            float a = age - k * 5.0F;
            if (a < 4.0F || a >= 44.0F) {
                continue;
            }
            float u = (a - 4.0F) / 40.0F;
            float inv = 1.0F - u;
            double radius = 6.0D + (k == 0 ? 34.0D : 26.0D) * easeOutCubic(u);
            Vec3 ground = new Vec3(base.x, base.y + 0.14D + k * 0.03D, base.z);
            c.groundRing(ground, radius, 0.20D + 0.65D * inv, 72, 1.0F,
                    k == 0 ? 0.10F : 0.34F, k == 0 ? 0.26F : 0.86F, 0.40F * inv * inv);
            c.groundRing(ground, radius * 0.93D, 0.08D + 0.20D * inv, 60, 1.0F, 0.72F, 0.90F, 0.28F * inv * inv);
        }

        // Glowing fissure web cracking outward from the crater.
        int cracks = 16;
        float grow = easeOutCubic(Mth.clamp(age / 16.0F, 0.0F, 1.0F));
        int cn = 11;
        Vec3[] cp = new Vec3[cn];
        double[] chwOuter = new double[cn];
        double[] chwCore = new double[cn];
        for (int b = 0; b < cracks; b++) {
            double seed = b * 7.13D + 1.9D;
            double ang = b * (Math.PI * 2.0D / cracks) + Math.sin(seed * 2.3D) * 0.16D;
            double len = (9.0D + 13.0D * ((b * 5) % 7) / 6.0D) * grow;
            if (len < 0.6D) {
                continue;
            }
            Vec3 dir = new Vec3(Math.cos(ang), 0.0D, Math.sin(ang));
            Vec3 perp = new Vec3(-dir.z, 0.0D, dir.x);
            for (int k = 0; k < cn; k++) {
                double q = k / (double) (cn - 1);
                double r = 0.7D + len * q;
                double jag = Math.sin(k * 2.9D + seed * 3.7D) * 0.9D * q + Math.sin(k * 5.3D + seed) * 0.35D * q;
                cp[k] = new Vec3(base.x + dir.x * r + perp.x * jag, base.y + 0.10D + 0.10D * q,
                        base.z + dir.z * r + perp.z * jag);
                double w = Math.sin(Math.PI * Math.min(1.0D, q * 1.15D));
                chwOuter[k] = (0.16D + 0.38D * w) * (0.55D + 0.45D * grow);
                chwCore[k] = (0.05D + 0.13D * w) * (0.55D + 0.45D * grow);
            }
            boolean warm = (b & 1) == 0;
            c.ribbonFadeEnds(cp, cn, chwOuter, 1.0F, warm ? 0.08F : 0.18F, warm ? 0.22F : 0.72F, 0.34F * fade);
            c.ribbonFadeEnds(cp, cn, chwCore, 1.0F, 0.78F, 0.92F, 0.36F * fade);
        }

        // Crimson-black energy spires erupting from the rim.
        float spireEnv = (float) Math.exp(-age / 34.0D) * Math.min(1.0F, age / 4.0F);
        if (spireEnv > 0.02F) {
            int spires = 12;
            int sn = 9;
            Vec3[] spts = new Vec3[sn];
            double[] shw = new double[sn];
            for (int i = 0; i < spires; i++) {
                double ang = i * (Math.PI * 2.0D / spires) + 0.37D;
                double rr = 2.0D + 4.6D * ((i * 5) % 7) / 6.0D;
                Vec3 foot = new Vec3(base.x + Math.cos(ang) * rr, base.y + 0.15D, base.z + Math.sin(ang) * rr);
                double h = (4.5D + 6.5D * ((i * 3) % 5) / 4.0D) * (0.5D + 0.5D * smooth01(age / 9.0F));
                double bendA = i * 1.7D + age * 0.05D;
                for (int k = 0; k < sn; k++) {
                    double q = k / (double) (sn - 1);
                    double wob = Math.sin(q * 5.0D + i * 2.1D + age * 0.13D) * 0.55D * q;
                    spts[k] = new Vec3(foot.x + Math.cos(bendA) * wob, foot.y + h * q, foot.z + Math.sin(bendA) * wob);
                    shw[k] = (0.34D * Math.sin(Math.PI * q) + 0.03D) * (1.0D - 0.35D * q);
                }
                boolean warm = (i & 1) == 0;
                c.ribbonFadeEnds(spts, sn, shw, 1.0F, warm ? 0.10F : 0.30F, warm ? 0.28F : 0.72F, 0.30F * spireEnv);
                for (int k = 0; k < sn; k++) {
                    shw[k] *= 0.36D;
                }
                c.ribbonFadeEnds(spts, sn, shw, 1.0F, 0.80F, 0.93F, 0.30F * spireEnv);
            }
        }

        // Branching crimson lightning arcing out of the impact.
        if (age < 22.0F) {
            long flick = (long) Math.floor(t * 0.9D);
            int bolts = 8;
            int bn = 10;
            Vec3[] bp = new Vec3[bn];
            double[] bw = new double[bn];
            for (int b = 0; b < bolts; b++) {
                double seed = b * 11.3D + flick * 3.7D;
                double ang = b * (Math.PI * 2.0D / bolts) + Math.sin(seed) * 0.35D;
                double reach = 6.0D + 9.0D * (0.5D + 0.5D * Math.sin(seed * 2.1D));
                double peak = 2.0D + 5.5D * (0.5D + 0.5D * Math.cos(seed * 1.3D));
                Vec3 dir = new Vec3(Math.cos(ang), 0.0D, Math.sin(ang));
                for (int k = 0; k < bn; k++) {
                    double q = k / (double) (bn - 1);
                    double out = reach * q;
                    double up = peak * Math.sin(Math.PI * q * 0.85D) + Math.sin(k * 4.3D + seed * 2.7D) * 0.7D * q;
                    double sideways = Math.sin(k * 3.1D + seed * 5.1D) * q;
                    bp[k] = new Vec3(base.x + dir.x * out - dir.z * sideways, base.y + 0.8D + up,
                            base.z + dir.z * out + dir.x * sideways);
                    bw[k] = 0.03D + 0.11D * Math.sin(Math.PI * q);
                }
                float alpha = 0.55F * (1.0F - age / 22.0F);
                if (b % 3 == 0) {
                    c.ribbonFadeEnds(bp, bn, bw, 1.0F, 0.10F, 0.24F, alpha);
                } else if (b % 3 == 1) {
                    c.ribbonFadeEnds(bp, bn, bw, 1.0F, 0.30F, 0.64F, alpha);
                } else {
                    c.ribbonFadeEnds(bp, bn, bw, 1.0F, 0.80F, 0.94F, alpha);
                }
            }
        }

        // Burned-in core bloom over the crater.
        float core = (float) Math.exp(-age / 20.0D);
        c.softOrb(new Vec3(base.x, base.y + 0.8D, base.z), 4.5D + 5.0D * core, 1.0F, 0.12F, 0.30F, 0.20F * fade + 0.30F * core * fade);
        c.softOrb(new Vec3(base.x, base.y + 0.6D, base.z), 2.6D + 2.2D * core, 1.0F, 0.55F, 0.82F, 0.26F * fade);
        c.end();
    }

    /**
     * Extra Fate-style sky-beam VFX: an eclipse halo crowning the pillar, jagged crimson /
     * violet storm lightning lashing out of the column, a storm of ground fissures racing
     * across the crater and flame-like crimson updraft tongues spiralling up the pillar.
     */
    private static void drawFateBeam(Canvas c, float t) {
        if (t < ExcaliburTimeline.BEAM_START || t > ExcaliburTimeline.BEAM_END + 20.0F) {
            return;
        }
        float age = t - ExcaliburTimeline.BEAM_START;
        float strength = smooth01(age / 3.0F) * (t > ExcaliburTimeline.BEAM_END
                ? 1.0F - smooth01((t - ExcaliburTimeline.BEAM_END) / 18.0F) : 1.0F);
        if (strength <= 0.01F) {
            return;
        }
        Vec3 base = ExcaliburFx.landingPos();
        Vec3 bottom = new Vec3(base.x, base.y + 1.0D, base.z);
        double height = 150.0D;
        double swayX = Math.sin(t * 0.045D) * 2.3D + Math.sin(t * 0.11D) * 0.9D;
        double swayZ = Math.cos(t * 0.038D) * 2.1D + Math.cos(t * 0.09D) * 0.7D;
        Vec3 top = new Vec3(base.x + swayX, base.y + height, base.z + swayZ);
        float pulse = 0.86F + 0.10F * (float) Math.sin(t * 0.5D) + 0.06F * (float) Math.sin(t * 1.3D);
        long flick = (long) Math.floor(t * 0.55D);
        c.begin();

        // Eclipse halo crowning the summit of the pillar.
        if (age >= 2.0F) {
            float crown = smooth01((age - 2.0F) / 8.0F);
            double haloR = 17.0D + 2.2D * Math.sin(t * 0.21D);
            c.billboardRing(top, haloR, 1.25D + 0.35D * pulse, 64, 0.0F, 360.0F, 1.0F, 0.10F, 0.26F, 0.36F * crown * strength);
            c.billboardRing(top, haloR * 0.80D, 0.55D, 56, 0.0F, 360.0F, 1.0F, 0.38F, 0.68F, 0.32F * crown * strength);
            c.billboardRing(top, haloR * 1.14D, 0.34D, 60, t * 22.0F, 300.0F, 0.86F, 0.24F, 1.0F, 0.30F * crown * strength);
            c.softOrb(top, 11.0D + 1.5D * pulse, 1.0F, 0.10F, 0.26F, 0.42F * crown * strength);
            c.softOrb(top, 6.5D, 1.0F, 0.55F, 0.80F, 0.40F * crown * strength);
            c.softOrb(top, 3.0D, 1.0F, 0.92F, 0.98F, 0.48F * crown * strength);
            for (int i = 0; i < 8; i++) {
                float ang = (float) Math.toRadians(i * 45.0F + t * 1.2F);
                float len = 12.0F + 8.0F * (float) Math.abs(Math.sin(t * 0.31D + i * 1.7D));
                c.ray(top, ang, 2.5D, 2.5D + len, 0.50D, 0.02D,
                        i % 2 == 0 ? 1.0F : 0.86F, i % 2 == 0 ? 0.12F : 0.26F, i % 2 == 0 ? 0.26F : 0.94F,
                        0.34F * crown * strength);
            }
        }

        // Jagged Excalibur-Morgan lightning lashing outward from the column.
        if (age >= 4.0F) {
            int stormBolts = 14;
            int bn = 14;
            Vec3[] bp = new Vec3[bn];
            double[] bw = new double[bn];
            for (int b = 0; b < stormBolts; b++) {
                double seed = b * 17.37D + flick * 3.11D;
                double u0 = 0.06D + 0.52D * (0.5D + 0.5D * Math.sin(seed * 0.71D));
                double uPeak = Math.min(0.92D, u0 + 0.12D + 0.22D * (0.5D + 0.5D * Math.cos(seed * 1.31D)));
                double baseAng = b * 2.39996D + t * (b % 2 == 0 ? 0.12D : -0.10D);
                double reach = 10.0D + 15.0D * (0.5D + 0.5D * Math.sin(seed * 2.17D));
                for (int k = 0; k < bn; k++) {
                    double q = k / (double) (bn - 1);
                    double u = Mth.lerp(q, u0, uPeak);
                    double y = bottom.y + height * u;
                    double cx = bottom.x + swayX * u;
                    double cz = bottom.z + swayZ * u;
                    double jag = Math.sin(k * 4.1D + seed * 5.7D) * 2.2D * q
                            + Math.cos(k * 7.3D + seed * 1.9D) * 0.9D * q;
                    double ang = baseAng + q * 0.55D * (b % 2 == 0 ? 1.0D : -1.0D) + jag * 0.035D;
                    double r = Math.max(1.0D, 3.0D + reach * q + jag);
                    bp[k] = new Vec3(cx + Math.cos(ang) * r, y + jag * 0.9D, cz + Math.sin(ang) * r);
                    bw[k] = 0.05D + 0.24D * Math.sin(Math.PI * q);
                }
                float alpha = (0.30F + 0.34F * (0.5F + 0.5F * (float) Math.sin(seed * 2.3D))) * strength * pulse;
                int pick = b % 4;
                if (pick == 0) {
                    c.ribbonFadeEnds(bp, bn, bw, 1.0F, 0.08F, 0.22F, alpha);
                } else if (pick == 1) {
                    c.ribbonFadeEnds(bp, bn, bw, 1.0F, 0.30F, 0.60F, alpha);
                } else if (pick == 2) {
                    c.ribbonFadeEnds(bp, bn, bw, 0.78F, 0.22F, 1.0F, alpha * 0.86F);
                } else {
                    c.ribbonFadeEnds(bp, bn, bw, 1.0F, 0.78F, 0.94F, alpha * 0.9F);
                }
            }
        }

        // Ground storm: jagged crimson fissures racing across the crater.
        if (age >= 4.0F) {
            int groundBolts = 14;
            int gn = 12;
            Vec3[] gp = new Vec3[gn];
            double[] gw = new double[gn];
            for (int b = 0; b < groundBolts; b++) {
                double seed = b * 23.17D + flick * 4.73D;
                double ang = b * (Math.PI * 2.0D / groundBolts) + t * 0.03D * (b % 2 == 0 ? 1.0D : -1.0D);
                double reach = 12.0D + 20.0D * (0.5D + 0.5D * Math.sin(seed * 1.93D));
                Vec3 dir = new Vec3(Math.cos(ang), 0.0D, Math.sin(ang));
                Vec3 perp = new Vec3(-dir.z, 0.0D, dir.x);
                for (int k = 0; k < gn; k++) {
                    double q = k / (double) (gn - 1);
                    double r = 2.2D + reach * q;
                    double jag = Math.sin(k * 3.7D + seed * 3.3D) * 1.4D * q + Math.sin(k * 6.1D + seed * 1.1D) * 0.5D * q;
                    gp[k] = new Vec3(base.x + dir.x * r + perp.x * jag, base.y + 0.13D + 0.05D * q,
                            base.z + dir.z * r + perp.z * jag);
                    gw[k] = 0.08D + 0.34D * Math.sin(Math.PI * q);
                }
                float alpha = 0.30F * strength
                        * (0.55F + 0.45F * (float) Math.abs(Math.sin(seed * 2.9D))) * pulse;
                if (b % 3 == 0) {
                    c.ribbonFadeEnds(gp, gn, gw, 1.0F, 0.08F, 0.24F, alpha);
                } else if (b % 3 == 1) {
                    c.ribbonFadeEnds(gp, gn, gw, 1.0F, 0.28F, 0.62F, alpha);
                } else {
                    c.ribbonFadeEnds(gp, gn, gw, 1.0F, 0.76F, 0.92F, alpha * 0.9F);
                }
            }
        }

        // Crimson updraft tongues spiralling up around the pillar.
        if (age >= 3.0F) {
            int tongues = 22;
            int tn = 7;
            Vec3[] tp = new Vec3[tn];
            double[] tw = new double[tn];
            for (int i = 0; i < tongues; i++) {
                double ang = i * 2.39996D + t * 0.055D * ((i & 1) == 0 ? 1.0D : -1.0D);
                double u = ((t * (0.026D + (i % 4) * 0.005D) + i * 0.173D) % 1.0D);
                double baseY = bottom.y + 2.0D + u * (height - 26.0D);
                double rad = 6.0D + 9.0D * ((i * 7) % 11) / 10.0D + 1.5D * Math.sin(t * 0.21D + i);
                double span = 9.0D + 7.0D * (i % 3);
                for (int k = 0; k < tn; k++) {
                    double q = k / (double) (tn - 1);
                    double yy = baseY + span * q;
                    double uu = (yy - bottom.y) / height;
                    double curl = Math.sin(q * 4.0D + i * 1.7D + t * 0.25D) * 1.3D * q;
                    double a2 = ang + q * 0.6D;
                    tp[k] = new Vec3(bottom.x + swayX * uu + Math.cos(a2) * (rad + curl), yy,
                            bottom.z + swayZ * uu + Math.sin(a2) * (rad - curl));
                    tw[k] = (0.22D + 0.55D * Math.sin(Math.PI * q)) * (0.7D + 0.3D * (i % 3));
                }
                float a = 0.22F * strength * (float) Math.sin(Math.PI * Math.min(1.0D, u * 1.1D + 0.05D));
                boolean warm = (i & 1) == 0;
                c.ribbonFadeEnds(tp, tn, tw, 1.0F, warm ? 0.10F : 0.28F, warm ? 0.26F : 0.70F, a);
            }
        }
        c.end();
    }

    /**
     * Additive Fate-style epilogue after the beam: a lingering crimson veil over the crater,
     * shrinking energy helices, glowing ash spiralling upward and fading static arcs on the rim.
     */
    private static void drawFateAftermath(Canvas c, float t) {
        if (t < ExcaliburTimeline.BEAM_END - 4.0F || t > ExcaliburTimeline.END + 4.0F) {
            return;
        }
        float k = smooth01((t - (ExcaliburTimeline.BEAM_END - 4.0F)) / 16.0F)
                * (1.0F - smooth01((t - (ExcaliburTimeline.END - 18.0F)) / 18.0F));
        if (k <= 0.01F) {
            return;
        }
        Vec3 base = ExcaliburFx.landingPos();
        float elapsed = t - ExcaliburTimeline.BEAM_END;
        c.begin();

        // Lingering crimson veil over the crater.
        c.softOrb(new Vec3(base.x, base.y + 3.0D, base.z), 7.5D + 3.0D * (float) Math.sin(t * 0.09D),
                0.86F, 0.06F, 0.22F, 0.22F * k);
        c.softOrb(new Vec3(base.x, base.y + 1.6D, base.z), 4.2D, 1.0F, 0.16F, 0.38F, 0.26F * k);
        c.softOrb(new Vec3(base.x, base.y + 0.9D, base.z), 2.0D, 1.0F, 0.62F, 0.86F, 0.24F * k);

        // Shrinking energy helices spiralling up and dissipating.
        int helices = 7;
        int hn = 20;
        Vec3[] hp = new Vec3[hn];
        double[] hw = new double[hn];
        for (int s = 0; s < helices; s++) {
            double phase = s * (Math.PI * 2.0D / helices);
            double dir = (s & 1) == 0 ? 1.0D : -1.0D;
            double height = (13.0D + 3.0D * (s % 3)) * (0.55D + 0.45D * smooth01(elapsed / 24.0F));
            for (int i = 0; i < hn; i++) {
                double q = i / (double) (hn - 1);
                double y = base.y + 0.8D + q * height;
                double ang = phase + q * 4.6D * dir + elapsed * 0.05D * dir;
                double rad = (1.2D + 7.5D * q * Math.sin(Math.PI * Math.min(1.0D, q * 0.85D + 0.15D)) + 0.4D)
                        * (0.7D + 0.3D * Math.sin(t * 0.07D + s));
                hp[i] = new Vec3(base.x + Math.cos(ang) * rad, y, base.z + Math.sin(ang) * rad);
                hw[i] = (0.06D + 0.18D * Math.sin(Math.PI * q)) * (1.0D - 0.35D * q);
            }
            int pick = s % 3;
            float a = 0.32F * k * (0.65F + 0.35F * (float) Math.sin(t * 0.19D + s * 1.9D));
            if (pick == 0) {
                c.ribbonFadeEnds(hp, hn, hw, 1.0F, 0.10F, 0.26F, a);
            } else if (pick == 1) {
                c.ribbonFadeEnds(hp, hn, hw, 1.0F, 0.30F, 0.64F, a);
            } else {
                c.ribbonFadeEnds(hp, hn, hw, 0.80F, 0.24F, 1.0F, a * 0.85F);
            }
        }

        // Rising glowing ash.
        Vec3 d1 = c.right.add(c.up).normalize();
        Vec3 d2 = c.right.subtract(c.up).normalize();
        int embers = 64;
        for (int i = 0; i < embers; i++) {
            double ang = i * 2.39996D + elapsed * 0.03D * ((i & 1) == 0 ? 1.0D : -0.6D);
            double rr = 1.0D + 12.0D * ((i * 11) % 17) / 16.0D + 0.6D * Math.sin(t * 0.07D + i);
            double lift = (elapsed * (0.045D + (i % 5) * 0.014D) + i * 0.37D) % 1.0D;
            double y = base.y + 0.3D + lift * (11.0D + 4.0D * (i % 3));
            Vec3 p = new Vec3(base.x + Math.cos(ang) * rr * (0.6D + 0.6D * lift), y,
                    base.z + Math.sin(ang) * rr * (0.6D + 0.6D * lift));
            double size = 0.05D + 0.085D * ((i * 7) % 5) / 4.0D;
            float alpha = (0.45F + 0.35F * (float) Math.sin(t * 0.3D + i * 2.1D)) * k * (1.0F - (float) lift * 0.7F);
            int pick = i % 4;
            float cg = pick == 0 ? 0.86F : (pick == 1 ? 0.50F : (pick == 2 ? 0.14F : 0.30F));
            float cb = pick == 0 ? 0.96F : (pick == 1 ? 0.72F : (pick == 2 ? 0.26F : 1.0F));
            c.billboardQuad(p, d1, d2, size, size, 1.0F, cg, cb, alpha);
            if (i % 8 == 0) {
                c.softOrb(p, size * 3.0D, 1.0F, cg, cb, alpha * 0.4F);
            }
        }

        // Fading static arcs crawling along the crater rim.
        long flick = (long) Math.floor(t * 0.6D);
        int arcs = 6;
        int an = 8;
        Vec3[] ap = new Vec3[an];
        double[] aw = new double[an];
        for (int b = 0; b < arcs; b++) {
            double seed = b * 19.13D + flick * 3.9D;
            double ang = b * 1.0472D + t * 0.04D;
            double r0 = 3.5D + 5.5D * (0.5D + 0.5D * Math.sin(seed * 1.7D));
            Vec3 dir = new Vec3(Math.cos(ang), 0.0D, Math.sin(ang));
            Vec3 perp = new Vec3(-dir.z, 0.0D, dir.x);
            double reach = 3.5D + 4.5D * (0.5D + 0.5D * Math.cos(seed * 2.3D));
            for (int i = 0; i < an; i++) {
                double q = i / (double) (an - 1);
                double r = r0 + reach * q;
                double jag = Math.sin(i * 3.3D + seed * 4.7D) * 0.8D * q;
                ap[i] = new Vec3(base.x + dir.x * r + perp.x * jag,
                        base.y + 0.35D + 1.1D * Math.sin(Math.PI * q) + 0.4D * Math.sin(i * 2.1D + seed),
                        base.z + dir.z * r + perp.z * jag);
                aw[i] = 0.025D + 0.07D * Math.sin(Math.PI * q);
            }
            float a = 0.36F * k * (0.5F + 0.5F * (float) Math.abs(Math.sin(seed * 2.1D)));
            if (b % 2 == 0) {
                c.ribbonFadeEnds(ap, an, aw, 1.0F, 0.16F, 0.36F, a);
            } else {
                c.ribbonFadeEnds(ap, an, aw, 1.0F, 0.62F, 0.84F, a * 0.9F);
            }
        }
        c.end();
    }

    // ------------------------------------------------------------------ math helpers

    private static Vec3 horizontalSide(Vec3 cameraRight) {
        Vec3 side = new Vec3(cameraRight.x, 0.0D, cameraRight.z);
        if (side.lengthSqr() < 1.0E-6D) {
            return new Vec3(1.0D, 0.0D, 0.0D);
        }
        return side.normalize();
    }

    private static Vec3 rotateY(Vec3 v, float degrees) {
        double a = Math.toRadians(degrees);
        double cos = Math.cos(a);
        double sin = Math.sin(a);
        return new Vec3(v.x * cos + v.z * sin, 0.0D, -v.x * sin + v.z * cos);
    }

    private static float smooth01(float t) {
        float u = Mth.clamp(t, 0.0F, 1.0F);
        return u * u * (3.0F - 2.0F * u);
    }

    private static float easeOutCubic(float t) {
        float u = Mth.clamp(t, 0.0F, 1.0F);
        float inv = 1.0F - u;
        return 1.0F - inv * inv * inv;
    }

    // ------------------------------------------------------------------ immediate-mode canvas

    private static final class Canvas {
        final Matrix4f matrix;
        final double camX, camY, camZ;
        final Vec3 right;
        final Vec3 up;
        private BufferBuilder buffer;
        private boolean drawing;

        Canvas(Matrix4f matrix, Vec3 camPos, Vec3 right, Vec3 up) {
            this.matrix = matrix;
            this.camX = camPos.x;
            this.camY = camPos.y;
            this.camZ = camPos.z;
            this.right = right;
            this.up = up;
        }

        void begin() {
            if (drawing) {
                return;
            }
            Tesselator tess = Tesselator.getInstance();
            buffer = tess.getBuilder();
            buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
            drawing = true;
        }

        void end() {
            if (!drawing) {
                return;
            }
            Tesselator.getInstance().end();
            drawing = false;
        }

        private void vertex(Vec3 p, float r, float g, float b, float a) {
            buffer.vertex(matrix, (float) (p.x - camX), (float) (p.y - camY), (float) (p.z - camZ))
                    .color(clamp01(r), clamp01(g), clamp01(b), clamp01(a))
                    .endVertex();
        }

        void quad(Vec3 p0, Vec3 p1, Vec3 p2, Vec3 p3, float r, float g, float b, float a) {
            vertex(p0, r, g, b, a);
            vertex(p1, r, g, b, a);
            vertex(p2, r, g, b, a);
            vertex(p3, r, g, b, a);
        }

        void quadAlpha2(Vec3 p0, Vec3 p1, Vec3 p2, Vec3 p3, float r, float g, float b,
                        float a0, float a1, float a2, float a3) {
            vertex(p0, r, g, b, a0);
            vertex(p1, r, g, b, a1);
            vertex(p2, r, g, b, a2);
            vertex(p3, r, g, b, a3);
        }

        void billboardQuad(Vec3 center, Vec3 ax, Vec3 ay, double hx, double hy,
                           float r, float g, float b, float a) {
            if (a <= 0.003F || hx <= 0.0D || hy <= 0.0D) {
                return;
            }
            Vec3 x = ax.scale(hx);
            Vec3 y = ay.scale(hy);
            Vec3 p0 = center.subtract(x).subtract(y);
            Vec3 p1 = center.add(x).subtract(y);
            Vec3 p2 = center.add(x).add(y);
            Vec3 p3 = center.subtract(x).add(y);
            quad(p0, p1, p2, p3, r, g, b, a);
        }

        /** Layered additive bloom orb facing the camera. */
        void softOrb(Vec3 center, double radius, float r, float g, float b, float alpha) {
            if (radius <= 0.01D || alpha <= 0.003F) {
                return;
            }
            Vec3 d1 = right.add(up).normalize();
            Vec3 d2 = right.subtract(up).normalize();
            for (int i = 0; i < 5; i++) {
                double f = 0.94D - i * 0.17D;
                float a = alpha * (0.10F + i * 0.105F);
                billboardQuad(center, right, up, radius * f, radius * f, r, g, b, a);
                billboardQuad(center, d1, d2, radius * f * 0.76D, radius * f * 0.76D, r, g, b, a * 0.58F);
            }
        }

        /** Camera-facing ring or arc around {@code center}. */
        void billboardRing(Vec3 center, double radius, double halfWidth, int segments,
                           float startDeg, float sweepDeg, float r, float g, float b, float a) {
            if (radius <= 0.01D || halfWidth <= 0.0D || a <= 0.003F) {
                return;
            }
            double rIn = Math.max(0.0D, radius - halfWidth);
            double rOut = radius + halfWidth;
            for (int i = 0; i < segments; i++) {
                double a0 = Math.toRadians(startDeg + sweepDeg * i / segments);
                double a1 = Math.toRadians(startDeg + sweepDeg * (i + 1) / segments);
                Vec3 dir0 = right.scale(Math.cos(a0)).add(up.scale(Math.sin(a0)));
                Vec3 dir1 = right.scale(Math.cos(a1)).add(up.scale(Math.sin(a1)));
                Vec3 p0 = center.add(dir0.scale(rIn));
                Vec3 p1 = center.add(dir0.scale(rOut));
                Vec3 p2 = center.add(dir1.scale(rOut));
                Vec3 p3 = center.add(dir1.scale(rIn));
                quad(p0, p1, p2, p3, r, g, b, a);
            }
        }

        /** Horizontal ring (in the XZ plane). */
        void groundRing(Vec3 center, double radius, double halfWidth, int segments,
                        float r, float g, float b, float a) {
            if (radius <= 0.01D || halfWidth <= 0.0D || a <= 0.003F) {
                return;
            }
            double rIn = Math.max(0.0D, radius - halfWidth);
            double rOut = radius + halfWidth;
            for (int i = 0; i < segments; i++) {
                double a0 = Math.PI * 2.0D * i / segments;
                double a1 = Math.PI * 2.0D * (i + 1) / segments;
                double c0 = Math.cos(a0), s0 = Math.sin(a0);
                double c1 = Math.cos(a1), s1 = Math.sin(a1);
                Vec3 p0 = new Vec3(center.x + c0 * rIn, center.y, center.z + s0 * rIn);
                Vec3 p1 = new Vec3(center.x + c0 * rOut, center.y, center.z + s0 * rOut);
                Vec3 p2 = new Vec3(center.x + c1 * rOut, center.y, center.z + s1 * rOut);
                Vec3 p3 = new Vec3(center.x + c1 * rIn, center.y, center.z + s1 * rIn);
                quad(p0, p1, p2, p3, r, g, b, a);
            }
        }

        /** Radial ray in the camera plane. */
        void ray(Vec3 center, float angleRad, double rIn, double rOut, double halfIn, double halfOut,
                 float r, float g, float b, float a) {
            if (rOut <= rIn || a <= 0.003F) {
                return;
            }
            double cos = Math.cos(angleRad);
            double sin = Math.sin(angleRad);
            Vec3 dir = right.scale(cos).add(up.scale(sin));
            Vec3 perp = right.scale(-sin).add(up.scale(cos));
            Vec3 p0 = center.add(dir.scale(rIn)).subtract(perp.scale(halfIn));
            Vec3 p1 = center.add(dir.scale(rIn)).add(perp.scale(halfIn));
            Vec3 p2 = center.add(dir.scale(rOut)).add(perp.scale(halfOut));
            Vec3 p3 = center.add(dir.scale(rOut)).subtract(perp.scale(halfOut));
            quad(p0, p1, p2, p3, r, g, b, a);
        }

        /** Camera-facing ribbon strip with linearly interpolated alpha from tail to head. */
        void ribbon(Vec3[] pts, int count, double[] halfWidths, float r, float g, float b,
                    float alphaTail, float alphaHead, boolean fadeEnds) {
            for (int i = 0; i < count - 1; i++) {
                Vec3 p0 = pts[i];
                Vec3 p1 = pts[i + 1];
                Vec3 tangent = p1.subtract(p0);
                if (tangent.lengthSqr() < 1.0E-9D) {
                    continue;
                }
                Vec3 mid = p0.add(p1).scale(0.5D);
                Vec3 toCam = new Vec3(camX, camY, camZ).subtract(mid);
                Vec3 side = tangent.cross(toCam);
                if (side.lengthSqr() < 1.0E-9D) {
                    side = right;
                } else {
                    side = side.normalize();
                }
                double w0 = halfWidths[i];
                double w1 = halfWidths[i + 1];
                Vec3 p0m = p0.subtract(side.scale(w0));
                Vec3 p0p = p0.add(side.scale(w0));
                Vec3 p1p = p1.add(side.scale(w1));
                Vec3 p1m = p1.subtract(side.scale(w1));
                float q0 = i / (float) (count - 1);
                float q1 = (i + 1) / (float) (count - 1);
                float a0 = Mth.lerp(q0, alphaTail, alphaHead);
                float a1 = Mth.lerp(q1, alphaTail, alphaHead);
                if (fadeEnds) {
                    float e0 = (float) Math.pow(Math.max(0.0D, Math.sin(Math.PI * q0)), 0.55D);
                    float e1 = (float) Math.pow(Math.max(0.0D, Math.sin(Math.PI * q1)), 0.55D);
                    a0 *= e0;
                    a1 *= e1;
                }
                if (a0 <= 0.002F && a1 <= 0.002F) {
                    continue;
                }
                quadAlpha2(p0m, p0p, p1p, p1m, r, g, b, a0, a0, a1, a1);
            }
        }

        /** Ribbon that fades to nothing at both ends (helix strands). */
        void ribbonFadeEnds(Vec3[] pts, int count, double[] halfWidths, float r, float g, float b, float alphaPeak) {
            ribbon(pts, count, halfWidths, r, g, b, alphaPeak, alphaPeak, true);
        }

        /** Horizontal ray/wedge on the ground plane (XZ) radiating from {@code center}. */
        void groundRay(Vec3 center, double angleRad, double rIn, double rOut, double halfIn, double halfOut,
                       float r, float g, float b, float a) {
            if (rOut <= rIn || a <= 0.003F) {
                return;
            }
            double cos = Math.cos(angleRad);
            double sin = Math.sin(angleRad);
            Vec3 dir = new Vec3(cos, 0.0D, sin);
            Vec3 perp = new Vec3(-sin, 0.0D, cos);
            Vec3 p0 = center.add(dir.scale(rIn)).subtract(perp.scale(halfIn));
            Vec3 p1 = center.add(dir.scale(rIn)).add(perp.scale(halfIn));
            Vec3 p2 = center.add(dir.scale(rOut)).add(perp.scale(halfOut));
            Vec3 p3 = center.add(dir.scale(rOut)).subtract(perp.scale(halfOut));
            quad(p0, p1, p2, p3, r, g, b, a);
        }

        /** Vertical quad strip between bottom and top with horizontal side vector and per-end alpha. */
        void verticalQuad(Vec3 p0, Vec3 p1, Vec3 side, double w0, double w1,
                          float r, float g, float b, float a0, float a1) {
            Vec3 p0m = p0.subtract(side.scale(w0));
            Vec3 p0p = p0.add(side.scale(w0));
            Vec3 p1p = p1.add(side.scale(w1));
            Vec3 p1m = p1.subtract(side.scale(w1));
            quadAlpha2(p0m, p0p, p1p, p1m, r, g, b, a0, a0, a1, a1);
        }

        private static float clamp01(float v) {
            return v < 0.0F ? 0.0F : (v > 1.0F ? 1.0F : v);
        }
    }

    private ExcaliburRenderer() {}
}

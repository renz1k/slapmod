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
        RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE);
        RenderSystem.disableCull();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(false);
        try {
            drawHandAura(canvas, t);
            drawFlightTrail(canvas, t);
            drawLandingBurst(canvas, t);
            drawSkyBeam(canvas, t);
            drawWindTail(canvas, t);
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

        // Core orb layers: purple/red bloom + bright pink/white heart.
        c.softOrb(hand, orbR * 1.35D, 1.0F, 0.22F, 0.55F, (0.42F * level + 0.25F * burstKick) * fadeTail);
        c.softOrb(hand, orbR * 0.85D, 1.0F, 0.68F, 0.88F, (0.36F * level + 0.20F * burstKick) * fadeTail);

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
                        alt ? 1.0F : 1.0F, alt ? 0.82F : 0.28F, alt ? 0.94F : 0.72F,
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
            float cg = pick == 0 ? 0.92F : (pick == 1 ? 0.36F : (pick == 2 ? 0.14F : 0.38F));
            float cb = pick == 0 ? 0.98F : (pick == 1 ? 0.74F : (pick == 2 ? 0.30F : 1.0F));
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

        // Outer halo -> white-hot core. Wide outer layers are drawn on four horizontal cross
        // directions so the column reads as a fat volumetric pillar of light.
        float[][] layers = {
                // wb, wt, r, g, b, alpha bottom, alpha top, 4-side flag
                {16.5F, 19.5F, 0.52F, 0.16F, 0.94F, 0.048F, 0.024F, 1.0F},
                {11.6F, 14.0F, 0.72F, 0.13F, 1.00F, 0.056F, 0.030F, 1.0F},
                {8.0F, 9.9F, 1.00F, 0.10F, 0.26F, 0.074F, 0.040F, 1.0F},
                {5.2F, 6.6F, 1.00F, 0.24F, 0.62F, 0.094F, 0.052F, 1.0F},
                {3.1F, 3.9F, 1.00F, 0.56F, 0.86F, 0.140F, 0.080F, 0.0F},
                {1.5F, 2.0F, 1.00F, 0.92F, 0.99F, 0.320F, 0.250F, 0.0F},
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
            float tipPulse = 1.0F + 0.18F * (float) Math.sin(t * 1.7D);
            c.softOrb(currentBottom, 5.4D * tipPulse, 0.72F, 0.32F, 1.0F, 0.55F);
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
            float[] strandR = {1.0F, 1.0F, 0.74F, 1.0F, 0.88F, 0.62F};
            float[] strandG = {0.38F, 0.15F, 0.30F, 0.74F, 0.24F, 0.40F};
            float[] strandB = {0.78F, 0.34F, 1.00F, 0.94F, 0.66F, 1.00F};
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
                float rr = b % 3 == 0 ? 1.0F : (b % 3 == 1 ? 0.82F : 1.0F);
                float gg = b % 3 == 0 ? 0.94F : (b % 3 == 1 ? 0.56F : 0.34F);
                float bb = b % 3 == 0 ? 0.99F : (b % 3 == 1 ? 1.0F : 0.62F);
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
                    case 0 -> { rr = 1.0F; gg = 0.64F; bb = 0.90F; }
                    case 1 -> { rr = 1.0F; gg = 0.18F; bb = 0.36F; }
                    case 2 -> { rr = 0.72F; gg = 0.34F; bb = 1.0F; }
                    default -> { rr = 1.0F; gg = 0.34F; bb = 0.62F; }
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

        // Base glow where the beam meets the crater (much bigger flare + lower column bloom).
        float basePulse = 0.88F + 0.16F * (float) Math.sin(t * 0.6D) + 0.05F * (float) Math.sin(t * 1.7D);
        Vec3 baseGlow = new Vec3(base.x, base.y + 1.6D, base.z);
        c.softOrb(baseGlow, 7.4D * basePulse, 0.66F, 0.26F, 1.0F, 0.36F * strength);
        c.softOrb(baseGlow, 5.2D * basePulse, 1.0F, 0.20F, 0.46F, 0.42F * strength);
        c.softOrb(baseGlow, 3.3D * basePulse, 1.0F, 0.44F, 0.80F, 0.48F * strength);
        c.softOrb(baseGlow, 1.8D * basePulse, 1.0F, 0.88F, 0.98F, 0.56F * strength);
        c.softOrb(baseGlow, 0.9D * basePulse, 1.0F, 0.97F, 1.0F, 0.62F * strength);
        c.softOrb(new Vec3(base.x, base.y + 5.0D, base.z), 4.8D * basePulse, 0.86F, 0.34F, 1.0F, 0.20F * strength);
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

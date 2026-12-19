package com.mrdim.slapmod.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.mrdim.slapmod.common.SlapStyle;
import com.mrdim.slapmod.common.SlimeTimeline;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.ComputeFovModifierEvent;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.entity.PartEntity;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import java.util.List;
import java.util.Optional;

public final class ClientEvents {

    private record Pose(float tx, float ty, float tz, float rx, float ry, float rz) {
        private static final Pose ZERO = new Pose(0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F);

        private Pose lerp(Pose other, float t) {
            return new Pose(
                    Mth.lerp(t, this.tx, other.tx),
                    Mth.lerp(t, this.ty, other.ty),
                    Mth.lerp(t, this.tz, other.tz),
                    Mth.lerp(t, this.rx, other.rx),
                    Mth.lerp(t, this.ry, other.ry),
                    Mth.lerp(t, this.rz, other.rz)
            );
        }

        private void apply(PoseStack poseStack, float side) {
            poseStack.translate(this.tx * side, this.ty, this.tz);
            poseStack.mulPose(Axis.YP.rotationDegrees(this.ry * side));
            poseStack.mulPose(Axis.ZP.rotationDegrees(this.rz * side));
            poseStack.mulPose(Axis.XP.rotationDegrees(this.rx));
        }
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        ClientState.tick();

        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null) {
            SlapFx.reset();
            ClientState.reset();
            return;
        }
        ExcaliburFx.handleInput(mc, player);
    }

    static int findSlapTargetId(LocalPlayer player) {
        double reach = Math.max(3.5D, player.getEntityReach());
        Vec3 eyePos = player.getEyePosition(1.0F);
        Vec3 look = player.getViewVector(1.0F);
        Vec3 maxEnd = eyePos.add(look.scale(reach));

        BlockHitResult blockHit = player.level().clip(new ClipContext(
                eyePos,
                maxEnd,
                ClipContext.Block.OUTLINE,
                ClipContext.Fluid.NONE,
                player
        ));

        double maxDistSq = reach * reach;
        if (blockHit.getType() != HitResult.Type.MISS) {
            maxDistSq = blockHit.getLocation().distanceToSqr(eyePos);
        }

        AABB searchBox = player.getBoundingBox().expandTowards(look.scale(reach)).inflate(1.0D);
        List<Entity> candidates = player.level().getEntities(
                player,
                searchBox,
                e -> !e.isSpectator() && isSlappable(e)
        );

        Entity best = null;
        double bestDistSq = maxDistSq;

        for (Entity candidate : candidates) {
            AABB box = candidate.getBoundingBox().inflate(0.24D);
            Optional<Vec3> hit = box.clip(eyePos, maxEnd);
            if (box.contains(eyePos)) {
                return candidate.getId();
            }
            if (hit.isPresent()) {
                double distSq = eyePos.distanceToSqr(hit.get());
                if (distSq < bestDistSq) {
                    bestDistSq = distSq;
                    best = candidate;
                }
            }
        }

        return best != null ? best.getId() : -1;
    }

    private static boolean isSlappable(Entity entity) {
        if (entity instanceof LivingEntity living) {
            return living.isAlive();
        }
        if (entity instanceof PartEntity<?> part && part.getParent() instanceof LivingEntity parent) {
            return parent.isAlive();
        }
        return false;
    }

    /** Result of the long-range charged aim ray: an enemy (preferred) or an aimed block location. */
    record ChargedAim(int targetId, double x, double y, double z) {}

    /**
     * Aim resolver for the Slime variant: up to {@link SlimeTimeline#CAST_RANGE} blocks.
     * Enemies are preferred when hit by the look ray before solid blocks; otherwise the first
     * solid block hit is used as the aimed impact location. Returns null when aiming at open sky.
     */
    static ChargedAim findChargedAim(LocalPlayer player) {
        double range = SlimeTimeline.CAST_RANGE + 0.5D;
        Vec3 eye = player.getEyePosition(1.0F);
        Vec3 look = player.getViewVector(1.0F);
        if (look.lengthSqr() < 1.0E-8D) {
            return null;
        }
        look = look.normalize();
        Vec3 end = eye.add(look.scale(range));

        BlockHitResult blockHit = player.level().clip(new ClipContext(
                eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
        double blockDist = Double.MAX_VALUE;
        if (blockHit.getType() != HitResult.Type.MISS) {
            blockDist = Math.sqrt(eye.distanceToSqr(blockHit.getLocation()));
        }

        AABB searchBox = player.getBoundingBox().expandTowards(look.scale(range)).inflate(1.5D);
        List<Entity> candidates = player.level().getEntities(player, searchBox, e ->
                e != player && !e.isSpectator() && e.isPickable() && isSlappable(e));

        Entity best = null;
        double bestDist = Math.min(blockDist + 0.30D, range);
        for (Entity candidate : candidates) {
            AABB box = candidate.getBoundingBox().inflate(0.35D);
            // Never pick an entity that overlaps/is hugging the attacker: the old dist=0 hit
            // snapped the impact to the ground under/beside the attacker's own feet, collapsing
            // the show into a near-vertical aim.
            if (box.contains(eye)) {
                continue;
            }
            Optional<Vec3> clip = box.clip(eye, end);
            if (clip.isEmpty()) {
                continue;
            }
            Vec3 hit = clip.get();
            double along = hit.subtract(eye).dot(look);
            Vec3 center = candidate.position().add(0.0D, candidate.getBbHeight() * 0.5D, 0.0D);
            if (along < 0.10D || center.subtract(eye).dot(look) < 0.25D) {
                continue; // behind the eye or touching the attacker's face
            }
            double dist = eye.distanceTo(hit);
            if (dist <= bestDist) {
                bestDist = dist;
                best = candidate;
            }
        }

        if (best != null) {
            // Prefer the enemy: the server snaps the impact to the ground under it.
            return new ChargedAim(best.getId(), best.getX(), best.getY(), best.getZ());
        }
        if (blockHit.getType() != HitResult.Type.MISS) {
            Vec3 hp = blockHit.getLocation();
            return new ChargedAim(-1, hp.x, hp.y, hp.z);
        }
        return null;
    }

    @SubscribeEvent
    public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        float partial = (float) event.getPartialTick();

        // 1) Classic slap focus: ease the camera onto the target's butt, hold, then ease back.
        float weight = SlapFx.getFocusWeight(partial);
        if (weight > 0.0001F) {
            Vec3 butt = resolveFocusPoint(event, partial);
            if (butt != null) {
                aimCameraToward(event, butt, weight);
            }
        }

        // 2) Excalibur Alter cinematic camera: target butt -> flight -> landing/sky beam.
        float exElapsed = ExcaliburFx.elapsed(partial);
        float exWeight = ExcaliburFx.getFocusWeight(exElapsed);
        if (exWeight > 0.0001F) {
            aimCameraToward(event, ExcaliburFx.getFocusPoint(exElapsed), exWeight);
        }

        // 3) Slime charged cinematic camera: ease onto the aimed impact point and hold.
        float slimeElapsed = SlimeFx.elapsed(partial);
        float slimeWeight = SlimeFx.getFocusWeight(slimeElapsed);
        if (slimeWeight > 0.0001F) {
            aimCameraToward(event, SlimeFx.getFocusPoint(slimeElapsed), slimeWeight);
        }

        // 4) Combined impact shake on top of the focused view.
        float amp = 0.0F;
        if (SlapFx.isShaking()) {
            float remaining = SlapFx.getShakeRemaining(partial);
            amp += SlapFx.getShakeIntensity() * remaining * remaining;
        }
        amp += ExcaliburFx.getShakeAmp(exElapsed);
        amp += SlimeFx.getShakeAmp(slimeElapsed);
        if (amp <= 0.0001F) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        double time = (mc.level != null ? mc.level.getGameTime() + event.getPartialTick() : System.nanoTime() / 1.0E9) * 2.9D;
        event.setYaw(event.getYaw() + (float) (Math.sin(time * 1.9D) * amp));
        event.setPitch(event.getPitch() + (float) (Math.cos(time * 2.3D) * amp * 0.8D));
        event.setRoll(event.getRoll() + (float) (Math.sin(time * 1.7D + 1.3D) * amp * 0.7D));
    }

    private static void aimCameraToward(ViewportEvent.ComputeCameraAngles event, Vec3 point, float weight) {
        Vec3 cam = event.getCamera().getPosition();
        double dx = point.x - cam.x;
        double dy = point.y - cam.y;
        double dz = point.z - cam.z;
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        // Yaw is only meaningful when the point is not almost straight above/below the camera.
        // Computing atan2 on near-zero dx/dz used to flip the view to an arbitrary/backwards
        // direction when the impact sat right under the attacker.
        if (horizontal > SlimeTimeline.MIN_YAW_HORIZONTAL) {
            float desiredYaw = (float) (Mth.atan2(dz, dx) * (180.0D / Math.PI)) - 90.0F;
            float deltaYaw = Mth.wrapDegrees(desiredYaw - event.getYaw());
            event.setYaw(event.getYaw() + deltaYaw * weight);
        }
        if (horizontal > SlimeTimeline.MIN_YAW_HORIZONTAL || Math.abs(dy) > 0.05D) {
            float desiredPitch = Mth.clamp(
                    (float) (-(Mth.atan2(dy, horizontal) * (180.0D / Math.PI))), -85.0F, 85.0F);
            float deltaPitch = Mth.clamp(desiredPitch - event.getPitch(), -85.0F, 85.0F);
            event.setPitch(event.getPitch() + deltaPitch * weight);
        }
    }

    /**
     * Live butt point for the camera focus: if the hit target is a regular living entity we track
     * its current interpolated position and keep aiming at the side facing the camera (its rear after
     * the server turns it). Multipart parts and removed targets fall back to the server-sent point.
     */
    private static Vec3 resolveFocusPoint(ViewportEvent.ComputeCameraAngles event, float partial) {
        Vec3 fallback = SlapFx.getFocusPoint();
        int targetId = SlapFx.getFocusTargetId();
        Minecraft mc = Minecraft.getInstance();
        if (targetId < 0 || mc.level == null) {
            return fallback;
        }
        Entity entity = mc.level.getEntity(targetId);
        if (!(entity instanceof LivingEntity living) || entity instanceof PartEntity<?> || !living.isAlive()) {
            return fallback;
        }
        Vec3 targetPos = living.getPosition(partial);
        Vec3 cam = event.getCamera().getPosition();
        Vec3 towardCam = cam.subtract(targetPos).multiply(1.0D, 0.0D, 1.0D);
        if (towardCam.lengthSqr() <= 1.0E-4D) {
            return fallback;
        }
        towardCam = towardCam.normalize();
        double radius = Math.max(0.25D, living.getBbWidth() * 0.45D);
        double buttHeight = living.getBbHeight() * 0.42D;
        return targetPos.add(towardCam.x * radius, buttHeight, towardCam.z * radius);
    }

    @SubscribeEvent
    public static void onFovModifier(ComputeFovModifierEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || event.getPlayer() != mc.player) {
            return;
        }
        float multiplier = 1.0F;
        if (SlapFx.isFovPunching()) {
            float remaining = SlapFx.getFovRemaining(mc.getFrameTime());
            float punch = SlapFx.getFovPunch() * remaining * remaining;
            multiplier *= 1.0F - punch;
        }
        float exElapsed = ExcaliburFx.elapsed(mc.getFrameTime());
        if (exElapsed >= 0.0F) {
            multiplier *= ExcaliburFx.getFovMultiplier(exElapsed);
        }
        float slimeElapsed = SlimeFx.elapsed(mc.getFrameTime());
        if (slimeElapsed >= 0.0F) {
            multiplier *= SlimeFx.getFovMultiplier(slimeElapsed);
        }
        if (Math.abs(multiplier - 1.0F) > 0.0001F) {
            event.setNewFovModifier(event.getNewFovModifier() * multiplier);
        }
    }

    @SubscribeEvent
    public static void onRenderHand(RenderHandEvent event) {
        Minecraft mc = Minecraft.getInstance();
        AbstractClientPlayer player = mc.player;
        if (player == null || player.isInvisible() || player.isScoping()) {
            return;
        }
        boolean slap = ClientState.isFirstPersonSlapping();
        if (!slap && SlimeFx.shouldOverrideHand(event.getPartialTick())) {
            // Slime variant: replace BOTH vanilla hands with the two raised/aimed arms.
            event.setCanceled(true);
            if (event.getHand() == InteractionHand.MAIN_HAND) {
                renderSlimeHands(mc, player, event);
            }
            return;
        }
        if (event.getHand() != InteractionHand.MAIN_HAND) {
            return;
        }
        boolean excalibur = !slap && ExcaliburFx.shouldOverrideHand(event.getPartialTick());
        if (!slap && !excalibur) {
            return;
        }

        event.setCanceled(true);

        PoseStack poseStack = event.getPoseStack();
        poseStack.pushPose();

        boolean rightHanded = player.getMainArm() == HumanoidArm.RIGHT;
        float side = rightHanded ? 1.0F : -1.0F;
        if (slap) {
            float progress = ClientState.getFirstPersonProgress(event.getPartialTick());
            applyFirstPersonSlapTransform(
                    poseStack,
                    progress,
                    side,
                    ClientState.isFirstPersonHit(),
                    ClientState.getFirstPersonStyle()
            );
        } else {
            ExcaliburFx.applyFirstPersonTransform(poseStack, event.getPartialTick());
        }

        renderArmBase(poseStack, side, mc, player, event);
        poseStack.popPose();
    }

    /** Renders both bare arms for the Slime variant: main arm on its side, off arm mirrored. */
    private static void renderSlimeHands(Minecraft mc, AbstractClientPlayer player, RenderHandEvent event) {
        PoseStack poseStack = event.getPoseStack();
        boolean rightHanded = player.getMainArm() == HumanoidArm.RIGHT;
        float mainSide = rightHanded ? 1.0F : -1.0F;
        PlayerRenderer renderer = (PlayerRenderer) mc.getEntityRenderDispatcher().getRenderer(player);

        poseStack.pushPose();
        SlimeFx.applyHandPose(poseStack, event.getPartialTick(), mainSide);
        renderArmBase(poseStack, mainSide, mc, player, event, renderer);
        poseStack.popPose();

        poseStack.pushPose();
        float offSide = -mainSide;
        SlimeFx.applyHandPose(poseStack, event.getPartialTick(), offSide);
        renderArmBase(poseStack, offSide, mc, player, event, renderer);
        poseStack.popPose();
    }

    private static void renderArmBase(PoseStack poseStack, float side, Minecraft mc,
                                      AbstractClientPlayer player, RenderHandEvent event) {
        PlayerRenderer renderer = (PlayerRenderer) mc.getEntityRenderDispatcher().getRenderer(player);
        renderArmBase(poseStack, side, mc, player, event, renderer);
    }

    /**
     * Positions and renders one bare player arm in first-person space (matches
     * ItemInHandRenderer#renderPlayerArm). {@code side} is +1 for the right arm, -1 for the left.
     */
    private static void renderArmBase(PoseStack poseStack, float side, Minecraft mc,
                                      AbstractClientPlayer player, RenderHandEvent event, PlayerRenderer renderer) {
        poseStack.translate(side * 0.64F, -0.6F, -0.72F);
        poseStack.mulPose(Axis.YP.rotationDegrees(side * 45.0F));
        poseStack.translate(side * -1.0F, 3.6F, 3.5F);
        poseStack.mulPose(Axis.ZP.rotationDegrees(side * 120.0F));
        poseStack.mulPose(Axis.XP.rotationDegrees(200.0F));
        poseStack.mulPose(Axis.YP.rotationDegrees(side * -135.0F));
        poseStack.translate(side * 5.6F, 0.0F, 0.0F);

        if (side > 0.0F) {
            renderer.renderRightHand(poseStack, event.getMultiBufferSource(), event.getPackedLight(), player);
        } else {
            renderer.renderLeftHand(poseStack, event.getMultiBufferSource(), event.getPackedLight(), player);
        }
    }

    private static void applyFirstPersonSlapTransform(PoseStack poseStack, float p, float side, boolean hit, SlapStyle style) {
        Pose windup;
        Pose contact;
        Pose followHit;
        Pose followMiss;
        float windupEnd;
        float contactAt;
        float followEnd;

        switch (style) {
            case NORMAL -> {
                // Classic side-swipe (poses/timing as before), palm crosses the crosshair at contact
                windup = new Pose(0.34F, 0.06F, 0.16F, 14.0F, -24.0F, -48.0F);
                contact = new Pose(0.02F, 0.02F, -0.36F, -14.0F, 26.0F, 48.0F);
                followHit = new Pose(-0.32F, 0.02F, -0.16F, -8.0F, 46.0F, 52.0F);
                followMiss = new Pose(-0.50F, -0.04F, -0.20F, -22.0F, 62.0F, 70.0F);
                windupEnd = 0.10F;
                contactAt = 0.25F;
                followEnd = 0.50F;
            }
            case JUMP -> {
                // Overhead hammer-slap: hand rises high, then slams straight down onto the crosshair
                windup = new Pose(0.20F, 0.56F, 0.12F, -62.0F, -16.0F, -28.0F);
                contact = new Pose(0.0F, -0.10F, -0.44F, 46.0F, 14.0F, 22.0F);
                followHit = new Pose(0.0F, -0.24F, -0.22F, 34.0F, 12.0F, 18.0F);
                followMiss = new Pose(-0.18F, -0.42F, -0.18F, 60.0F, 26.0F, 26.0F);
                windupEnd = 0.11F;
                contactAt = 0.25F;
                followEnd = 0.50F;
            }
            case SPRINT -> {
                // 18 ticks: wide running haymaker, huge twist back, palm hits center, long follow-through
                windup = new Pose(0.78F, 0.12F, 0.36F, 8.0F, -58.0F, -80.0F);
                contact = new Pose(0.02F, 0.0F, -0.48F, -10.0F, 30.0F, 58.0F);
                followHit = new Pose(-0.42F, -0.02F, -0.22F, -4.0F, 76.0F, 78.0F);
                followMiss = new Pose(-0.86F, -0.06F, -0.24F, -16.0F, 100.0F, 100.0F);
                windupEnd = 0.09F;
                contactAt = 0.1667F;
                followEnd = 0.54F;
            }
            default -> {
                // 30 ticks ULTRA: massive wind-up, palm centered on contact, long slow-mo follow-through
                windup = new Pose(1.02F, 0.50F, 0.46F, -40.0F, -112.0F, -118.0F);
                contact = new Pose(0.0F, -0.06F, -0.54F, -20.0F, 34.0F, 66.0F);
                followHit = new Pose(-0.46F, -0.12F, -0.26F, -8.0F, 98.0F, 108.0F);
                followMiss = new Pose(-1.00F, -0.10F, -0.24F, -20.0F, 132.0F, 142.0F);
                windupEnd = 0.075F;
                contactAt = 0.10F;
                followEnd = 0.60F;
            }
        }

        Pose follow = hit ? followHit : followMiss;
        Pose pose;
        if (p < windupEnd) {
            pose = Pose.ZERO.lerp(windup, easeOutCubic(p / windupEnd));
        } else if (p < contactAt) {
            pose = windup.lerp(contact, easeInOutQuad((p - windupEnd) / (contactAt - windupEnd)));
        } else if (p < followEnd) {
            pose = contact.lerp(follow, easeOutCubic((p - contactAt) / (followEnd - contactAt)));
        } else {
            pose = follow.lerp(Pose.ZERO, easeInOutCubic((p - followEnd) / (1.0F - followEnd)));
        }
        pose.apply(poseStack, side);
    }

    private static float easeOutCubic(float t) {
        float inv = 1.0F - Mth.clamp(t, 0.0F, 1.0F);
        return 1.0F - inv * inv * inv;
    }

    private static float easeInOutQuad(float t) {
        t = Mth.clamp(t, 0.0F, 1.0F);
        return t < 0.5F ? 2.0F * t * t : 1.0F - (float) Math.pow(-2.0F * t + 2.0F, 2) / 2.0F;
    }

    private static float easeInOutCubic(float t) {
        t = Mth.clamp(t, 0.0F, 1.0F);
        return t < 0.5F ? 4.0F * t * t * t : 1.0F - (float) Math.pow(-2.0F * t + 2.0F, 3) / 2.0F;
    }

    private ClientEvents() {}
}

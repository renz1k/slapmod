package com.mrdim.slapmod.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.mrdim.slapmod.common.SlimeTimeline;
import com.mrdim.slapmod.network.S2CChargedStartPacket;
import com.mrdim.slapmod.registry.ModSounds;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * Client-side state, geometry, camera queries and first-person hand animation for the charged
 * "That Time I Got Reincarnated As A Slime" slap. Every visual is derived from the server start
 * packet plus {@link SlimeTimeline}; {@link SlimeRenderer} and {@link SlimeOverlay} draw the show.
 */
public final class SlimeFx {
    // ------------------------------------------------------------------ session state
    private static boolean active;
    private static int attackerEntityId = -1;
    private static int targetEntityId = -1;
    /** Client-local show tick. Never derived from server time packets, so time syncs/lag cannot skip or kill the show. */
    private static int localTicks;
    private static double ax, ay, az;
    private static double ix, iy, iz;
    private static double dirX, dirZ = 1.0D;
    private static float bbWidth = 0.6F;
    private static float bbHeight = 1.8F;
    private static int lastElapsedTick = -1;

    // ------------------------------------------------------------------ first-person hand poses
    // Both arms use the same side-relative pose: the main arm is drawn with side = +1/-1 and the
    // off arm mirrored with the opposite side, so the hands stay separated on both sides.
    // All values are camera space before the vanilla arm-base transform.
    private static final HandPose ZERO = new HandPose(0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F);
    /** Both hands raised in front of the face near the top of the frame, clearly not clasped. */
    static final HandPose RAISED_POSE = new HandPose(0.07F, 1.27F, -0.65F, -55.0F, 15.0F, -20.0F);
    /** Hands lowered and aimed forward at the enemy/location with the overflowing energy between them. */
    static final HandPose AIM_POSE = new HandPose(-0.40F, 0.36F, -0.07F, -15.0F, 10.0F, 20.0F);

    record HandPose(float tx, float ty, float tz, float rx, float ry, float rz) {
        HandPose lerp(HandPose o, float t) {
            return new HandPose(
                    Mth.lerp(t, tx, o.tx), Mth.lerp(t, ty, o.ty), Mth.lerp(t, tz, o.tz),
                    Mth.lerp(t, rx, o.rx), Mth.lerp(t, ry, o.ry), Mth.lerp(t, rz, o.rz)
            );
        }

        HandPose add(float dx, float dy, float dz, float drx, float dry, float drz) {
            return new HandPose(tx + dx, ty + dy, tz + dz, rx + drx, ry + dry, rz + drz);
        }

        void apply(PoseStack poseStack, float side) {
            poseStack.translate(tx * side, ty, tz);
            poseStack.mulPose(Axis.YP.rotationDegrees(ry * side));
            poseStack.mulPose(Axis.ZP.rotationDegrees(rz * side));
            poseStack.mulPose(Axis.XP.rotationDegrees(rx));
        }
    }

    private SlimeFx() {}

    // ------------------------------------------------------------------ lifecycle

    public static void start(S2CChargedStartPacket msg) {
        active = true;
        attackerEntityId = msg.attackerEntityId();
        targetEntityId = msg.targetEntityId();
        localTicks = 0;
        ax = msg.attackerX();
        ay = msg.attackerY();
        az = msg.attackerZ();
        ix = msg.impactX();
        iy = msg.impactY();
        iz = msg.impactZ();
        dirX = msg.dirX();
        dirZ = msg.dirZ();
        double len = Math.sqrt(dirX * dirX + dirZ * dirZ);
        if (len < 1.0E-4D) {
            Vec3 aim = SlimeTimeline.aimDir(ax, ay, az, ix, iy, iz);
            dirX = aim.x;
            dirZ = aim.z;
            len = Math.sqrt(dirX * dirX + dirZ * dirZ);
        }
        if (len < 1.0E-4D) {
            dirX = 0.0D;
            dirZ = 1.0D;
        } else {
            dirX /= len;
            dirZ /= len;
        }
        bbWidth = Math.max(0.3F, msg.bbWidth());
        bbHeight = Math.max(0.9F, msg.bbHeight());
        lastElapsedTick = 0;
        playMainTrack();
    }

    private static void playMainTrack() {
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc.getSoundManager() != null) {
                mc.getSoundManager().play(SimpleSoundInstance.forUI(ModSounds.SLIME_ALTER.get(), 1.0F, 1.0F));
            }
        } catch (RuntimeException ignored) {
        }
    }

    public static void tick() {
        if (!active) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            stop();
            return;
        }
        if (mc.isPaused()) {
            return;
        }
        localTicks++;
        int t = localTicks;
        if (t > SlimeTimeline.END + 12) {
            stop();
            return;
        }
        int prev = lastElapsedTick;
        if (prev < 0 || t - prev > 4) {
            prev = Math.max(0, t - 1);
        }
        fireCrossedEvents(prev, t);
        lastElapsedTick = t;
    }

    private static void fireCrossedEvents(int prev, int t) {
        if (prev < SlimeTimeline.ORB_START && t >= SlimeTimeline.ORB_START) {
            playUiSound(SoundEvents.RESPAWN_ANCHOR_CHARGE, 1.85F, 0.32F);
            playUiSound(SoundEvents.AMETHYST_BLOCK_CHIME, 1.65F, 0.36F);
        }
        if (prev < SlimeTimeline.BURST && t >= SlimeTimeline.BURST) {
            playUiSound(SoundEvents.BEACON_ACTIVATE, 1.35F, 0.48F);
            playUiSound(SoundEvents.FIREWORK_ROCKET_LARGE_BLAST, 1.05F, 0.62F);
            playUiSound(SoundEvents.AMETHYST_BLOCK_CHIME, 0.75F, 0.50F);
        }
        if (prev < SlimeTimeline.LOWER_START && t >= SlimeTimeline.LOWER_START) {
            playUiSound(SoundEvents.PLAYER_ATTACK_SWEEP, 0.70F, 0.55F);
        }
        if (prev < SlimeTimeline.AIM && t >= SlimeTimeline.AIM) {
            playUiSound(SoundEvents.PLAYER_ATTACK_SWEEP, 1.45F, 0.60F);
            playUiSound(SoundEvents.BEACON_ACTIVATE, 1.70F, 0.34F);
        }
        if (prev < SlimeTimeline.IMPACT && t >= SlimeTimeline.IMPACT) {
            playUiSound(SoundEvents.AMETHYST_BLOCK_CHIME, 1.95F, 0.52F);
            playUiSound(SoundEvents.FIREWORK_ROCKET_TWINKLE, 1.30F, 0.55F);
        }
        if (prev < SlimeTimeline.EXPLOSION && t >= SlimeTimeline.EXPLOSION) {
            playUiSound(SoundEvents.GENERIC_EXPLODE, 0.72F, 0.95F);
            playUiSound(SoundEvents.LIGHTNING_BOLT_THUNDER, 1.30F, 0.46F);
            playUiSound(SoundEvents.FIREWORK_ROCKET_LARGE_BLAST, 0.82F, 0.80F);
        }
        if (prev < SlimeTimeline.END && t >= SlimeTimeline.END) {
            playUiSound(SoundEvents.BEACON_DEACTIVATE, 0.90F, 0.55F);
        }
    }

    private static void playUiSound(SoundEvent sound, float pitch, float volume) {
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc.getSoundManager() != null) {
                mc.getSoundManager().play(SimpleSoundInstance.forUI(sound, pitch, volume));
            }
        } catch (RuntimeException ignored) {
        }
    }

    private static void stop() {
        active = false;
        attackerEntityId = -1;
        targetEntityId = -1;
        localTicks = 0;
        lastElapsedTick = -1;
    }

    public static void reset() {
        stop();
    }

    // ------------------------------------------------------------------ queries

    public static boolean isActive() {
        return active;
    }

    public static boolean isLocalAttacker(Minecraft mc) {
        return active && mc.player != null && mc.player.getId() == attackerEntityId;
    }

    public static int getAttackerEntityId() {
        return attackerEntityId;
    }

    public static int getTargetEntityId() {
        return targetEntityId;
    }

    /** Session time in ticks including partial tick, or -1 when the show is not running. */
    public static float elapsed(float partialTick) {
        if (!active) {
            return -1.0F;
        }
        return Math.max(0.0F, (localTicks - 1) + partialTick);
    }

    public static Vec3 attackerPos() {
        return new Vec3(ax, ay, az);
    }

    public static Vec3 impactPos() {
        return new Vec3(ix, iy, iz);
    }

    /** World-space center of the blue orb / overflowing hand energy at session time {@code t}. */
    public static Vec3 energyCenter(float t) {
        return SlimeTimeline.energyCenter(ax, ay, az, ix, iy, iz, t);
    }

    public static Vec3 energyCenterAtLaunch() {
        return SlimeTimeline.energyCenterAtLaunch(ax, ay, az, ix, iy, iz);
    }

    public static Vec3 aimDir() {
        return SlimeTimeline.aimDir(ax, ay, az, ix, iy, iz);
    }

    public static double horizontalDirX() {
        return dirX;
    }

    public static double horizontalDirZ() {
        return dirZ;
    }

    public static float bodyHeight() {
        return bbHeight;
    }

    public static float bodyWidth() {
        return bbWidth;
    }

    /** Camera focus weight: only the casting player's camera follows the straight-line attack. */
    public static float getFocusWeight(float t) {
        if (!active || t < 0.0F) {
            return 0.0F;
        }
        if (!isLocalAttacker(Minecraft.getInstance())) {
            return 0.0F;
        }
        float weight = smooth01(t / 10.0F);
        if (t > SlimeTimeline.END - 12.0F) {
            weight *= 1.0F - smooth01((t - (SlimeTimeline.END - 12.0F)) / 12.0F);
        }
        return weight;
    }

    public static Vec3 getFocusPoint(float t) {
        return new Vec3(ix, iy + 1.0D, iz);
    }

    public static float getShakeAmp(float t) {
        if (!active || !isLocalAttacker(Minecraft.getInstance())) {
            return 0.0F;
        }
        float s = 0.0F;
        s += pulse(t, SlimeTimeline.RAISE, 10.0F, 0.32F);
        s += pulse(t, SlimeTimeline.ORB_START, 8.0F, 0.22F);
        s += pulse(t, SlimeTimeline.BURST, 16.0F, 1.30F);
        if (t >= SlimeTimeline.BURST && t < SlimeTimeline.LOWER_START) {
            float w = window(t, SlimeTimeline.BURST + 8.0F, SlimeTimeline.BURST + 20.0F,
                    SlimeTimeline.LOWER_START - 8.0F, SlimeTimeline.LOWER_START);
            s += (0.16F + 0.06F * (float) Math.sin(t * 0.8D)) * w;
        }
        s += pulse(t, SlimeTimeline.LOWER_START, 12.0F, 0.32F);
        s += pulse(t, SlimeTimeline.AIM, 14.0F, 0.85F);
        if (t >= SlimeTimeline.AIM && t < SlimeTimeline.IMPACT) {
            s += 0.20F + 0.08F * (float) Math.sin(t * 1.1D);
        }
        s += pulse(t, SlimeTimeline.IMPACT, 16.0F, 1.75F);
        s += pulse(t, SlimeTimeline.EXPLOSION, 42.0F, 6.2F);
        if (t >= SlimeTimeline.EXPLOSION + 8.0F && t < SlimeTimeline.EXPLOSION + 78.0F) {
            float rem = 1.0F - (t - SlimeTimeline.EXPLOSION - 8.0F) / 70.0F;
            s += 1.25F * rem * rem * (0.8F + 0.2F * (float) Math.sin(t * 0.9D));
        }
        s += pulse(t, SlimeTimeline.END - 6.0F, 16.0F, 0.32F);
        return s;
    }

    public static float getFovMultiplier(float t) {
        if (!active || t < 0.0F || !isLocalAttacker(Minecraft.getInstance())) {
            return 1.0F;
        }
        float m = 1.0F;
        m -= 0.055F * pulse(t, SlimeTimeline.ORB_START, 20.0F);
        m -= 0.050F * pulse(t, SlimeTimeline.BURST, 22.0F);
        m += 0.075F * pulse(t, SlimeTimeline.AIM, 14.0F);
        m += 0.040F * pulse(t, SlimeTimeline.IMPACT, 12.0F);
        m += 0.145F * pulse(t, SlimeTimeline.EXPLOSION, 36.0F);
        return Mth.clamp(m, 0.60F, 1.50F);
    }

    private static float pulse(float t, float start, float dur) {
        if (t < start || t >= start + dur) {
            return 0.0F;
        }
        return (float) Math.sin(Math.PI * (t - start) / dur);
    }

    private static float pulse(float t, float start, float dur, float amp) {
        if (t < start || t >= start + dur) {
            return 0.0F;
        }
        float u = (t - start) / dur;
        float rem = 1.0F - u;
        return amp * rem * rem;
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

    // ------------------------------------------------------------------ first-person both hands

    /** Whether the custom dual first-person arms should replace the vanilla hands this frame. */
    public static boolean shouldOverrideHand(float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        if (!active || mc.player == null || mc.player.isInvisible() || mc.player.isScoping()) {
            return false;
        }
        if (!isLocalAttacker(mc)) {
            return false;
        }
        float t = elapsed(partialTick);
        return t >= 0.0F && t < SlimeTimeline.FIRST_PERSON_END;
    }

    /** Right-hand-side pose (apply with the arm's side so the off arm is mirrored). */
    public static HandPose getHandPose(float t) {
        if (t < SlimeTimeline.RAISE) {
            return ZERO.lerp(RAISED_POSE, smooth01(t / (float) SlimeTimeline.RAISE));
        }
        if (t < SlimeTimeline.LOWER_START) {
            // Hold both hands up while the orb grows; tremble grows with the energy.
            float charge = Mth.clamp((t - SlimeTimeline.ORB_START) / 100.0F, 0.0F, 1.0F);
            float burst = t >= SlimeTimeline.BURST
                    ? 0.035F * (float) Math.exp(-(t - SlimeTimeline.BURST) / 7.0D) : 0.0F;
            float amp = 0.004F + 0.012F * charge + burst;
            return RAISED_POSE.add(
                    amp * (float) Math.sin(t * 1.9D),
                    amp * 0.8F * (float) Math.cos(t * 2.3D),
                    -burst * 0.4F,
                    amp * 130.0F * (float) Math.sin(t * 2.1D + 0.4D),
                    amp * 35.0F * (float) Math.cos(t * 1.6D),
                    amp * 110.0F * (float) Math.cos(t * 1.4D + 0.9D)
            );
        }
        if (t < SlimeTimeline.AIM) {
            float u = Mth.clamp((t - SlimeTimeline.LOWER_START)
                    / (float) (SlimeTimeline.AIM - SlimeTimeline.LOWER_START), 0.0F, 1.0F);
            HandPose pose = RAISED_POSE.lerp(AIM_POSE, smooth01(u));
            float amp = 0.006F + 0.006F * u;
            return pose.add(
                    amp * (float) Math.sin(t * 2.2D),
                    amp * 0.7F * (float) Math.cos(t * 2.6D),
                    0.0F,
                    amp * 90.0F * (float) Math.sin(t * 2.0D),
                    0.0F,
                    amp * 70.0F * (float) Math.cos(t * 1.8D)
            );
        }
        if (t < SlimeTimeline.AIM + 90) {
            // Aimed at the target: hands shake with the overflowing energy, then kick at explosion.
            float pressure = Mth.clamp((t - SlimeTimeline.AIM) / 60.0F, 0.0F, 1.0F);
            float amp = 0.007F + 0.014F * pressure;
            float kick = 0.0F;
            if (t >= SlimeTimeline.EXPLOSION && t < SlimeTimeline.EXPLOSION + 16.0F) {
                kick = (float) Math.sin(Math.PI * (t - SlimeTimeline.EXPLOSION) / 16.0F);
            }
            return AIM_POSE.add(
                    amp * (float) Math.sin(t * 2.4D) + 0.055F * kick,
                    amp * 0.8F * (float) Math.cos(t * 2.9D),
                    +0.03F * kick,
                    amp * 100.0F * (float) Math.sin(t * 2.2D + 0.3D) - 6.0F * kick,
                    amp * 30.0F * (float) Math.cos(t * 1.7D),
                    amp * 60.0F * (float) Math.cos(t * 1.9D + 0.6D)
            );
        }
        // Lower the aimed arms back to rest as the smoke settles.
        float u = Mth.clamp((t - (SlimeTimeline.AIM + 90))
                / (float) (SlimeTimeline.FIRST_PERSON_END - (SlimeTimeline.AIM + 90)), 0.0F, 1.0F);
        return AIM_POSE.lerp(ZERO, easeInOutCubic(u));
    }

    public static void applyHandPose(PoseStack poseStack, float partialTick, float side) {
        float t = elapsed(partialTick);
        if (t < 0.0F || t >= SlimeTimeline.FIRST_PERSON_END) {
            return;
        }
        getHandPose(t).apply(poseStack, side);
    }

    private static float smooth01(float x) {
        x = Mth.clamp(x, 0.0F, 1.0F);
        return x * x * (3.0F - 2.0F * x);
    }

    private static float easeInOutCubic(float x) {
        x = Mth.clamp(x, 0.0F, 1.0F);
        return x < 0.5F ? 4.0F * x * x * x : 1.0F - (float) Math.pow(-2.0F * x + 2.0F, 3) / 2.0F;
    }
}

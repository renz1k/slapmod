package com.mrdim.slapmod.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.mrdim.slapmod.common.ChargedVariant;
import com.mrdim.slapmod.common.ExcaliburTimeline;
import com.mrdim.slapmod.common.SlimeTimeline;
import com.mrdim.slapmod.network.C2SChargedSlapPacket;
import com.mrdim.slapmod.network.C2SSlapPacket;
import com.mrdim.slapmod.network.NetworkHandler;
import com.mrdim.slapmod.network.S2CChargedStartPacket;
import com.mrdim.slapmod.registry.ModSounds;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.phys.Vec3;

import java.util.Locale;

/**
 * Client-side state, input and timeline events for the charged "Excalibur Alter" slap.
 *
 * <p>Every value is local and derived from the server's start packet plus the shared
 * {@link ExcaliburTimeline}: the audio track starts with the session, and all aura, swing,
 * contact, launch, landing and sky-beam visuals are generated procedurally by
 * {@link ExcaliburRenderer} and {@link ExcaliburOverlay}.
 */
public final class ExcaliburFx {
    // ------------------------------------------------------------------ session state
    private static boolean active;
    private static int attackerEntityId = -1;
    private static int targetEntityId = -1;
    private static long startGameTime;
    private static double ax, ay, az;
    private static double tx, ty, tz;
    private static double lx, ly, lz;
    private static double dirX, dirZ = 1.0D;
    private static float bbWidth = 0.6F;
    private static float bbHeight = 1.8F;
    private static int lastElapsedTick = -1;

    // ------------------------------------------------------------------ charge (hold) state
    private static boolean holding;
    private static boolean chargedSent;
    private static int holdTicks;
    private static int holdTargetId = -1;

    // First-person hand poses (camera space, before the vanilla arm-base transform).
    // WINDUP sits visibly inside the frame at the lower-right (hand raised naturally, not up at
    // mid-screen), and the charging / swing arcs pass through mid poses so the arm never leaves
    // the camera view.
    private static final HandPose WINDUP_POSE = new HandPose(0.51F, 0.72F, -0.15F, -25.0F, -35.0F, -55.0F);
    private static final HandPose CHARGE_MID_POSE = new HandPose(0.20F, 0.52F, -0.12F, -10.0F, -18.0F, -26.0F);
    private static final HandPose SWING_MID_POSE = new HandPose(-0.18F, 0.66F, -0.35F, -22.0F, 0.0F, 5.0F);
    private static final HandPose CONTACT_POSE = new HandPose(0.0F, -0.06F, -0.54F, -20.0F, 34.0F, 66.0F);

    private record HandPose(float tx, float ty, float tz, float rx, float ry, float rz) {
        static final HandPose ZERO = new HandPose(0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F);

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

    private ExcaliburFx() {}

    // ------------------------------------------------------------------ lifecycle

    /** Called on the client when the server broadcasts a charged-show start. */
    public static void start(S2CChargedStartPacket msg) {
        active = true;
        attackerEntityId = msg.attackerEntityId();
        targetEntityId = msg.targetEntityId();
        startGameTime = msg.startGameTime();
        ax = msg.attackerX();
        ay = msg.attackerY();
        az = msg.attackerZ();
        tx = msg.targetX();
        ty = msg.targetY();
        tz = msg.targetZ();
        lx = msg.landingX();
        ly = msg.landingY();
        lz = msg.landingZ();
        dirX = msg.dirX();
        dirZ = msg.dirZ();
        double len = Math.sqrt(dirX * dirX + dirZ * dirZ);
        if (len < 1.0E-4D) {
            dirX = 0.0D;
            dirZ = 1.0D;
        } else {
            dirX /= len;
            dirZ /= len;
        }
        bbWidth = Math.max(0.3F, msg.bbWidth());
        bbHeight = Math.max(0.9F, msg.bbHeight());
        lastElapsedTick = -1;

        holding = false;
        chargedSent = false;
        holdTicks = 0;
        holdTargetId = -1;

        playMainTrack();
    }

    private static void playMainTrack() {
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc.getSoundManager() != null) {
                mc.getSoundManager().play(SimpleSoundInstance.forUI(ModSounds.EXCALIBUR_ALTER.get(), 1.0F, 1.0F));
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
        int t = (int) (mc.level.getGameTime() - startGameTime);
        if (t > ExcaliburTimeline.END + 12) {
            stop();
            return;
        }
        if (t < 0) {
            return;
        }
        int prev = lastElapsedTick;
        if (prev < 0) {
            prev = -1;
        }
        if (t - prev > 4) {
            // Recovered from a lag spike/stall: do not dump every missed sound at once.
            prev = t - 4;
        }
        fireCrossedEvents(prev, t);
        lastElapsedTick = t;
    }

    private static void fireCrossedEvents(int prev, int t) {
        if (prev < ExcaliburTimeline.BURST && t >= ExcaliburTimeline.BURST) {
            playUiSound(SoundEvents.FIREWORK_ROCKET_LARGE_BLAST, 0.80F, 1.00F);
            playUiSound(SoundEvents.RESPAWN_ANCHOR_CHARGE, 1.45F, 0.75F);
        }
        if (prev < ExcaliburTimeline.SWING_START && t >= ExcaliburTimeline.SWING_START) {
            playUiSound(SoundEvents.PLAYER_ATTACK_SWEEP, 0.70F, 1.00F);
        }
        if (prev < ExcaliburTimeline.CONTACT && t >= ExcaliburTimeline.CONTACT) {
            playUiSound(SoundEvents.PLAYER_ATTACK_CRIT, 0.55F, 1.00F);
            playUiSound(SoundEvents.GENERIC_EXPLODE, 0.78F, 1.45F);
            playUiSound(SoundEvents.RESPAWN_ANCHOR_CHARGE, 0.70F, 1.00F);
        }
        if (prev < ExcaliburTimeline.LAUNCH && t >= ExcaliburTimeline.LAUNCH) {
            playUiSound(SoundEvents.GENERIC_EXPLODE, 1.25F, 0.95F);
            playUiSound(SoundEvents.FIREWORK_ROCKET_LARGE_BLAST, 1.30F, 0.90F);
        }
        if (prev < ExcaliburTimeline.FULL_SPEED && t >= ExcaliburTimeline.FULL_SPEED) {
            playUiSound(SoundEvents.PLAYER_ATTACK_SWEEP, 1.35F, 0.80F);
        }
        if (prev < ExcaliburTimeline.LAND && t >= ExcaliburTimeline.LAND) {
            playUiSound(SoundEvents.GENERIC_EXPLODE, 0.55F, 2.00F);
            playUiSound(SoundEvents.LIGHTNING_BOLT_THUNDER, 1.05F, 1.35F);
            playUiSound(SoundEvents.FIREWORK_ROCKET_LARGE_BLAST, 0.65F, 1.20F);
        }
        if (prev < ExcaliburTimeline.BEAM_START && t >= ExcaliburTimeline.BEAM_START) {
            playUiSound(SoundEvents.LIGHTNING_BOLT_THUNDER, 0.80F, 1.55F);
            playUiSound(SoundEvents.BEACON_ACTIVATE, 0.60F, 1.10F);
            playUiSound(SoundEvents.FIREWORK_ROCKET_TWINKLE, 0.50F, 1.00F);
            playUiSound(SoundEvents.WARDEN_SONIC_BOOM, 1.55F, 0.55F);
        }
        if (prev < ExcaliburTimeline.BEAM_END && t >= ExcaliburTimeline.BEAM_END) {
            playUiSound(SoundEvents.FIREWORK_ROCKET_TWINKLE, 0.72F, 0.80F);
            playUiSound(SoundEvents.BEACON_DEACTIVATE, 0.85F, 0.75F);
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
        lastElapsedTick = -1;
    }

    /** Full client reset (disconnect / leaving world). */
    public static void reset() {
        stop();
        resetCharge();
    }

    private static void resetCharge() {
        holding = false;
        chargedSent = false;
        holdTicks = 0;
        holdTargetId = -1;
    }

    // ------------------------------------------------------------------ input

    /**
     * Handles the slap key each client tick:
     * <ul>
     *     <li>Shift + slap key opens the small variant selector (Excalibur Morgan / Slime);</li>
     *     <li>a quick tap performs the classic slap on release;</li>
     *     <li>holding while aiming fires the currently selected charged cinematic: Morgan needs
     *     a melee-reach target, Slime accepts any enemy or aimed block location up to 100 blocks.</li>
     * </ul>
     */
    public static void handleInput(Minecraft mc, LocalPlayer player) {
        boolean screenOpen = mc.screen != null;
        boolean selectorRequested = false;
        int presses = 0;
        while (KeyBindings.SLAP_KEY.consumeClick()) {
            if (!screenOpen && player.isShiftKeyDown()) {
                selectorRequested = true;
            } else {
                presses++;
            }
        }
        if (selectorRequested) {
            // Shift + slap key: pick which charged cinematic the next hold will use.
            mc.setScreen(new ChargedVariantScreen());
            resetCharge();
            return;
        }
        if (screenOpen || !player.isAlive() || player.isSpectator()) {
            resetCharge();
            return;
        }
        if (isLocalAttacker(mc) || SlimeFx.isLocalAttacker(mc)) {
            // The local player is busy performing the cinematic; swallow any input.
            resetCharge();
            return;
        }

        ChargedVariant variant = ChargedVariantState.getSelected();
        if (presses > 0 && !holding) {
            if (ClientState.getCooldownTicks() > 0) {
                showCooldown(player);
            } else if (variant == ChargedVariant.SLIME) {
                // Slime can be charged while aiming at an enemy OR a block location up to 100 blocks.
                if (ClientEvents.findChargedAim(player) == null) {
                    // Looking at empty sky with nothing in range: classic whiff happens immediately.
                    NetworkHandler.CHANNEL.sendToServer(new C2SSlapPacket(-1));
                } else {
                    holding = true;
                    chargedSent = false;
                    holdTicks = 0;
                    holdTargetId = -1;
                }
            } else {
                int targetId = ClientEvents.findSlapTargetId(player);
                if (targetId < 0) {
                    // Nothing in reach: classic whiff happens immediately.
                    NetworkHandler.CHANNEL.sendToServer(new C2SSlapPacket(-1));
                } else {
                    holding = true;
                    chargedSent = false;
                    holdTicks = 0;
                    holdTargetId = targetId;
                }
            }
        }

        if (!holding) {
            return;
        }
        if (ClientState.getCooldownTicks() > 0 && !chargedSent) {
            resetCharge();
            return;
        }
        if (!KeyBindings.SLAP_KEY.isDown()) {
            // Released: either fire the classic slap or (if already charged) nothing.
            if (!active && !chargedSent && !SlimeFx.isActive()) {
                int id = ClientEvents.findSlapTargetId(player);
                NetworkHandler.CHANNEL.sendToServer(new C2SSlapPacket(id));
            }
            resetCharge();
            return;
        }

        holdTicks++;
        int holdDuration = variant == ChargedVariant.SLIME
                ? SlimeTimeline.HOLD_TICKS : ExcaliburTimeline.HOLD_TICKS;
        if (!chargedSent && holdTicks >= holdDuration) {
            if (variant == ChargedVariant.SLIME) {
                ClientEvents.ChargedAim aim = ClientEvents.findChargedAim(player);
                if (aim != null) {
                    holdTargetId = aim.targetId();
                    chargedSent = true;
                    NetworkHandler.CHANNEL.sendToServer(new C2SChargedSlapPacket(
                            ChargedVariant.SLIME.id(), aim.targetId(), aim.x(), aim.y(), aim.z()));
                } else {
                    // Lost the aim mid-charge; keep holding and restart the charge.
                    holdTicks = 0;
                }
            } else {
                int id = ClientEvents.findSlapTargetId(player);
                if (id >= 0) {
                    holdTargetId = id;
                    chargedSent = true;
                    NetworkHandler.CHANNEL.sendToServer(new C2SChargedSlapPacket(
                            ChargedVariant.EXCALIBUR_MORGAN.id(), id, 0.0D, 0.0D, 0.0D));
                } else {
                    // Lost the target mid-charge; keep holding and restart the charge.
                    holdTicks = 0;
                }
            }
        }
    }

    private static void showCooldown(LocalPlayer player) {
        String seconds = String.format(Locale.ROOT, "%.1f", ClientState.getCooldownTicks() / 20.0F);
        player.displayClientMessage(
                Component.translatable("message.slapmod.cooldown", seconds).withStyle(ChatFormatting.RED),
                true
        );
    }

    // ------------------------------------------------------------------ queries

    public static boolean isActive() {
        return active;
    }

    /** Whether the local player is the attacker of the active cinematic. */
    public static boolean isLocalAttacker(Minecraft mc) {
        return active && mc.player != null && mc.player.getId() == attackerEntityId;
    }

    public static boolean isLocalAttacker() {
        return isLocalAttacker(Minecraft.getInstance());
    }

    public static boolean isLocalTarget(Minecraft mc) {
        return active && mc.player != null && mc.player.getId() == targetEntityId;
    }

    public static int getAttackerEntityId() {
        return attackerEntityId;
    }

    public static int getTargetEntityId() {
        return targetEntityId;
    }

    public static boolean isHolding() {
        return holding && !active;
    }

    public static boolean isCharging() {
        return holding && !active && holdTicks >= 1;
    }

    public static boolean isChargedReady() {
        return holding && !active && holdTicks >= ExcaliburTimeline.HOLD_TICKS;
    }

    public static float getChargeProgress(float partialTick) {
        if (!holding || active) {
            return 0.0F;
        }
        return Mth.clamp((holdTicks + partialTick) / (float) ExcaliburTimeline.HOLD_TICKS, 0.0F, 1.0F);
    }

    /** Session time in ticks including partial tick, or -1 when no cinematic is running. */
    public static float elapsed(float partialTick) {
        if (!active) {
            return -1.0F;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return -1.0F;
        }
        return (float) (mc.level.getGameTime() - startGameTime) + partialTick;
    }

    public static Vec3 attackerPos() {
        return new Vec3(ax, ay, az);
    }

    public static Vec3 landingPos() {
        return new Vec3(lx, ly, lz);
    }

    /** Target's original (pre-launch) anchor position. */
    public static Vec3 targetAnchor() {
        return new Vec3(tx, ty, tz);
    }

    /** Target hitbox height captured at session start. */
    public static float bodyHeight() {
        return bbHeight;
    }

    /** Target feet position at session time {@code t}. */
    public static Vec3 targetPos(float t) {
        if (t < ExcaliburTimeline.LAUNCH) {
            return new Vec3(tx, ty, tz);
        }
        if (t >= ExcaliburTimeline.LAND) {
            return new Vec3(lx, ly, lz);
        }
        return ExcaliburTimeline.flightPos(tx, ty, tz, lx, ly, lz, t);
    }

    public static double buttRadius() {
        return ExcaliburTimeline.buttRadius(bbWidth);
    }

    /** Butt point at session time {@code t} (pinned anchor before launch, moving with the target). */
    public static Vec3 buttPos(float t) {
        Vec3 p = targetPos(t);
        return ExcaliburTimeline.buttPoint(p.x, p.y, p.z, dirX, dirZ, buttRadius(), bbHeight);
    }

    /** Right-hand position in front of the attacker's shoulder (windup hand point). */
    public static Vec3 windupHand() {
        double tremble = 0.02D * Math.sin(startGameTime * 0.3D + 1.7D);
        double rightX = -dirZ;
        double rightZ = dirX;
        return new Vec3(
                ax + dirX * (0.05D + tremble) + rightX * 0.42D,
                ay + 1.58D + tremble,
                az + dirZ * (0.05D - tremble) + rightZ * 0.42D
        );
    }

    /** Animated hand position along the swing/contact arc (matches the server event points). */
    public static Vec3 handPos(float t) {
        if (t < ExcaliburTimeline.SWING_START) {
            return windupHand();
        }
        Vec3 butt = buttPos(t);
        if (t < ExcaliburTimeline.LAUNCH) {
            if (t < ExcaliburTimeline.CONTACT) {
                double u = (t - ExcaliburTimeline.SWING_START) / (double) (ExcaliburTimeline.CONTACT - ExcaliburTimeline.SWING_START);
                double e = u * u;
                Vec3 wind = windupHand();
                return new Vec3(
                        Mth.lerp(e, wind.x, butt.x),
                        Mth.lerp(e, wind.y, butt.y) + 0.30D * Math.sin(Math.PI * e),
                        Mth.lerp(e, wind.z, butt.z)
                );
            }
            return butt;
        }
        Vec3 p = targetPos(t);
        return new Vec3(p.x, p.y + bbHeight * 0.5D, p.z);
    }

    /** Camera focus weight (0..1): ease onto the target's butt, track the flight, watch the landing/beam. */
    public static float getFocusWeight(float t) {
        if (!active || t < 0.0F) {
            return 0.0F;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && mc.player.getId() == targetEntityId) {
            // The local target keeps their own forward-facing flight camera.
            return 0.0F;
        }
        float weight;
        if (t < 18.0F) {
            float u = Mth.clamp(t / 18.0F, 0.0F, 1.0F);
            weight = u * u * (3.0F - 2.0F * u);
        } else {
            weight = 1.0F;
        }
        if (t > 520.0F) {
            float u = Mth.clamp((t - 520.0F) / 50.0F, 0.0F, 1.0F);
            weight *= 1.0F - u * u * (3.0F - 2.0F * u);
        }
        return weight;
    }

    /** World-space camera focus point at session time {@code t} (before beam ends). */
    public static Vec3 getFocusPoint(float t) {
        if (t < ExcaliburTimeline.LAUNCH) {
            return buttPos(t);
        }
        if (t < ExcaliburTimeline.LAND) {
            Vec3 p = targetPos(t);
            return new Vec3(p.x, p.y + bbHeight * 0.45D, p.z);
        }
        return new Vec3(lx, ly + 2.2D, lz);
    }

    public static float getShakeAmp(float t) {
        if (!active) {
            return 0.0F;
        }
        float s = 0.0F;
        s += shakePulse(t, ExcaliburTimeline.BURST, 10, 0.9F);
        s += shakePulse(t, ExcaliburTimeline.SWING_START, 12, 0.5F);
        s += shakePulse(t, ExcaliburTimeline.CONTACT, 22, 2.5F);
        s += shakePulse(t, ExcaliburTimeline.LAUNCH, 18, 2.7F);
        s += shakePulse(t, ExcaliburTimeline.FULL_SPEED, 22, 1.4F);
        s += shakePulse(t, ExcaliburTimeline.LAND, 34, 5.4F);
        if (t >= ExcaliburTimeline.BEAM_START && t < ExcaliburTimeline.BEAM_END) {
            float fi = Math.min(1.0F, (t - ExcaliburTimeline.BEAM_START) / 6.0F);
            float fo = Math.min(1.0F, (ExcaliburTimeline.BEAM_END - t) / 28.0F);
            s += 3.8F * fi * fo * (0.72F + 0.20F * (float) Math.sin(t * 0.9F) + 0.08F * (float) Math.sin(t * 2.7F));
        }
        s += shakePulse(t, ExcaliburTimeline.BEAM_END, 20, 1.6F);
        return s;
    }

    private static float shakePulse(float t, int start, int dur, float amp) {
        if (t < start || t >= start + dur) {
            return 0.0F;
        }
        float rem = 1.0F - (t - start) / dur;
        return amp * rem * rem;
    }

    /** Multiplier applied on top of the current FOV while the cinematic is active. */
    public static float getFovMultiplier(float t) {
        if (!active || t < 0.0F) {
            return 1.0F;
        }
        float m = 1.0F;
        m -= 0.055F * pulse(t, ExcaliburTimeline.BURST, 24);
        m -= 0.17F * window(t, 174, 186, 240, 264);
        m += 0.14F * pulse(t, ExcaliburTimeline.LAUNCH, 42);
        m += 0.045F * window(t, 280, 330, 418, 452);
        m += 0.10F * pulse(t, ExcaliburTimeline.LAND, 28);
        m += 0.12F * window(t, 476, 494, 700, 730);
        return Mth.clamp(m, 0.55F, 1.55F);
    }

    private static float pulse(float t, float start, float dur) {
        if (t < start || t >= start + dur) {
            return 0.0F;
        }
        return (float) Math.sin(Math.PI * (t - start) / dur);
    }

    private static float window(float t, float inStart, float inEnd, float outStart, float outEnd) {
        float a;
        if (t <= inStart) {
            a = 0.0F;
        } else if (t >= inEnd) {
            a = 1.0F;
        } else {
            float u = (t - inStart) / (inEnd - inStart);
            a = u * u * (3.0F - 2.0F * u);
        }
        float b;
        if (t <= outStart) {
            b = 1.0F;
        } else if (t >= outEnd) {
            b = 0.0F;
        } else {
            float u = (t - outStart) / (outEnd - outStart);
            b = 1.0F - u * u * (3.0F - 2.0F * u);
        }
        return a * b;
    }

    // ------------------------------------------------------------------ first-person hand

    /** Whether the custom first-person hand pose should replace the vanilla hand this frame. */
    public static boolean shouldOverrideHand(float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.player.isInvisible() || mc.player.isScoping()) {
            return false;
        }
        if (isCharging()) {
            return true;
        }
        float t = elapsed(partialTick);
        return isLocalAttacker(mc) && t >= 0.0F && t < ExcaliburTimeline.FIRST_PERSON_END;
    }

    /** Applies the charging / cinematic first-person hand transform to {@code poseStack}. */
    public static void applyFirstPersonTransform(PoseStack poseStack, float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return;
        }
        float side = mc.player.getMainArm() == HumanoidArm.RIGHT ? 1.0F : -1.0F;
        float t = elapsed(partialTick);
        HandPose pose = null;

        if (isLocalAttacker(mc) && t >= 0.0F && t < ExcaliburTimeline.FIRST_PERSON_END) {
            if (t < ExcaliburTimeline.SWING_START) {
                // The hand is already cocked in the visible wind-up pose when the show starts;
                // keep it in frame and let it tremble/charge until the swing.
                pose = WINDUP_POSE;
                float tr = Mth.clamp((t - ExcaliburTimeline.AURA_START)
                        / (float) (ExcaliburTimeline.SWING_START - ExcaliburTimeline.AURA_START), 0.0F, 1.0F);
                float amp = 0.004F + 0.016F * tr;
                // Burst kick at 1:20.
                float kick = shakePulse(t, ExcaliburTimeline.BURST, 10, 0.05F);
                amp += kick;
                pose = pose.add(
                        amp * (float) Math.sin(t * 1.9D),
                        amp * 0.7F * (float) Math.cos(t * 2.3D),
                        -kick * 0.6F,
                        amp * 180.0F * (float) Math.sin(t * 2.1D + 0.5D),
                        amp * 40.0F * (float) Math.cos(t * 1.4D),
                        amp * 160.0F * (float) Math.cos(t * 1.7D + 1.1D)
                );
            } else if (t < ExcaliburTimeline.CONTACT) {
                float u = (t - ExcaliburTimeline.SWING_START)
                        / (float) (ExcaliburTimeline.CONTACT - ExcaliburTimeline.SWING_START);
                // Piano-wire swing that passes through a centered mid pose and never leaves the frame.
                pose = swingPose(u);
                float amp = 0.014F * (1.0F - u);
                pose = pose.add(
                        amp * (float) Math.sin(t * 2.5D),
                        amp * 0.6F * (float) Math.cos(t * 2.9D),
                        0.0F, 0.0F, 0.0F,
                        amp * 120.0F * (float) Math.sin(t * 2.2D)
                );
            } else if (t < ExcaliburTimeline.LAUNCH) {
                float u = (t - ExcaliburTimeline.CONTACT)
                        / (float) (ExcaliburTimeline.LAUNCH - ExcaliburTimeline.CONTACT);
                // Pressed palm, deep slow-motion hold with a heavy shudder.
                float amp = 0.016F * (1.0F - 0.45F * u);
                float press = 0.03F * (float) Math.sin(t * 1.3D) + 0.02F * (float) Math.sin(u * Math.PI * 3.0D);
                pose = CONTACT_POSE.add(
                        amp * (float) Math.sin(t * 2.0D),
                        amp * 0.8F * (float) Math.cos(t * 2.4D),
                        press - 0.03F * (float) Math.sin(Math.PI * Math.min(1.0F, u * 2.5F)),
                        amp * 90.0F * (float) Math.sin(t * 1.8D + 0.7D),
                        amp * 30.0F * (float) Math.cos(t * 2.1D),
                        amp * 50.0F * (float) Math.cos(t * 1.5D)
                );
            } else {
                float u = Mth.clamp((t - ExcaliburTimeline.LAUNCH)
                        / (float) (ExcaliburTimeline.FIRST_PERSON_END - ExcaliburTimeline.LAUNCH), 0.0F, 1.0F);
                pose = CONTACT_POSE.lerp(HandPose.ZERO, easeInOutCubic(u));
            }
        } else if (isCharging()) {
            float p = getChargeProgress(partialTick);
            float e = smoothstep(p);
            float tr = 0.006F + 0.018F * e;
            pose = chargePose(p).add(
                    tr * (float) Math.sin(holdTicks * 1.7D + partialTick),
                    tr * 0.8F * (float) Math.cos(holdTicks * 2.3D + partialTick),
                    0.0F,
                    tr * 95.0F * (float) Math.sin(holdTicks * 2.1D + 0.5D),
                    0.0F,
                    tr * 80.0F * (float) Math.cos(holdTicks * 1.3D)
            );
        }

        if (pose != null) {
            pose.apply(poseStack, side);
        }
    }

    /** Hold-to-charge arm raise: ZERO -> right-middle -> visible lower-right wind-up, all in frame. */
    private static HandPose chargePose(float p) {
        float e = smoothstep(p);
        if (e < 0.5F) {
            return HandPose.ZERO.lerp(CHARGE_MID_POSE, e * 2.0F);
        }
        return CHARGE_MID_POSE.lerp(WINDUP_POSE, (e - 0.5F) * 2.0F);
    }

    /** Swing arc: wind-up -> centered mid pose -> palm-on-crosshair contact. */
    private static HandPose swingPose(float u) {
        float e = Mth.clamp(u, 0.0F, 1.0F);
        e *= e;
        if (e < 0.5F) {
            return WINDUP_POSE.lerp(SWING_MID_POSE, e * 2.0F);
        }
        return SWING_MID_POSE.lerp(CONTACT_POSE, (e - 0.5F) * 2.0F);
    }

    private static float smoothstep(float t) {
        t = Mth.clamp(t, 0.0F, 1.0F);
        return t * t * (3.0F - 2.0F * t);
    }

    private static float easeOutCubic(float t) {
        float inv = 1.0F - Mth.clamp(t, 0.0F, 1.0F);
        return 1.0F - inv * inv * inv;
    }

    private static float easeInOutCubic(float t) {
        t = Mth.clamp(t, 0.0F, 1.0F);
        return t < 0.5F ? 4.0F * t * t * t : 1.0F - (float) Math.pow(-2.0F * t + 2.0F, 3) / 2.0F;
    }
}

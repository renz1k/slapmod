package com.mrdim.slapmod.server;

import com.mrdim.slapmod.SlapMod;
import com.mrdim.slapmod.common.ChargedVariant;
import com.mrdim.slapmod.common.ExcaliburTimeline;
import com.mrdim.slapmod.common.SlapStyle;
import com.mrdim.slapmod.common.SlimeTimeline;
import com.mrdim.slapmod.network.NetworkHandler;
import com.mrdim.slapmod.network.S2CCooldownSyncPacket;
import com.mrdim.slapmod.network.S2CSlapAnimPacket;
import com.mrdim.slapmod.registry.ModSounds;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.entity.PartEntity;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.network.PacketDistributor;
import org.joml.Vector3f;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class SlapLogic {
    private static final Logger LOGGER = LoggerFactory.getLogger("slapmod");
    private static final Map<UUID, Long> COOLDOWN_END_TICK = new ConcurrentHashMap<>();
    private static final List<Shockwave> SHOCKWAVES = new ArrayList<>();
    private static final List<PendingImpact> PENDING_IMPACTS = new ArrayList<>();
    private static final Map<UUID, ForcedFacing> FORCED_FACING = new ConcurrentHashMap<>();

    private static final int TURN_STEP_DEGREES = 90;
    private static final int SPRINT_SHOCKWAVE_TICKS = 12;
    private static final int ULTRA_SHOCKWAVE_TICKS = 20;

    private static final DustParticleOptions SLAP_SPARK =
            new DustParticleOptions(new Vector3f(1.0F, 0.36F, 0.56F), 1.15F);
    private static final DustParticleOptions BUTT_PINK =
            new DustParticleOptions(new Vector3f(1.0F, 0.50F, 0.68F), 1.45F);
    private static final DustParticleOptions ULTRA_GOLD =
            new DustParticleOptions(new Vector3f(1.0F, 0.82F, 0.36F), 1.60F);
    private static final DustParticleOptions ULTRA_CYAN =
            new DustParticleOptions(new Vector3f(0.45F, 0.88F, 1.0F), 1.50F);

    private static final class Shockwave {
        final ServerLevel level;
        final Vec3 center;
        final SlapStyle style;
        final int maxAge;
        final float maxRadius;
        int age;

        Shockwave(ServerLevel level, Vec3 center, SlapStyle style, int maxAge, float maxRadius) {
            this.level = level;
            this.center = center;
            this.style = style;
            this.maxAge = maxAge;
            this.maxRadius = maxRadius;
        }
    }

    /** A mob briefly held facing away from the attacker so its butt is presented to the slap. */
    private static final class ForcedFacing {
        final ServerLevel level;
        final LivingEntity entity;
        final float targetYaw;
        final long expireTick;
        long lastStepTick;

        ForcedFacing(ServerLevel level, LivingEntity entity, float targetYaw, long expireTick, long lastStepTick) {
            this.level = level;
            this.entity = entity;
            this.targetYaw = targetYaw;
            this.expireTick = expireTick;
            this.lastStepTick = lastStepTick;
        }
    }

    /** Sound + particles are fired at the hand's contact tick (3 ticks after the click). */
    private static final class PendingImpact {
        final ServerLevel level;
        final ServerPlayer attacker;
        final LivingEntity target;
        final Vec3 fallbackPos;
        final SlapStyle style;
        final boolean rearHit;
        final boolean hurtApplied;
        final long executeTick;

        PendingImpact(ServerLevel level, ServerPlayer attacker, LivingEntity target, Vec3 fallbackPos,
                      SlapStyle style, boolean rearHit, boolean hurtApplied, long executeTick) {
            this.level = level;
            this.attacker = attacker;
            this.target = target;
            this.fallbackPos = fallbackPos;
            this.style = style;
            this.rearHit = rearHit;
            this.hurtApplied = hurtApplied;
            this.executeTick = executeTick;
        }
    }

    public static void clearCooldown(UUID playerId) {
        COOLDOWN_END_TICK.remove(playerId);
    }

    public static void clearAll() {
        COOLDOWN_END_TICK.clear();
        SHOCKWAVES.clear();
        PENDING_IMPACTS.clear();
        FORCED_FACING.clear();
        ChargedSlapManager.clearAll();
        SlimeManager.clearAll();
    }

    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        tickForcedFacing();
        tickPendingImpacts();
        tickShockwaves();
        ChargedSlapManager.tick();
        SlimeManager.tick();
    }

    private static void tickForcedFacing() {
        if (FORCED_FACING.isEmpty()) {
            return;
        }
        Iterator<Map.Entry<UUID, ForcedFacing>> iterator = FORCED_FACING.entrySet().iterator();
        while (iterator.hasNext()) {
            ForcedFacing forced = iterator.next().getValue();
            if (forced.level.getServer() == null || forced.level.getServer().isStopped()
                    || forced.entity.isRemoved() || !forced.entity.isAlive()) {
                iterator.remove();
                continue;
            }
            long now = forced.level.getGameTime();
            if (now > forced.expireTick) {
                iterator.remove();
                continue;
            }
            if (now > forced.lastStepTick) {
                applyFacingStep(forced.entity, forced.targetYaw, TURN_STEP_DEGREES);
                forced.lastStepTick = now;
            }
        }
    }

    private static void tickPendingImpacts() {
        if (PENDING_IMPACTS.isEmpty()) {
            return;
        }
        Iterator<PendingImpact> iterator = PENDING_IMPACTS.iterator();
        while (iterator.hasNext()) {
            PendingImpact pending = iterator.next();
            if (pending.level.getServer() == null || pending.level.getServer().isStopped()) {
                iterator.remove();
                continue;
            }
            if (pending.level.getGameTime() >= pending.executeTick) {
                iterator.remove();
                fireImpact(pending);
            }
        }
    }

    private static void tickShockwaves() {
        if (SHOCKWAVES.isEmpty()) {
            return;
        }
        Iterator<Shockwave> iterator = SHOCKWAVES.iterator();
        while (iterator.hasNext()) {
            Shockwave wave = iterator.next();
            if (wave.level.getServer() == null || wave.level.getServer().isStopped()) {
                iterator.remove();
                continue;
            }
            spawnShockwaveTick(wave);
            wave.age++;
            if (wave.age >= wave.maxAge) {
                iterator.remove();
            }
        }
    }

    public static void handleSlap(ServerPlayer player, int targetEntityId) {
        if (!player.isAlive() || player.isSpectator()) {
            return;
        }
        if (ChargedSlapManager.isBusy(player) || SlimeManager.isBusy(player)) {
            return;
        }

        ServerLevel level = player.serverLevel();
        long now = level.getGameTime();
        long cooldownEnd = COOLDOWN_END_TICK.getOrDefault(player.getUUID(), 0L);

        if (now < cooldownEnd) {
            int remaining = (int) Math.min(Integer.MAX_VALUE, cooldownEnd - now);
            NetworkHandler.CHANNEL.send(
                    PacketDistributor.PLAYER.with(() -> player),
                    new S2CCooldownSyncPacket(remaining)
            );
            return;
        }

        SlapStyle style = detectStyle(player);

        Entity hitEntity = resolveTargetEntity(level, targetEntityId);
        LivingEntity living = asLivingTarget(hitEntity);
        if (hitEntity == null || living == null || living == player || !living.isAlive()) {
            performWhiff(player, level, now, style);
            return;
        }
        if (ChargedSlapManager.isBusy(living) || SlimeManager.isBusy(living)) {
            return;
        }

        double maxReach = Math.max(6.0, player.getEntityReach() + 2.5);
        Vec3 eyePos = player.getEyePosition();
        boolean inReach = eyePos.distanceToSqr(hitEntity.getBoundingBox().getCenter()) <= maxReach * maxReach
                || eyePos.distanceToSqr(living.getBoundingBox().getCenter()) <= maxReach * maxReach;
        if (!inReach) {
            performWhiff(player, level, now, style);
            return;
        }

        performEntitySlap(player, level, living, hitEntity.getId(), now, style);
    }

    /**
     * Client -> server: the slap key was held long enough. {@code variantId} selects the
     * charged cinematic; Morgan keeps its original melee-target flow while Slime accepts an
     * enemy up to 100 blocks away or an aimed block location.
     */
    public static void handleChargedSlap(ServerPlayer player, int variantId, int targetEntityId,
                                         double targetX, double targetY, double targetZ) {
        if (player == null || !player.isAlive() || player.isSpectator()) {
            return;
        }
        ServerLevel level = player.serverLevel();
        long now = level.getGameTime();
        long cooldownEnd = COOLDOWN_END_TICK.getOrDefault(player.getUUID(), 0L);
        if (now < cooldownEnd) {
            int remaining = (int) Math.min(Integer.MAX_VALUE, cooldownEnd - now);
            NetworkHandler.CHANNEL.send(
                    PacketDistributor.PLAYER.with(() -> player),
                    new S2CCooldownSyncPacket(remaining)
            );
            return;
        }
        if (ChargedSlapManager.isBusy(player) || SlimeManager.isBusy(player)) {
            return;
        }

        ChargedVariant variant = ChargedVariant.byId(variantId);
        if (variant == ChargedVariant.SLIME) {
            startSlimeChargedSlap(player, level, targetEntityId, targetX, targetY, targetZ, now);
            return;
        }

        Entity hitEntity = resolveTargetEntity(level, targetEntityId);
        LivingEntity living = asLivingTarget(hitEntity);
        if (hitEntity == null || living == null || living == player || !living.isAlive()) {
            return;
        }
        if (ChargedSlapManager.isBusy(living) || SlimeManager.isBusy(living)) {
            return;
        }
        if (!living.level().equals(level)) {
            return;
        }

        double maxReach = Math.max(8.0D, player.getEntityReach() + 4.5D);
        Vec3 eyePos = player.getEyePosition();
        boolean inReach = eyePos.distanceToSqr(hitEntity.getBoundingBox().getCenter()) <= maxReach * maxReach
                || eyePos.distanceToSqr(living.getBoundingBox().getCenter()) <= maxReach * maxReach;
        if (!inReach) {
            return;
        }

        // The cinematic takes over facing/position itself; drop any transient style turn.
        FORCED_FACING.remove(living.getUUID());
        if (ChargedSlapManager.start(level, player, living)) {
            long cooldownEndTick = now + ExcaliburTimeline.END + ExcaliburTimeline.COOLDOWN_AFTER;
            COOLDOWN_END_TICK.put(player.getUUID(), cooldownEndTick);
            NetworkHandler.CHANNEL.send(
                    PacketDistributor.PLAYER.with(() -> player),
                    new S2CCooldownSyncPacket((int) (cooldownEndTick - now))
            );
        }
    }

    /**
     * Slime variant: prefers a valid living enemy within {@link SlimeTimeline#CAST_RANGE}
     * blocks; otherwise aims at the client-reported block location (re-validated server-side by
     * {@link SlimeManager#start}). Starts the 320-tick session and applies its cooldown.
     */
    private static void startSlimeChargedSlap(ServerPlayer player, ServerLevel level, int targetEntityId,
                                              double targetX, double targetY, double targetZ, long now) {
        Vec3 eyePos = player.getEyePosition();
        double range = SlimeTimeline.CAST_RANGE;
        double rangeSq = (range + 2.0D) * (range + 2.0D);

        Entity hitEntity = resolveTargetEntity(level, targetEntityId);
        LivingEntity living = asLivingTarget(hitEntity);
        if (living != null) {
            boolean invalid = living == player || !living.isAlive() || living.level() != level
                    || eyePos.distanceToSqr(living.getBoundingBox().getCenter()) > rangeSq;
            if (invalid) {
                living = null;
            } else if (ChargedSlapManager.isBusy(living) || SlimeManager.isBusy(living)) {
                return;
            }
        }
        if (living == null) {
            if (!Double.isFinite(targetX) || !Double.isFinite(targetY) || !Double.isFinite(targetZ)) {
                LOGGER.info("Slime cast rejected: non-finite aim location for {}", player.getScoreboardName());
                return;
            }
            if (eyePos.distanceToSqr(targetX, targetY, targetZ) > rangeSq) {
                LOGGER.info("Slime cast rejected: aim location out of range for {} dist={}",
                        player.getScoreboardName(),
                        String.format("%.2f", Math.sqrt(eyePos.distanceToSqr(targetX, targetY, targetZ))));
                return;
            }
            FORCED_FACING.remove(player.getUUID());
        } else {
            FORCED_FACING.remove(living.getUUID());
        }

        if (SlimeManager.start(level, player, living, targetX, targetY, targetZ)) {
            long cooldownEndTick = now + SlimeTimeline.END + SlimeTimeline.COOLDOWN_AFTER;
            COOLDOWN_END_TICK.put(player.getUUID(), cooldownEndTick);
            NetworkHandler.CHANNEL.send(
                    PacketDistributor.PLAYER.with(() -> player),
                    new S2CCooldownSyncPacket((int) (cooldownEndTick - now))
            );
        }
    }

    /**
     * Server-authoritative style detection based on the attacker's real movement state:
     * airborne + sprinting = ULTRA, airborne = JUMP, sprinting on ground = SPRINT, else NORMAL.
     */
    private static SlapStyle detectStyle(ServerPlayer player) {
        boolean airborne = !player.onGround();
        boolean sprinting = player.isSprinting()
                || player.isFallFlying()
                || player.getDeltaMovement().horizontalDistanceSqr() >= 0.065D;
        if (airborne && sprinting) {
            return SlapStyle.ULTRA;
        }
        if (airborne) {
            return SlapStyle.JUMP;
        }
        if (sprinting) {
            return SlapStyle.SPRINT;
        }
        return SlapStyle.NORMAL;
    }

    private static Entity resolveTargetEntity(ServerLevel level, int entityId) {
        if (entityId < 0) {
            return null;
        }
        // getEntityOrPart also resolves multipart boss parts (Ender Dragon and modded bosses)
        Entity entity = level.getEntityOrPart(entityId);
        if (entity != null) {
            return entity;
        }
        for (PartEntity<?> part : level.getPartEntities()) {
            if (part.getId() == entityId) {
                return part;
            }
        }
        return null;
    }

    private static LivingEntity asLivingTarget(Entity entity) {
        if (entity instanceof LivingEntity living) {
            return living;
        }
        if (entity instanceof PartEntity<?> part && part.getParent() instanceof LivingEntity parent) {
            return parent;
        }
        return null;
    }

    private static void performWhiff(ServerPlayer player, ServerLevel level, long now, SlapStyle style) {
        COOLDOWN_END_TICK.put(player.getUUID(), now + SlapMod.WHIFF_COOLDOWN_TICKS);

        level.playSound(
                null,
                player.getX(),
                player.getEyeY(),
                player.getZ(),
                ModSounds.SLAP_WHIFF.get(),
                SoundSource.PLAYERS,
                0.55F,
                0.95F + level.random.nextFloat() * 0.14F
        );

        NetworkHandler.CHANNEL.send(
                PacketDistributor.PLAYER.with(() -> player),
                new S2CCooldownSyncPacket(SlapMod.WHIFF_COOLDOWN_TICKS)
        );
        NetworkHandler.CHANNEL.send(
                PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player),
                new S2CSlapAnimPacket(player.getId(), false, false, style.getId(), -1, 0.0D, 0.0D, 0.0D)
        );
    }

    private static void performEntitySlap(ServerPlayer player, ServerLevel level, LivingEntity target,
                                          int hitEntityId, long now, SlapStyle style) {
        COOLDOWN_END_TICK.put(player.getUUID(), now + SlapMod.SLAP_COOLDOWN_TICKS);

        Vec3 toAttackerXZ = player.position().subtract(target.position()).multiply(1.0, 0.0, 1.0);
        boolean isRearHit;
        if (target instanceof Player) {
            // Players keep control of their own facing; a strike counts as rear only if we are behind them.
            Vec3 targetForwardXZ = Vec3.directionFromRotation(0.0F, target.yBodyRot).multiply(1.0, 0.0, 1.0);
            if (targetForwardXZ.lengthSqr() < 1.0E-4) {
                targetForwardXZ = new Vec3(0.0, 0.0, 1.0);
            } else {
                targetForwardXZ = targetForwardXZ.normalize();
            }
            isRearHit = false;
            if (toAttackerXZ.lengthSqr() > 1.0E-4) {
                isRearHit = targetForwardXZ.dot(toAttackerXZ.normalize()) < -0.15;
            }
        } else {
            // Mobs whirl around so their butt faces the attacker before the hand lands (contact tick 3).
            Vec3 awayXZ = target.position().subtract(player.position()).multiply(1.0, 0.0, 1.0);
            if (awayXZ.lengthSqr() > 1.0E-4) {
                float awayYaw = (float) (Mth.atan2(awayXZ.z, awayXZ.x) * (180.0D / Math.PI)) - 90.0F;
                forcePresentRear(level, target, awayYaw, now, style);
            }
            isRearHit = true;
        }

        double buttHeight = target.getBbHeight() * 0.42;
        double offsetRadius = Math.max(0.25, target.getBbWidth() * 0.45);
        Vec3 impactDir = toAttackerXZ.lengthSqr() > 1.0E-4
                ? toAttackerXZ.normalize()
                : player.getLookAngle().multiply(-1.0, 0.0, -1.0);
        Vec3 impactPos = target.position().add(impactDir.x * offsetRadius, buttHeight, impactDir.z * offsetRadius);

        float damage = computeDamage(target, isRearHit, style);
        Holder<DamageType> damageTypeHolder = level.registryAccess()
                .registryOrThrow(Registries.DAMAGE_TYPE)
                .getHolderOrThrow(SlapMod.SLAP_DAMAGE_TYPE);
        DamageSource slapSource = new DamageSource(damageTypeHolder, player, player);

        boolean hurtApplied = target.hurt(slapSource, damage);

        // Playful forward nudge + hop from the butt, much stronger for the fancier styles
        Vec3 pushDir = player.getLookAngle().multiply(1.0, 0.0, 1.0);
        if (pushDir.lengthSqr() <= 1.0E-4) {
            pushDir = target.position().subtract(player.position()).multiply(1.0, 0.0, 1.0);
        }
        double horizontalPush;
        double verticalPop;
        switch (style) {
            case NORMAL -> {
                horizontalPush = isRearHit ? 0.36 : 0.24;
                verticalPop = isRearHit ? 0.21 : 0.12;
            }
            case JUMP -> {
                horizontalPush = 0.46;
                verticalPop = 0.30;
            }
            case SPRINT -> {
                horizontalPush = 0.82;
                verticalPop = 0.24;
            }
            default -> {
                horizontalPush = 1.45;
                verticalPop = 0.52;
            }
        }
        if (isRearHit && style != SlapStyle.NORMAL) {
            horizontalPush *= 1.15;
            verticalPop += 0.05;
        }
        double targetResist = 1.0 - Mth.clamp(target.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE), 0.0, 0.9);
        if (pushDir.lengthSqr() > 1.0E-4) {
            pushDir = pushDir.normalize();
            target.push(pushDir.x * horizontalPush * targetResist, verticalPop * targetResist, pushDir.z * horizontalPush * targetResist);
            target.hurtMarked = true;
        }

        // Hand contact happens on tick 3 of the animation: hold sound, particles and wave until then.
        PENDING_IMPACTS.add(new PendingImpact(
                level, player, target, impactPos, style, isRearHit, hurtApplied,
                now + style.getContactTick()
        ));

        NetworkHandler.CHANNEL.send(
                PacketDistributor.PLAYER.with(() -> player),
                new S2CCooldownSyncPacket(SlapMod.SLAP_COOLDOWN_TICKS)
        );
        NetworkHandler.CHANNEL.send(
                PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player),
                new S2CSlapAnimPacket(
                        player.getId(), true, isRearHit, style.getId(), hitEntityId,
                        impactPos.x, impactPos.y, impactPos.z
                )
        );
    }

    private static void forcePresentRear(ServerLevel level, LivingEntity target, float awayYaw, long now, SlapStyle style) {
        ForcedFacing forced = new ForcedFacing(level, target, awayYaw, now + style.getTurnHoldTicks(), now);
        FORCED_FACING.put(target.getUUID(), forced);
        applyFacingStep(target, awayYaw, TURN_STEP_DEGREES);
    }

    /** Rotates the mob by at most {@code maxStep} degrees toward {@code targetYaw} (yaw/head/body in sync). */
    private static void applyFacingStep(LivingEntity entity, float targetYaw, float maxStep) {
        float newYaw = stepYaw(entity.getYRot(), targetYaw, maxStep);
        entity.setYRot(newYaw);
        entity.setYHeadRot(newYaw);
        float newBody = stepYaw(entity.yBodyRot, targetYaw, maxStep);
        entity.setYBodyRot(newBody);
    }

    private static float stepYaw(float current, float target, float maxStep) {
        float delta = Mth.wrapDegrees(target - current);
        return current + Mth.clamp(delta, -maxStep, maxStep);
    }

    private static void fireImpact(PendingImpact pending) {
        ServerLevel level = pending.level;
        LivingEntity target = pending.target;
        Vec3 pos = pending.fallbackPos;
        if (!target.isRemoved() && target.level() == level) {
            Vec3 toAttackerXZ = pending.attacker.position().subtract(target.position()).multiply(1.0, 0.0, 1.0);
            if (toAttackerXZ.lengthSqr() > 1.0E-4) {
                toAttackerXZ = toAttackerXZ.normalize();
                double buttHeight = target.getBbHeight() * 0.42;
                double offsetRadius = Math.max(0.25, target.getBbWidth() * 0.45);
                pos = target.position().add(toAttackerXZ.x * offsetRadius, buttHeight, toAttackerXZ.z * offsetRadius);
            }
        }

        SlapStyle style = pending.style;
        boolean isRearHit = pending.rearHit;

        // 3D positional slap sound per style: the real loud slap, heavier / longer for fancier styles
        SoundEvent sound;
        float basePitch;
        float volume;
        switch (style) {
            case NORMAL -> {
                sound = isRearHit ? ModSounds.SLAP_CRIT.get() : ModSounds.SLAP.get();
                basePitch = isRearHit ? 0.94F : 0.98F;
                volume = isRearHit ? 1.12F : 1.0F;
            }
            case JUMP -> {
                sound = ModSounds.SLAP_JUMP.get();
                basePitch = 0.97F;
                volume = 1.40F;
            }
            case SPRINT -> {
                sound = ModSounds.SLAP_SPRINT.get();
                basePitch = 0.99F;
                volume = 1.95F;
            }
            default -> {
                sound = ModSounds.SLAP_ULTRA.get();
                basePitch = 1.0F;
                volume = 2.60F;
            }
        }
        if (isRearHit && style != SlapStyle.NORMAL) {
            basePitch -= 0.04F;
        }
        float pitch = basePitch + level.random.nextFloat() * 0.07F;
        level.playSound(null, pos.x, pos.y, pos.z, sound, SoundSource.PLAYERS, volume, pitch);

        spawnImpactParticles(level, pos, style, isRearHit, pending.hurtApplied);

        if (style == SlapStyle.SPRINT) {
            SHOCKWAVES.add(new Shockwave(level, pos, style, SPRINT_SHOCKWAVE_TICKS, 3.0F));
            scatterNearby(pending.attacker, level, pos, target, style);
        } else if (style == SlapStyle.ULTRA) {
            SHOCKWAVES.add(new Shockwave(level, pos, style, ULTRA_SHOCKWAVE_TICKS, 5.2F));
            scatterNearby(pending.attacker, level, pos, target, style);
            ultraBlockShockwave(level, pos);
        }
    }

    private static float computeDamage(LivingEntity target, boolean isRearHit, SlapStyle style) {
        if (target instanceof Player) {
            // Exact 2.0 HP (1 heart) for a standing hit on an unarmored player, scaled by style
            return 2.0F * style.getDamageMultiplier();
        }
        float maxHp = target.getMaxHealth();
        float base;
        if (maxHp <= 20.0F) {
            base = 2.0F;
        } else {
            // Gently scale for tanky mobs & bosses without trivializing them (2.0 .. 8.0)
            base = 2.0F + Math.min(6.0F, (maxHp - 20.0F) * 0.04F);
        }
        float damage = base * style.getDamageMultiplier();
        if (isRearHit) {
            damage += 0.5F;
        }
        return Math.min(damage, 40.0F);
    }

    private static void spawnImpactParticles(ServerLevel level, Vec3 pos, SlapStyle style, boolean isRearHit, boolean hurtApplied) {
        switch (style) {
            case NORMAL -> {
                level.sendParticles(SLAP_SPARK, pos.x, pos.y, pos.z, isRearHit ? 12 : 8, 0.16, 0.12, 0.16, 0.04);
                if (isRearHit) {
                    level.sendParticles(ParticleTypes.CRIT, pos.x, pos.y, pos.z, 5, 0.18, 0.12, 0.18, 0.12);
                }
                if (hurtApplied) {
                    level.sendParticles(ParticleTypes.CLOUD, pos.x, pos.y, pos.z, 3, 0.10, 0.08, 0.10, 0.03);
                }
            }
            case JUMP -> {
                level.sendParticles(SLAP_SPARK, pos.x, pos.y, pos.z, 22, 0.22, 0.2, 0.22, 0.07);
                level.sendParticles(ParticleTypes.CRIT, pos.x, pos.y, pos.z, 10, 0.25, 0.18, 0.25, 0.18);
                level.sendParticles(ParticleTypes.POOF, pos.x, pos.y, pos.z, 6, 0.14, 0.10, 0.14, 0.05);
                level.sendParticles(ParticleTypes.SWEEP_ATTACK, pos.x, pos.y, pos.z, 1, 0.06, 0.04, 0.06, 0.0);
                if (isRearHit) {
                    level.sendParticles(ParticleTypes.ENCHANTED_HIT, pos.x, pos.y, pos.z, 6, 0.2, 0.2, 0.2, 0.1);
                }
                spawnRing(level, pos, 0.9, 14, ParticleTypes.CLOUD, 0.03);
            }
            case SPRINT -> {
                level.sendParticles(SLAP_SPARK, pos.x, pos.y, pos.z, 26, 0.3, 0.25, 0.3, 0.09);
                level.sendParticles(BUTT_PINK, pos.x, pos.y, pos.z, 18, 0.36, 0.3, 0.36, 0.10);
                level.sendParticles(ParticleTypes.CRIT, pos.x, pos.y, pos.z, 14, 0.38, 0.25, 0.38, 0.22);
                level.sendParticles(ParticleTypes.POOF, pos.x, pos.y, pos.z, 9, 0.22, 0.15, 0.22, 0.07);
                level.sendParticles(ParticleTypes.SWEEP_ATTACK, pos.x, pos.y, pos.z, 2, 0.15, 0.10, 0.15, 0.0);
                if (isRearHit) {
                    level.sendParticles(ParticleTypes.ENCHANTED_HIT, pos.x, pos.y, pos.z, 8, 0.28, 0.22, 0.28, 0.16);
                }
                spawnRing(level, pos, 1.05, 18, ParticleTypes.CLOUD, 0.03);
                spawnRing(level, pos, 1.35, 16, BUTT_PINK, 0.05);
            }
            default -> {
                // Slap / slow-motion edit burst: sparkles and shock rings, no explosion effects
                level.sendParticles(ParticleTypes.FLASH, pos.x, pos.y, pos.z, 1, 0.0, 0.0, 0.0, 0.0);
                level.sendParticles(ParticleTypes.FIREWORK, pos.x, pos.y, pos.z, 20, 0.75, 0.6, 0.75, 0.34);
                level.sendParticles(ParticleTypes.CRIT, pos.x, pos.y, pos.z, 30, 0.6, 0.45, 0.6, 0.30);
                level.sendParticles(ParticleTypes.ENCHANTED_HIT, pos.x, pos.y, pos.z, 18, 0.55, 0.4, 0.55, 0.24);
                level.sendParticles(ParticleTypes.END_ROD, pos.x, pos.y, pos.z, 12, 0.5, 0.45, 0.5, 0.10);
                level.sendParticles(ParticleTypes.HEART, pos.x, pos.y + 0.15, pos.z, 6, 0.45, 0.35, 0.45, 0.08);
                level.sendParticles(ParticleTypes.SWEEP_ATTACK, pos.x, pos.y, pos.z, 3, 0.28, 0.2, 0.28, 0.0);
                level.sendParticles(ULTRA_GOLD, pos.x, pos.y, pos.z, 28, 0.55, 0.45, 0.55, 0.14);
                level.sendParticles(BUTT_PINK, pos.x, pos.y, pos.z, 24, 0.5, 0.4, 0.5, 0.12);
                level.sendParticles(ULTRA_CYAN, pos.x, pos.y, pos.z, 16, 0.6, 0.5, 0.6, 0.14);
                level.sendParticles(ParticleTypes.POOF, pos.x, pos.y, pos.z, 12, 0.32, 0.22, 0.32, 0.10);
                spawnRing(level, pos, 1.25, 28, ParticleTypes.CLOUD, 0.04);
                spawnRing(level, pos, 1.6, 24, BUTT_PINK, 0.06);
                spawnRing(level, pos, 1.9, 22, ULTRA_GOLD, 0.08);
            }
        }
    }

    private static void spawnRing(ServerLevel level, Vec3 center, double radius, int points, ParticleOptions particle, double yJitter) {
        for (int i = 0; i < points; i++) {
            double angle = Math.PI * 2.0 * i / points;
            double x = center.x + Math.cos(angle) * radius;
            double z = center.z + Math.sin(angle) * radius;
            double y = center.y + (level.random.nextDouble() - 0.5) * 2.0 * yJitter;
            level.sendParticles(particle, x, y, z, 1, 0.0, 0.0, 0.0, 0.0);
        }
    }

    private static void spawnShockwaveTick(Shockwave wave) {
        float progress = wave.age / (float) wave.maxAge;
        double eased = 1.0 - (1.0 - progress) * (1.0 - progress);
        double radius = 0.55 + (wave.maxRadius - 0.55) * eased;
        int points = Math.max(14, (int) Math.round(12 + radius * 8));
        boolean ultra = wave.style == SlapStyle.ULTRA;
        for (int i = 0; i < points; i++) {
            double angle = (i / (double) points) * Math.PI * 2.0 + wave.age * 0.37;
            double x = wave.center.x + Math.cos(angle) * radius;
            double z = wave.center.z + Math.sin(angle) * radius;
            double y = wave.center.y + Math.sin(angle * 3.0 + wave.age) * 0.08
                    + (ultra ? (((i + wave.age) % 2) * 0.10 - 0.05) : 0.0);
            int pick = (i + wave.age) % (ultra ? 7 : 5);
            if (pick == 0) {
                wave.level.sendParticles(ultra && (i % 2 == 0) ? ULTRA_GOLD : BUTT_PINK, x, y, z, 1, 0.0, 0.0, 0.0, 0.0);
            } else if (pick == 1 && ultra) {
                wave.level.sendParticles(i % 2 == 0 ? ULTRA_CYAN : SLAP_SPARK, x, y, z, 1, 0.0, 0.0, 0.0, 0.0);
            } else if (pick == 1) {
                wave.level.sendParticles(ParticleTypes.POOF, x, y, z, 1, 0.0, 0.0, 0.0, 0.0);
            } else {
                wave.level.sendParticles(ParticleTypes.CLOUD, x, y, z, 1, 0.0, 0.0, 0.0, 0.0);
            }
        }
    }

    private static void scatterNearby(ServerPlayer attacker, ServerLevel level, Vec3 center, LivingEntity target, SlapStyle style) {
        double radius = style == SlapStyle.ULTRA ? 3.4D : 2.1D;
        AABB area = new AABB(
                center.x - radius, center.y - 1.6, center.z - radius,
                center.x + radius, center.y + 1.8, center.z + radius
        );
        List<LivingEntity> nearby = level.getEntitiesOfClass(
                LivingEntity.class,
                area,
                entity -> entity != attacker && entity != target && entity.isAlive() && !entity.isSpectator()
        );
        for (LivingEntity other : nearby) {
            double dx = other.getX() - center.x;
            double dz = other.getZ() - center.z;
            double dist = Math.sqrt(dx * dx + dz * dz);
            if (dist > radius) {
                continue;
            }
            if (dist < 1.0E-3) {
                dx = level.random.nextDouble() - 0.5;
                dz = level.random.nextDouble() - 0.5;
                dist = Math.sqrt(dx * dx + dz * dz) + 1.0E-6;
            }
            double falloff = 1.0 - dist / radius;
            double resist = 1.0 - Mth.clamp(other.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE), 0.0, 0.9);
            double strength = falloff * (style == SlapStyle.ULTRA ? 1.30D : 0.55D) * resist;
            other.push(dx / dist * strength, (style == SlapStyle.ULTRA ? 0.38D : 0.16D) * falloff * resist + 0.06D, dz / dist * strength);
            other.hurtMarked = true;
        }
    }

    private static void ultraBlockShockwave(ServerLevel level, Vec3 center) {
        int baseX = Mth.floor(center.x);
        int baseY = Mth.floor(center.y);
        int baseZ = Mth.floor(center.z);
        List<BlockPos> breakable = new ArrayList<>();
        int radius = 2;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (dx * dx + dz * dz > radius * radius + 1) {
                    continue;
                }
                for (int dy = -1; dy <= 1; dy++) {
                    BlockPos pos = new BlockPos(baseX + dx, baseY + dy, baseZ + dz);
                    BlockState state = level.getBlockState(pos);
                    if (!state.isAir() && isSoftBlock(state)) {
                        breakable.add(pos.immutable());
                    }
                }
            }
        }
        if (!breakable.isEmpty()) {
            Collections.shuffle(breakable, new java.util.Random(level.random.nextLong()));
            int broken = 0;
            for (BlockPos pos : breakable) {
                if (broken >= 18) {
                    break;
                }
                if (level.destroyBlock(pos, false)) {
                    broken++;
                }
            }
        }
        // Knock loose debris particles out of nearby solid blocks so it looks like stuff is flying apart
        for (int i = 0; i < 18; i++) {
            double angle = level.random.nextDouble() * Math.PI * 2.0;
            double dist = 0.7 + level.random.nextDouble() * 2.1;
            int bx = Mth.floor(center.x + Math.cos(angle) * dist);
            int bz = Mth.floor(center.z + Math.sin(angle) * dist);
            int by = baseY + level.random.nextInt(3) - 1;
            BlockPos samplePos = new BlockPos(bx, by, bz);
            BlockState sample = level.getBlockState(samplePos);
            if (sample.isAir()) {
                samplePos = samplePos.below();
                sample = level.getBlockState(samplePos);
            }
            if (sample.isAir() || isSoftBlock(sample)) {
                continue;
            }
            double px = bx + 0.5 + Math.cos(angle) * 0.4;
            double pz = bz + 0.5 + Math.sin(angle) * 0.4;
            double py = samplePos.getY() + 0.95;
            level.sendParticles(
                    new BlockParticleOption(ParticleTypes.BLOCK, sample),
                    px, py, pz, 4, 0.08, 0.10, 0.08, 0.12
            );
        }
    }

    private static boolean isSoftBlock(BlockState state) {
        return state.is(BlockTags.LEAVES)
                || state.is(BlockTags.FLOWERS)
                || state.is(BlockTags.CROPS)
                || state.is(BlockTags.SAPLINGS)
                || state.is(BlockTags.REPLACEABLE)
                || state.is(BlockTags.REPLACEABLE_BY_TREES)
                || state.is(BlockTags.SNOW)
                || state.is(BlockTags.IMPERMEABLE)
                || state.is(Blocks.SNOW)
                || state.is(Blocks.TORCH)
                || state.is(Blocks.WALL_TORCH)
                || state.is(Blocks.SOUL_TORCH)
                || state.is(Blocks.SOUL_WALL_TORCH)
                || state.is(Blocks.REDSTONE_TORCH)
                || state.is(Blocks.REDSTONE_WALL_TORCH);
    }

    private SlapLogic() {}
}

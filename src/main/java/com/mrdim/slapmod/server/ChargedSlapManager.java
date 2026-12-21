package com.mrdim.slapmod.server;

import com.mrdim.slapmod.common.ChargedVariant;
import com.mrdim.slapmod.common.ExcaliburTimeline;
import com.mrdim.slapmod.network.NetworkHandler;
import com.mrdim.slapmod.network.S2CChargedStartPacket;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.PacketDistributor;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;

/**
 * Server-authoritative driver for the charged "Excalibur Alter" slap.
 *
 * <p>While a session runs a mob target is pinned facing away from the attacker (butt toward them),
 * then launched along the attack direction: blocks in the way are smashed, fire is laid along the
 * path, the target lands far away with a crater/explosion, and finally cleanup restores the target.
 * Player targets are never pinned, turned or teleported: only the caster is held in place, while
 * every other player (including the target) keeps full movement/look control and sees the show as
 * world-space VFX and audio. All visuals/sound are derived by clients from the start packet plus
 * {@link ExcaliburTimeline}; this class only edits the real world (target position, broken blocks,
 * fire, light particle bursts).
 */
public final class ChargedSlapManager {
    /** Custom, non-persistent chunk ticket used to keep the landing area loaded during the show. */
    private static final TicketType<ChunkPos> SHOW_TICKET =
            TicketType.create("slapmod_excalibur_show", Comparator.comparingLong(ChunkPos::toLong));

    private static final List<Session> SESSIONS = new ArrayList<>();

    private static final int TICKET_RADIUS = 3;
    private static final double CRATER_RADIUS = 3.2D;
    private static final float MAX_DAMAGE_CONTACT = 10.0F;
    private static final float MAX_DAMAGE_LANDING = 12.0F;

    // Progressive sky-beam excavation: a huge bowl plus a cleared column into the sky.
    private static final double BEAM_CRATER_RADIUS = 14.0D;
    private static final double BEAM_CRATER_DEPTH = 16.0D;
    private static final double BEAM_CRATER_START_RADIUS = 4.0D;
    private static final double BEAM_CRATER_START_DEPTH = 5.0D;
    private static final double BEAM_COLUMN_RADIUS = 3.8D;
    private static final double BEAM_COLUMN_HEIGHT = 42.0D;
    private static final int BEAM_CARVE_INTERVAL = 3;
    private static final int BEAM_DAMAGE_DELAY = 6;
    private static final int BEAM_DAMAGE_INTERVAL = 6;

    private static final DustParticleOptions DUST_RED =
            new DustParticleOptions(new Vector3f(1.0F, 0.10F, 0.24F), 1.6F);
    private static final DustParticleOptions DUST_MAGENTA =
            new DustParticleOptions(new Vector3f(1.0F, 0.25F, 0.62F), 1.8F);
    private static final DustParticleOptions DUST_PURPLE =
            new DustParticleOptions(new Vector3f(0.62F, 0.22F, 1.0F), 2.0F);
    private static final DustParticleOptions DUST_PINK_WHITE =
            new DustParticleOptions(new Vector3f(1.0F, 0.72F, 0.88F), 1.5F);
    private static final DustParticleOptions DUST_EMBER =
            new DustParticleOptions(new Vector3f(1.0F, 0.45F, 0.12F), 1.2F);

    private static final class Session {
        final ServerLevel level;
        final ServerPlayer attacker;
        final LivingEntity target;
        final UUID attackerId;
        final UUID targetId;
        final int attackerEntityId;
        final int targetEntityId;
        final long startTick;

        final double attackerX, attackerY, attackerZ;
        final double targetX, targetY, targetZ;
        final double landingX, landingY, landingZ;
        final double dirX, dirZ;
        final float awayYaw;
        final float bbWidth, bbHeight;
        final double buttRadius;

        final boolean wasNoAi;
        final boolean wasInvulnerable;
        final ChunkPos ticketPos;

        double currentLandingY;
        double nextFireDist = 3.0D;
        int prevT = -1;

        Session(ServerLevel level, ServerPlayer attacker, LivingEntity target,
                double attackerX, double attackerY, double attackerZ,
                double targetX, double targetY, double targetZ,
                double landingX, double landingY, double landingZ,
                double dirX, double dirZ, float awayYaw, float bbWidth, float bbHeight,
                boolean wasNoAi, boolean wasInvulnerable, ChunkPos ticketPos) {
            this.level = level;
            this.attacker = attacker;
            this.target = target;
            this.attackerId = attacker.getUUID();
            this.targetId = target.getUUID();
            this.attackerEntityId = attacker.getId();
            this.targetEntityId = target.getId();
            this.startTick = level.getGameTime();
            this.attackerX = attackerX;
            this.attackerY = attackerY;
            this.attackerZ = attackerZ;
            this.targetX = targetX;
            this.targetY = targetY;
            this.targetZ = targetZ;
            this.landingX = landingX;
            this.landingY = landingY;
            this.landingZ = landingZ;
            this.dirX = dirX;
            this.dirZ = dirZ;
            this.awayYaw = awayYaw;
            this.bbWidth = bbWidth;
            this.bbHeight = bbHeight;
            this.buttRadius = ExcaliburTimeline.buttRadius(bbWidth);
            this.wasNoAi = wasNoAi;
            this.wasInvulnerable = wasInvulnerable;
            this.ticketPos = ticketPos;
            this.currentLandingY = landingY;
        }

        Vec3 buttPoint() {
            return ExcaliburTimeline.buttPoint(targetX, targetY, targetZ, dirX, dirZ, buttRadius, bbHeight);
        }

        Vec3 buttPointAtTarget() {
            Vec3 pos = target.position();
            return ExcaliburTimeline.buttPoint(pos.x, pos.y, pos.z, dirX, dirZ, buttRadius, bbHeight);
        }

        Vec3 handPoint(double t) {
            double rightX = -dirZ;
            double rightZ = dirX;
            if (t >= ExcaliburTimeline.SWING_START && t < ExcaliburTimeline.LAUNCH) {
                Vec3 butt = buttPoint();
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
            if (t >= ExcaliburTimeline.LAUNCH) {
                return ExcaliburTimeline.flightPos(targetX, targetY, targetZ, landingX, landingY, landingZ, t)
                        .add(0.0D, bbHeight * 0.5D, 0.0D);
            }
            return windupHand();
        }

        Vec3 windupHand() {
            double tremble = 0.02D * Math.sin(startTick * 0.3D + 1.7D);
            double rightX = -dirZ;
            double rightZ = dirX;
            return new Vec3(
                    attackerX + dirX * (0.05D + tremble) + rightX * 0.42D,
                    attackerY + 1.58D + tremble,
                    attackerZ + dirZ * (0.05D - tremble) + rightZ * 0.42D
            );
        }
    }

    private ChargedSlapManager() {}

    // ------------------------------------------------------------------ queries

    public static boolean isBusy(Entity entity) {
        for (Session session : SESSIONS) {
            if (session.attacker == entity || session.target == entity) {
                return true;
            }
        }
        return false;
    }

    public static boolean isBusy(UUID playerId) {
        for (Session session : SESSIONS) {
            if (session.attackerId.equals(playerId) || session.targetId.equals(playerId)) {
                return true;
            }
        }
        return false;
    }

    public static boolean hasSessions() {
        return !SESSIONS.isEmpty();
    }

    // ------------------------------------------------------------------ lifecycle

    /**
     * Starts the cinematic. Returns false if either entity is already involved in a show.
     */
    public static boolean start(ServerLevel level, ServerPlayer attacker, LivingEntity target) {
        if (isBusy(attacker) || isBusy(target)) {
            return false;
        }
        if (!attacker.isAlive() || attacker.isSpectator() || !target.isAlive() || target.level() != level) {
            return false;
        }

        Vec3 tAnchor = target.position();
        Vec3 aAnchor = attacker.position();

        double dx = tAnchor.x - aAnchor.x;
        double dz = tAnchor.z - aAnchor.z;
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len < 1.0E-3D) {
            Vec3 look = attacker.getLookAngle();
            dx = look.x;
            dz = look.z;
            len = Math.sqrt(dx * dx + dz * dz);
        }
        if (len < 1.0E-3D) {
            dx = 0.0D;
            dz = 1.0D;
            len = 1.0D;
        }
        dx /= len;
        dz /= len;

        float awayYaw = (float) (Mth.atan2(dz, dx) * (180.0D / Math.PI)) - 90.0F;

        double rawLandingX = tAnchor.x + dx * ExcaliburTimeline.FLIGHT_DISTANCE;
        double rawLandingZ = tAnchor.z + dz * ExcaliburTimeline.FLIGHT_DISTANCE;
        int bx = Mth.floor(rawLandingX);
        int bz = Mth.floor(rawLandingZ);
        ChunkPos landingChunk = new ChunkPos(bx >> 4, bz >> 4);
        double landingY;
        try {
            level.getChunkSource().addRegionTicket(SHOW_TICKET, landingChunk, TICKET_RADIUS, landingChunk);
            // Generate/load the landing column once up front (normally already loaded around the attacker).
            level.getChunk(bx >> 4, bz >> 4);
            int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz);
            if (top <= level.getMinBuildHeight() + 1) {
                landingY = tAnchor.y;
            } else {
                landingY = top;
            }
        } catch (RuntimeException ex) {
            level.getChunkSource().removeRegionTicket(SHOW_TICKET, landingChunk, TICKET_RADIUS, landingChunk);
            landingY = tAnchor.y;
        }

        float bbWidth = Math.max(0.3F, target.getBbWidth());
        float bbHeight = Math.max(0.9F, target.getBbHeight());
        boolean wasNoAi = target instanceof Mob mob && mob.isNoAi();
        boolean wasInvulnerable = target.isInvulnerable();

        // Only non-player targets are pinned/flown by the show; other players (including the
        // target) keep full movement and look control.
        if (!(target instanceof ServerPlayer)) {
            if (target.isPassenger()) {
                target.stopRiding();
            }
            if (target instanceof Mob mob) {
                mob.setNoAi(true);
            }
            target.setInvulnerable(true);
            target.setDeltaMovement(0.0D, 0.0D, 0.0D);
            target.fallDistance = 0.0F;
        }

        Session session = new Session(
                level, attacker, target,
                aAnchor.x, aAnchor.y, aAnchor.z,
                tAnchor.x, tAnchor.y, tAnchor.z,
                rawLandingX, landingY, rawLandingZ,
                dx, dz, awayYaw, bbWidth, bbHeight,
                wasNoAi, wasInvulnerable, landingChunk
        );
        SESSIONS.add(session);

        // Pin both at the very first tick and turn the target so its butt faces the attacker.
        placeTarget(session, tAnchor.x, tAnchor.y, tAnchor.z, 0.0D);
        pinAttacker(session);

        S2CChargedStartPacket packet = new S2CChargedStartPacket(
                ChargedVariant.EXCALIBUR_MORGAN.id(),
                session.attackerEntityId,
                session.targetEntityId,
                session.startTick,
                session.attackerX, session.attackerY, session.attackerZ,
                session.targetX, session.targetY, session.targetZ,
                session.landingX, session.landingY, session.landingZ,
                session.landingX, session.landingY, session.landingZ,
                (float) session.dirX, (float) session.dirZ,
                session.bbWidth, session.bbHeight
        );
        for (ServerPlayer viewer : level.players()) {
            NetworkHandler.CHANNEL.send(PacketDistributor.PLAYER.with(() -> viewer), packet);
        }
        return true;
    }

    public static void tick() {
        if (SESSIONS.isEmpty()) {
            return;
        }
        Iterator<Session> iterator = SESSIONS.iterator();
        while (iterator.hasNext()) {
            Session session = iterator.next();
            if (session.level.getServer() == null || session.level.getServer().isStopped()) {
                cleanup(session, false, false);
                iterator.remove();
                continue;
            }
            boolean attackerOk = session.attacker != null && !session.attacker.isRemoved()
                    && session.attacker.isAlive() && !session.attacker.isSpectator()
                    && session.attacker.level() == session.level;
            // Only losing the attacker aborts the show; if the target dies mid-flight/beam the
            // crater carving, beam visuals and beam damage to other mobs keep running.
            if (!attackerOk) {
                endSession(session, true);
                iterator.remove();
                continue;
            }
            long now = session.level.getGameTime();
            int t = (int) Math.max(0L, now - session.startTick);
            if (t > ExcaliburTimeline.END + 6) {
                endSession(session, false);
                iterator.remove();
                continue;
            }
            runCrossedEvents(session, t);
            applyControl(session, t);
            runContinuousFx(session, t);
            session.prevT = t;
        }
    }

    public static void onPlayerLogout(UUID playerId) {
        if (SESSIONS.isEmpty()) {
            return;
        }
        Iterator<Session> iterator = SESSIONS.iterator();
        while (iterator.hasNext()) {
            Session session = iterator.next();
            if (session.attackerId.equals(playerId)) {
                endSession(session, true);
                iterator.remove();
            }
            // A target logging out does not cancel the show: it just continues without a target.
        }
    }

    public static void clearAll() {
        for (Session session : SESSIONS) {
            cleanup(session, false, false);
            if (session.level != null) {
                try {
                    session.level.getChunkSource().removeRegionTicket(SHOW_TICKET, session.ticketPos, TICKET_RADIUS, session.ticketPos);
                } catch (RuntimeException ignored) {
                }
            }
        }
        SESSIONS.clear();
    }

    private static void endSession(Session session, boolean aborted) {
        try {
            if (aborted && session.target != null && !session.target.isRemoved()
                    && session.target.isAlive() && session.target.level() == session.level) {
                // Put the target somewhere safe if the show was interrupted mid-flight.
                double safeY = session.landingY;
                session.level.getChunk(Mth.floor(session.landingX) >> 4, Mth.floor(session.landingZ) >> 4);
                int top = session.level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                        Mth.floor(session.landingX), Mth.floor(session.landingZ));
                if (top > session.level.getMinBuildHeight() + 1) {
                    safeY = top;
                }
                placeTarget(session, session.landingX, safeY, session.landingZ, session.awayYaw);
            } else {
                cleanup(session, true, false);
            }
        } catch (RuntimeException ignored) {
        }
        cleanup(session, false, true);
        if (aborted) {
            SlapLogic.clearCooldown(session.attackerId);
        }
    }

    private static void cleanup(Session session, boolean restorePosition, boolean clearFire) {
        LivingEntity target = session.target;
        if (target != null && !target.isRemoved() && !(target instanceof ServerPlayer)) {
            try {
                if (target instanceof Mob mob) {
                    mob.setNoAi(session.wasNoAi);
                }
                target.setInvulnerable(session.wasInvulnerable);
                if (target.isAlive()) {
                    target.setDeltaMovement(0.0D, 0.0D, 0.0D);
                    target.fallDistance = 0.0F;
                    if (clearFire) {
                        target.clearFire();
                    }
                }
            } catch (RuntimeException ignored) {
            }
        }
        try {
            session.level.getChunkSource().removeRegionTicket(SHOW_TICKET, session.ticketPos, TICKET_RADIUS, session.ticketPos);
        } catch (RuntimeException ignored) {
        }
    }

    // ------------------------------------------------------------------ per-tick control

    private static void pinAttacker(Session session) {
        ServerPlayer attacker = session.attacker;
        if (attacker == null || attacker.isRemoved() || attacker.level() != session.level) {
            return;
        }
        attacker.setDeltaMovement(0.0D, 0.0D, 0.0D);
        attacker.fallDistance = 0.0F;
        attacker.connection.teleport(session.attackerX, session.attackerY, session.attackerZ,
                attacker.getYRot(), attacker.getXRot());
    }

    private static void placeTarget(Session session, double x, double y, double z, double unused) {
        LivingEntity target = session.target;
        if (target instanceof ServerPlayer) {
            // Player targets keep full movement/look control during the show; only the caster is pinned.
            return;
        }
        target.setDeltaMovement(0.0D, 0.0D, 0.0D);
        target.fallDistance = 0.0F;
        target.setYRot(session.awayYaw);
        target.setYHeadRot(session.awayYaw);
        target.setYBodyRot(session.awayYaw);
        target.moveTo(x, y, z, session.awayYaw, 0.0F);
        target.hurtMarked = true;
    }

    private static boolean isTargetAlive(Session session) {
        return session.target != null && !session.target.isRemoved() && session.target.isAlive()
                && session.target.level() == session.level;
    }

    private static void applyControl(Session session, int t) {
        if (t < ExcaliburTimeline.LAUNCH) {
            pinAttacker(session);
        }
        boolean targetAlive = isTargetAlive(session);
        if (t < ExcaliburTimeline.LAUNCH) {
            if (targetAlive) {
                placeTarget(session, session.targetX, session.targetY, session.targetZ, 0.0D);
            }
        } else if (t < ExcaliburTimeline.LAND) {
            Vec3 pos = ExcaliburTimeline.flightPos(session.targetX, session.targetY, session.targetZ,
                    session.landingX, session.landingY, session.landingZ, t);
            if (targetAlive) {
                placeTarget(session, pos.x, pos.y, pos.z, 0.0D);
            }
            smashTunnel(session, pos.x, pos.y, pos.z);
            layFireAlongPath(session, t);
        } else {
            // Progressive beam excavation: the crater keeps growing for the whole beam, even if
            // the original target is already dead.
            if (t >= ExcaliburTimeline.BEAM_START && t < ExcaliburTimeline.BEAM_END
                    && ((t - ExcaliburTimeline.BEAM_START) % BEAM_CARVE_INTERVAL) == 0) {
                carveBeamCrater(session, t);
            }
            if (targetAlive) {
                placeTarget(session, session.landingX, session.currentLandingY, session.landingZ, 0.0D);
            }
            if (t >= ExcaliburTimeline.BEAM_START + BEAM_DAMAGE_DELAY && t < ExcaliburTimeline.BEAM_END
                    && ((t - ExcaliburTimeline.BEAM_START - BEAM_DAMAGE_DELAY) % BEAM_DAMAGE_INTERVAL) == 0) {
                applyBeamDamage(session, t);
            }
        }
    }

    // ------------------------------------------------------------------ events

    private static void runCrossedEvents(Session session, int t) {
        int prev = session.prevT;
        if (prev < ExcaliburTimeline.AURA_START && t >= ExcaliburTimeline.AURA_START) {
            onAuraStart(session);
        }
        if (prev < ExcaliburTimeline.BURST && t >= ExcaliburTimeline.BURST) {
            onBurst(session);
        }
        if (prev < ExcaliburTimeline.SWING_START && t >= ExcaliburTimeline.SWING_START) {
            onSwingStart(session);
        }
        if (prev < ExcaliburTimeline.CONTACT && t >= ExcaliburTimeline.CONTACT) {
            onContact(session);
        }
        if (prev < ExcaliburTimeline.LAUNCH && t >= ExcaliburTimeline.LAUNCH) {
            onLaunch(session);
        }
        if (prev < ExcaliburTimeline.LAND && t >= ExcaliburTimeline.LAND) {
            onLand(session);
        }
        if (prev < ExcaliburTimeline.BEAM_START && t >= ExcaliburTimeline.BEAM_START) {
            onBeamStart(session);
        }
    }

    private static void onAuraStart(Session session) {
        ServerLevel level = session.level;
        Vec3 hand = session.handPoint(ExcaliburTimeline.AURA_START);
        level.sendParticles(DUST_PURPLE, hand.x, hand.y, hand.z, 10, 0.22D, 0.22D, 0.22D, 0.02D);
        level.sendParticles(DUST_MAGENTA, hand.x, hand.y, hand.z, 8, 0.18D, 0.18D, 0.18D, 0.02D);
        level.sendParticles(ParticleTypes.END_ROD, hand.x, hand.y, hand.z, 4, 0.3D, 0.3D, 0.3D, 0.03D);
    }

    private static void onBurst(Session session) {
        ServerLevel level = session.level;
        Vec3 hand = session.handPoint(ExcaliburTimeline.BURST);
        level.sendParticles(ParticleTypes.FLASH, hand.x, hand.y, hand.z, 1, 0.0D, 0.0D, 0.0D, 0.0D);
        level.sendParticles(DUST_PURPLE, hand.x, hand.y, hand.z, 22, 0.45D, 0.45D, 0.45D, 0.06D);
        level.sendParticles(DUST_MAGENTA, hand.x, hand.y, hand.z, 18, 0.4D, 0.4D, 0.4D, 0.06D);
        level.sendParticles(DUST_PINK_WHITE, hand.x, hand.y, hand.z, 12, 0.35D, 0.35D, 0.35D, 0.06D);
        level.sendParticles(ParticleTypes.END_ROD, hand.x, hand.y, hand.z, 12, 0.45D, 0.45D, 0.45D, 0.08D);
        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, hand.x, hand.y, hand.z, 10, 0.35D, 0.35D, 0.35D, 0.12D);
        level.sendParticles(ParticleTypes.FIREWORK, hand.x, hand.y, hand.z, 8, 0.45D, 0.45D, 0.45D, 0.10D);
        spawnDustRing(level, hand.x, hand.z, hand.y, 1.3D, 16, DUST_PURPLE, DUST_MAGENTA);
        spawnDustRing(level, hand.x, hand.z, hand.y, 2.1D, 20, DUST_RED, DUST_PINK_WHITE);
    }

    private static void onSwingStart(Session session) {
        ServerLevel level = session.level;
        Vec3 hand = session.handPoint(ExcaliburTimeline.SWING_START);
        level.sendParticles(DUST_MAGENTA, hand.x, hand.y, hand.z, 12, 0.25D, 0.25D, 0.25D, 0.04D);
        level.sendParticles(DUST_PURPLE, hand.x, hand.y, hand.z, 10, 0.25D, 0.25D, 0.25D, 0.04D);
        level.sendParticles(ParticleTypes.SWEEP_ATTACK, hand.x, hand.y, hand.z, 1, 0.0D, 0.0D, 0.0D, 0.0D);
    }

    private static void onContact(Session session) {
        ServerLevel level = session.level;
        LivingEntity target = session.target;
        Vec3 butt = session.buttPoint();
        if (isTargetAlive(session)) {
            applyNonLethalDamage(target, 0.08F, MAX_DAMAGE_CONTACT);
        }

        level.sendParticles(ParticleTypes.FLASH, butt.x, butt.y, butt.z, 1, 0.0D, 0.0D, 0.0D, 0.0D);
        level.sendParticles(DUST_PURPLE, butt.x, butt.y, butt.z, 36, 0.55D, 0.5D, 0.55D, 0.08D);
        level.sendParticles(DUST_MAGENTA, butt.x, butt.y, butt.z, 30, 0.5D, 0.45D, 0.5D, 0.08D);
        level.sendParticles(DUST_RED, butt.x, butt.y, butt.z, 20, 0.5D, 0.45D, 0.5D, 0.08D);
        level.sendParticles(DUST_PINK_WHITE, butt.x, butt.y, butt.z, 16, 0.4D, 0.4D, 0.4D, 0.07D);
        level.sendParticles(ParticleTypes.CRIT, butt.x, butt.y, butt.z, 24, 0.55D, 0.45D, 0.55D, 0.22D);
        level.sendParticles(ParticleTypes.ENCHANTED_HIT, butt.x, butt.y, butt.z, 16, 0.5D, 0.4D, 0.5D, 0.18D);
        level.sendParticles(ParticleTypes.SWEEP_ATTACK, butt.x, butt.y, butt.z, 4, 0.35D, 0.25D, 0.35D, 0.0D);
        level.sendParticles(ParticleTypes.END_ROD, butt.x, butt.y, butt.z, 10, 0.5D, 0.45D, 0.5D, 0.09D);
        level.sendParticles(ParticleTypes.CLOUD, butt.x, butt.y - 0.1D, butt.z, 10, 0.4D, 0.25D, 0.4D, 0.06D);
        spawnDustRing(level, butt.x, butt.z, butt.y, 1.5D, 18, DUST_PURPLE, DUST_MAGENTA);
        spawnDustRing(level, butt.x, butt.z, butt.y, 2.5D, 22, DUST_RED, DUST_PINK_WHITE);
    }

    private static void onLaunch(Session session) {
        ServerLevel level = session.level;
        Vec3 butt = session.buttPoint();
        level.sendParticles(ParticleTypes.FLASH, butt.x, butt.y, butt.z, 1, 0.0D, 0.0D, 0.0D, 0.0D);
        level.sendParticles(DUST_RED, butt.x, butt.y, butt.z, 26, 0.55D, 0.5D, 0.55D, 0.12D);
        level.sendParticles(DUST_PURPLE, butt.x, butt.y, butt.z, 22, 0.55D, 0.5D, 0.55D, 0.12D);
        level.sendParticles(DUST_MAGENTA, butt.x, butt.y, butt.z, 18, 0.5D, 0.45D, 0.5D, 0.10D);
        level.sendParticles(ParticleTypes.FLAME, butt.x, butt.y, butt.z, 16, 0.4D, 0.35D, 0.4D, 0.06D);
        level.sendParticles(ParticleTypes.LARGE_SMOKE, butt.x, butt.y, butt.z, 12, 0.45D, 0.35D, 0.45D, 0.03D);
        level.sendParticles(ParticleTypes.CLOUD, butt.x, butt.y - 0.4D, butt.z, 12, 0.5D, 0.15D, 0.5D, 0.06D);
        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, butt.x, butt.y, butt.z, 8, 0.4D, 0.4D, 0.4D, 0.12D);
    }

    private static void onLand(Session session) {
        ServerLevel level = session.level;
        LivingEntity target = session.target;
        if (isTargetAlive(session)) {
            if (!(target instanceof ServerPlayer)) {
                target.setYRot(session.awayYaw);
                target.setYHeadRot(session.awayYaw);
                target.setYBodyRot(session.awayYaw);
            }
            applyNonLethalDamage(target, 0.10F, MAX_DAMAGE_LANDING);
        }

        // Carve the landing crater and drop the target into it.
        carveCrater(session);
        double floorY = findFloorY(level, session.landingX, session.landingY, session.landingZ, 10.0D);
        if (!Double.isNaN(floorY)) {
            session.currentLandingY = floorY;
        }

        Vec3 center = new Vec3(session.landingX, session.landingY + 0.4D, session.landingZ);
        level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, center.x, center.y, center.z, 1, 0.0D, 0.0D, 0.0D, 0.0D);
        level.sendParticles(ParticleTypes.EXPLOSION, center.x, center.y, center.z, 8, 1.6D, 0.6D, 1.6D, 0.02D);
        level.sendParticles(ParticleTypes.FLASH, center.x, center.y, center.z, 1, 0.0D, 0.0D, 0.0D, 0.0D);
        level.sendParticles(DUST_RED, center.x, center.y, center.z, 50, 1.6D, 0.9D, 1.6D, 0.20D);
        level.sendParticles(DUST_PURPLE, center.x, center.y, center.z, 46, 1.6D, 1.0D, 1.6D, 0.20D);
        level.sendParticles(DUST_MAGENTA, center.x, center.y, center.z, 36, 1.5D, 0.9D, 1.5D, 0.18D);
        level.sendParticles(ParticleTypes.FLAME, center.x, center.y, center.z, 36, 1.2D, 0.6D, 1.2D, 0.08D);
        level.sendParticles(ParticleTypes.LARGE_SMOKE, center.x, center.y, center.z, 30, 1.5D, 0.8D, 1.5D, 0.06D);
        level.sendParticles(ParticleTypes.CLOUD, center.x, center.y - 0.2D, center.z, 24, 2.4D, 0.25D, 2.4D, 0.10D);
        level.sendParticles(ParticleTypes.LAVA, center.x, center.y + 0.2D, center.z, 14, 0.9D, 0.5D, 0.9D, 0.3D);
        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, center.x, center.y, center.z, 14, 1.1D, 0.7D, 1.1D, 0.22D);
        spawnDustRing(level, center.x, center.z, session.landingY + 0.25D, 4.5D, 28, DUST_PURPLE, DUST_MAGENTA);
        spawnDustRing(level, center.x, center.z, session.landingY + 0.25D, 6.5D, 34, DUST_RED, DUST_PINK_WHITE);

        // A few fires on the crater rim.
        for (int i = 0; i < 12; i++) {
            double angle = level.random.nextDouble() * Math.PI * 2.0D;
            double dist = 2.6D + level.random.nextDouble() * 3.4D;
            int fx = Mth.floor(session.landingX + Math.cos(angle) * dist);
            int fz = Mth.floor(session.landingZ + Math.sin(angle) * dist);
            tryPlaceFire(level, fx, fz, session.landingY + 2.0D, session.landingY - 6.0D);
        }
    }

    private static void onBeamStart(Session session) {
        ServerLevel level = session.level;
        double x = session.landingX;
        double y = session.landingY;
        double z = session.landingZ;
        level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, x, y + 1.0D, z, 1, 0.0D, 0.0D, 0.0D, 0.0D);
        level.sendParticles(ParticleTypes.FLASH, x, y + 1.0D, z, 1, 0.0D, 0.0D, 0.0D, 0.0D);
        level.sendParticles(DUST_PURPLE, x, y + 1.5D, z, 70, 2.8D, 2.8D, 2.8D, 0.18D);
        level.sendParticles(DUST_MAGENTA, x, y + 1.5D, z, 55, 2.6D, 2.6D, 2.6D, 0.16D);
        level.sendParticles(DUST_RED, x, y + 1.5D, z, 36, 2.6D, 2.4D, 2.6D, 0.16D);
        level.sendParticles(DUST_PINK_WHITE, x, y + 1.5D, z, 30, 2.4D, 2.4D, 2.4D, 0.14D);
        level.sendParticles(ParticleTypes.END_ROD, x, y + 2.0D, z, 26, 2.6D, 3.4D, 2.6D, 0.14D);
        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, x, y + 2.0D, z, 26, 2.8D, 3.4D, 2.8D, 0.28D);
        level.sendParticles(ParticleTypes.CLOUD, x, y + 0.4D, z, 32, 3.4D, 0.5D, 3.4D, 0.12D);
        level.sendParticles(ParticleTypes.LARGE_SMOKE, x, y + 1.5D, z, 26, 2.8D, 2.2D, 2.8D, 0.06D);
        level.sendParticles(ParticleTypes.FIREWORK, x, y + 2.0D, z, 20, 3.0D, 3.0D, 3.0D, 0.18D);
        level.sendParticles(ParticleTypes.LAVA, x, y + 1.0D, z, 10, 1.8D, 1.0D, 1.8D, 0.3D);
        spawnDustRing(level, x, z, y + 0.6D, 5.0D, 36, DUST_PURPLE, DUST_MAGENTA);
        spawnDustRing(level, x, z, y + 0.6D, 8.5D, 48, DUST_RED, DUST_PINK_WHITE);
    }

    private static void runContinuousFx(Session session, int t) {
        ServerLevel level = session.level;
        if (t >= ExcaliburTimeline.CONTACT && t < ExcaliburTimeline.LAUNCH) {
            Vec3 butt = session.buttPoint();
            level.sendParticles(level.random.nextBoolean() ? DUST_PURPLE : DUST_MAGENTA,
                    butt.x, butt.y, butt.z, 2, 0.35D, 0.35D, 0.35D, 0.04D);
            double angle = level.random.nextDouble() * Math.PI * 2.0D;
            double speed = 0.25D + level.random.nextDouble() * 0.3D;
            level.sendParticles(level.random.nextBoolean() ? DUST_RED : DUST_PINK_WHITE,
                    butt.x, butt.y, butt.z, 1,
                    Math.cos(angle) * speed, (level.random.nextDouble() - 0.35D) * speed, Math.sin(angle) * speed, 0.05D);
            if ((t & 3) == 0) {
                level.sendParticles(ParticleTypes.END_ROD, butt.x, butt.y, butt.z, 1, 0.4D, 0.3D, 0.4D, 0.05D);
            }
        } else if (t >= ExcaliburTimeline.LAUNCH && t < ExcaliburTimeline.LAND) {
            Vec3 pos = ExcaliburTimeline.flightPos(session.targetX, session.targetY, session.targetZ,
                    session.landingX, session.landingY, session.landingZ, t);
            double cy = pos.y + session.bbHeight * 0.5D;
            level.sendParticles(ParticleTypes.FLAME, pos.x, cy, pos.z, 2, 0.25D, 0.25D, 0.25D, 0.04D);
            level.sendParticles(DUST_RED, pos.x, cy, pos.z, 2, 0.3D, 0.3D, 0.3D, 0.08D);
            level.sendParticles(DUST_PURPLE, pos.x, cy, pos.z, 2, 0.35D, 0.35D, 0.35D, 0.08D);
            if ((t & 1) == 0) {
                level.sendParticles(ParticleTypes.LARGE_SMOKE, pos.x, cy, pos.z, 1, 0.25D, 0.2D, 0.25D, 0.02D);
            }
        } else if (t >= ExcaliburTimeline.BEAM_START && t < ExcaliburTimeline.BEAM_END) {
            if ((t & 1) == 0) {
                double spread = 4.2D + 4.6D * beamProgress(t);
                double x = session.landingX + 0.5D;
                double y = session.currentLandingY + 1.0D;
                double z = session.landingZ + 0.5D;
                level.sendParticles(DUST_PURPLE, x, y, z, 3, spread, 6.0D, spread, 0.04D);
                level.sendParticles(DUST_MAGENTA, x, y, z, 2, spread * 0.9D, 5.0D, spread * 0.9D, 0.04D);
                if ((t & 3) == 0) {
                    level.sendParticles(DUST_RED, x, y + 1.0D, z, 2, spread * 1.1D, 4.5D, spread * 1.1D, 0.05D);
                }
                if ((t % 6) == 0) {
                    level.sendParticles(ParticleTypes.CLOUD, x, y + 0.2D, z, 3, 3.4D, 0.6D, 3.4D, 0.06D);
                    level.sendParticles(ParticleTypes.ELECTRIC_SPARK, x, y + 2.0D, z, 3, 3.2D, 4.2D, 3.2D, 0.16D);
                    level.sendParticles(ParticleTypes.FLAME, x, y + 0.8D, z, 2, 2.6D, 1.2D, 2.6D, 0.06D);
                    level.sendParticles(ParticleTypes.END_ROD, x, y + 3.0D, z, 2, 2.8D, 4.6D, 2.8D, 0.10D);
                }
                if ((t % 10) == 0) {
                    level.sendParticles(ParticleTypes.LARGE_SMOKE, x, y + 1.0D, z, 3, 3.6D, 1.6D, 3.6D, 0.04D);
                    level.sendParticles(ParticleTypes.FIREWORK, x, y + 2.0D, z, 2, 3.4D, 5.0D, 3.4D, 0.12D);
                }
            }
        } else if (t > ExcaliburTimeline.BEAM_END && t <= ExcaliburTimeline.END) {
            if ((t % 3) == 0) {
                double x = session.landingX + 0.5D;
                double y = session.landingY + 0.8D;
                double z = session.landingZ + 0.5D;
                level.sendParticles(DUST_EMBER, x, y, z, 2, 3.6D, 2.6D, 3.6D, 0.02D);
                level.sendParticles(ParticleTypes.LARGE_SMOKE, x, y + 0.5D, z, 1, 2.4D, 1.6D, 2.4D, 0.015D);
            }
        }
    }

    // ------------------------------------------------------------------ beam carving & damage

    private static double beamProgress(int t) {
        return Mth.clamp((t - ExcaliburTimeline.BEAM_START)
                / (double) (ExcaliburTimeline.BEAM_END - ExcaliburTimeline.BEAM_START), 0.0D, 1.0D);
    }

    private static double easeOutCubic(double t) {
        double inv = 1.0D - Mth.clamp(t, 0.0D, 1.0D);
        return 1.0D - inv * inv * inv;
    }

    /**
     * Excavates the growing beam crater (a wide bowl up to radius 14 / depth 16) and clears a
     * vertical shaft above it into the sky. Called every few ticks while the beam is active, so
     * the hole progressively expands instead of popping in all at once.
     */
    private static void carveBeamCrater(Session session, int t) {
        ServerLevel level = session.level;
        double e = easeOutCubic(beamProgress(t));
        double radius = BEAM_CRATER_START_RADIUS + (BEAM_CRATER_RADIUS - BEAM_CRATER_START_RADIUS) * e;
        double depth = BEAM_CRATER_START_DEPTH + (BEAM_CRATER_DEPTH - BEAM_CRATER_START_DEPTH) * e;
        double cx = session.landingX;
        double cz = session.landingZ;
        double surf = session.landingY;
        double rSq = radius * radius;
        double colSq = BEAM_COLUMN_RADIUS * BEAM_COLUMN_RADIUS;
        int minX = Mth.floor(cx - radius);
        int maxX = Mth.floor(cx + radius);
        int minZ = Mth.floor(cz - radius);
        int maxZ = Mth.floor(cz + radius);
        int minBuild = level.getMinBuildHeight();
        int maxBuild = level.getMaxBuildHeight();
        int surfaceTop = Math.min(maxBuild - 1, Mth.floor(surf + 0.6D));
        int columnTop = Math.min(maxBuild - 1,
                Mth.floor(surf + 1.0D + BEAM_COLUMN_HEIGHT * e));
        int broken = 0;
        int particleBursts = 0;
        for (int bx = minX; bx <= maxX; bx++) {
            for (int bz = minZ; bz <= maxZ; bz++) {
                double dx = bx + 0.5D - cx;
                double dz = bz + 0.5D - cz;
                double dSq = dx * dx + dz * dz;
                boolean inBowl = dSq <= rSq;
                boolean inColumn = dSq <= colSq;
                if (!inBowl && !inColumn) {
                    continue;
                }
                double profile = inBowl ? Math.sqrt(Math.max(0.0D, 1.0D - dSq / rSq)) : 0.0D;
                int floorBy = Mth.floor(surf - depth * profile - 0.5D);
                int topBy = inColumn ? columnTop : surfaceTop;
                for (int by = Math.max(minBuild, floorBy); by <= topBy; by++) {
                    BlockPos pos = new BlockPos(bx, by, bz);
                    BlockState state = level.getBlockState(pos);
                    if (!canSmash(level, pos, state)) {
                        continue;
                    }
                    level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
                    broken++;
                    if ((broken % 9) == 0 && particleBursts < 42) {
                        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, state),
                                bx + 0.5D, by + 0.5D, bz + 0.5D, 2, 0.35D, 0.35D, 0.35D, 0.16D);
                        particleBursts++;
                    }
                }
            }
        }
        if (broken > 0) {
            double floorY = findFloorY(level, cx, surf, cz, BEAM_CRATER_DEPTH + 8.0D);
            if (!Double.isNaN(floorY)) {
                session.currentLandingY = floorY;
            }
        }
    }

    /**
     * Heavy beam damage: every few ticks every living entity standing in the beam's crater /
     * column takes a huge armor-bypassing magic hit. Regular mobs evaporate almost immediately;
     * tanky bosses survive only a brief moment. The attacker, creative/spectator players and
     * multipart sub-entities are skipped.
     */
    private static void applyBeamDamage(Session session, int t) {
        ServerLevel level = session.level;
        double radius = BEAM_CRATER_START_RADIUS
                + (BEAM_CRATER_RADIUS - BEAM_CRATER_START_RADIUS) * easeOutCubic(beamProgress(t));
        double hitRadius = Math.max(6.0D, radius);
        double minY = session.currentLandingY - 8.0D;
        double maxY = session.landingY + 64.0D;
        double cx = session.landingX;
        double cz = session.landingZ;
        AABB box = new AABB(cx - hitRadius, minY, cz - hitRadius, cx + hitRadius, maxY, cz + hitRadius);
        List<LivingEntity> hits = level.getEntitiesOfClass(LivingEntity.class, box);
        if (hits.isEmpty()) {
            return;
        }
        Holder<DamageType> magicType = level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE)
                .getHolderOrThrow(DamageTypes.MAGIC);
        // Magic damage type (bypasses armor) while still crediting the attacker as the source.
        DamageSource source = new DamageSource(magicType, session.attacker, session.attacker);
        double rSq = hitRadius * hitRadius;
        for (LivingEntity entity : hits) {
            if (entity == session.attacker) {
                continue;
            }
            if (!entity.isAlive() || entity.isRemoved() || entity.level() != level) {
                continue;
            }
            if (entity instanceof Player player && (player.isCreative() || player.isSpectator())) {
                continue;
            }
            if (entity.isSpectator()) {
                continue;
            }
            double dx = entity.getX() - cx;
            double dz = entity.getZ() - cz;
            if (dx * dx + dz * dz > rSq) {
                continue;
            }
            double ey = entity.getY();
            if (ey + entity.getBbHeight() < minY || ey > maxY) {
                continue;
            }
            boolean isTarget = entity == session.target;
            if (!isTarget && entity.isInvulnerable()) {
                continue;
            }
            if (isTarget && !(entity instanceof ServerPlayer)) {
                // The session pins mob targets invulnerable during flight; the beam itself must hurt them.
                entity.setInvulnerable(false);
            }
            float dmg = Math.max(18.0F, entity.getMaxHealth() * 0.32F);
            entity.invulnerableTime = 0;
            boolean hurt = entity.hurt(source, dmg);
            if (hurt) {
                double px = entity.getX();
                double py = entity.getY() + entity.getBbHeight() * 0.5D;
                double pz = entity.getZ();
                level.sendParticles(ParticleTypes.FLAME, px, py, pz, 3, 0.3D, 0.4D, 0.3D, 0.04D);
                level.sendParticles(DUST_PINK_WHITE, px, py, pz, 2, 0.3D, 0.4D, 0.3D, 0.06D);
                if (entity.isAlive()) {
                    entity.setSecondsOnFire(4);
                }
            }
        }
    }

    // ------------------------------------------------------------------ world edits

    private static void smashTunnel(Session session, double x, double y, double z) {
        ServerLevel level = session.level;
        int cx = Mth.floor(x);
        int cz = Mth.floor(z);
        int minY = Mth.floor(y - 0.35D);
        int maxY = Mth.floor(y + session.bbHeight + 0.35D);
        int broken = 0;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                for (int by = minY; by <= maxY; by++) {
                    if (by <= level.getMinBuildHeight() || by >= level.getMaxBuildHeight()) {
                        continue;
                    }
                    BlockPos pos = new BlockPos(cx + dx, by, cz + dz);
                    BlockState state = level.getBlockState(pos);
                    if (!canSmash(level, pos, state)) {
                        continue;
                    }
                    level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
                    if ((broken & 3) == 0) {
                        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, state),
                                pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D,
                                3, 0.35D, 0.35D, 0.35D, 0.12D);
                    }
                    broken++;
                }
            }
        }
    }

    private static void layFireAlongPath(Session session, int t) {
        double progress = ExcaliburTimeline.flightProgress(t);
        double travelled = progress * ExcaliburTimeline.FLIGHT_DISTANCE;
        while (session.nextFireDist <= travelled) {
            double dist = session.nextFireDist;
            session.nextFireDist += 5.5D;
            double f = Mth.clamp(dist / ExcaliburTimeline.FLIGHT_DISTANCE, 0.0D, 1.0D);
            double x = session.targetX + (session.landingX - session.targetX) * f;
            double z = session.targetZ + (session.landingZ - session.targetZ) * f;
            double pathY = session.targetY + (session.landingY - session.targetY) * f
                    + ExcaliburTimeline.FLIGHT_ARC * Math.sin(Math.PI * f);
            int bx = Mth.floor(x);
            int bz = Mth.floor(z);
            tryPlaceFire(session.level, bx, bz, pathY + 0.6D, pathY - 5.0D);
        }
    }

    private static void tryPlaceFire(ServerLevel level, int bx, int bz, double fromY, double downY) {
        int startY = Math.min(Mth.floor(fromY), level.getMaxBuildHeight() - 2);
        int minY = Math.max(Mth.floor(downY), level.getMinBuildHeight() + 1);
        for (int by = startY; by >= minY; by--) {
            BlockPos pos = new BlockPos(bx, by, bz);
            BlockState state = level.getBlockState(pos);
            if (state.isAir()) {
                continue;
            }
            if (!state.getCollisionShape(level, pos).isEmpty()) {
                BlockPos firePos = pos.above();
                if (level.getBlockState(firePos).isAir()) {
                    BlockState fire = Blocks.FIRE.defaultBlockState();
                    if (fire.canSurvive(level, firePos)) {
                        level.setBlock(firePos, fire, 3);
                    }
                }
                return;
            }
        }
    }

    private static void carveCrater(Session session) {
        ServerLevel level = session.level;
        double cx = session.landingX;
        double cy = session.landingY - 1.6D;
        double cz = session.landingZ;
        double r = CRATER_RADIUS;
        double rSq = r * r;
        int minX = Mth.floor(cx - r);
        int maxX = Mth.floor(cx + r);
        int minY = Math.max(level.getMinBuildHeight(), Mth.floor(cy - r));
        int maxY = Math.min(level.getMaxBuildHeight() - 1, Mth.floor(cy + r));
        int minZ = Mth.floor(cz - r);
        int maxZ = Mth.floor(cz + r);
        int broken = 0;
        for (int bx = minX; bx <= maxX; bx++) {
            for (int bz = minZ; bz <= maxZ; bz++) {
                for (int by = minY; by <= maxY; by++) {
                    double ddx = bx + 0.5D - cx;
                    double ddy = by + 0.5D - cy;
                    double ddz = bz + 0.5D - cz;
                    if (ddx * ddx + ddy * ddy + ddz * ddz > rSq) {
                        continue;
                    }
                    BlockPos pos = new BlockPos(bx, by, bz);
                    BlockState state = level.getBlockState(pos);
                    if (!canSmash(level, pos, state)) {
                        continue;
                    }
                    level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
                    if ((broken % 5) == 0) {
                        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, state),
                                bx + 0.5D, by + 0.5D, bz + 0.5D, 4, 0.4D, 0.4D, 0.4D, 0.18D);
                    }
                    broken++;
                }
            }
        }
    }

    private static double findFloorY(ServerLevel level, double x, double nearY, double z, double searchDown) {
        int bx = Mth.floor(x);
        int bz = Mth.floor(z);
        int start = Mth.floor(nearY) + 1;
        int min = Math.max(level.getMinBuildHeight() + 1, Mth.floor(nearY - searchDown));
        for (int by = start; by >= min; by--) {
            BlockPos pos = new BlockPos(bx, by, bz);
            BlockState state = level.getBlockState(pos);
            if (!state.isAir() && state.getFluidState().isEmpty()) {
                return by + state.getCollisionShape(level, pos).max(net.minecraft.core.Direction.Axis.Y) + 0.0D;
            }
        }
        return Double.NaN;
    }

    private static boolean canSmash(ServerLevel level, BlockPos pos, BlockState state) {
        if (state.isAir()) {
            return false;
        }
        if (state.is(Blocks.BEDROCK) || state.is(Blocks.BARRIER) || state.is(Blocks.COMMAND_BLOCK)
                || state.is(Blocks.CHAIN_COMMAND_BLOCK) || state.is(Blocks.REPEATING_COMMAND_BLOCK)
                || state.is(Blocks.STRUCTURE_BLOCK) || state.is(Blocks.JIGSAW)
                || state.is(Blocks.END_PORTAL) || state.is(Blocks.END_PORTAL_FRAME)
                || state.is(Blocks.END_GATEWAY) || state.is(Blocks.NETHER_PORTAL)
                || state.is(Blocks.REINFORCED_DEEPSLATE) || state.is(Blocks.LIGHT)) {
            return false;
        }
        return state.getDestroySpeed(level, pos) >= 0.0F;
    }

    private static void applyNonLethalDamage(LivingEntity target, float fraction, float maxDamage) {
        float hp = target.getHealth();
        if (hp <= 1.0F) {
            return;
        }
        float dmg = Math.min(hp - 1.0F, Math.min(maxDamage, Math.max(1.5F, target.getMaxHealth() * fraction)));
        if (dmg > 0.0F) {
            target.setHealth(Math.max(1.0F, hp - dmg));
            target.hurtTime = 10;
            target.invulnerableTime = 0;
        }
    }

    private static void spawnDustRing(ServerLevel level, double x, double z, double y, double radius,
                                      int points, ParticleOptions primary, ParticleOptions accent) {
        for (int i = 0; i < points; i++) {
            double angle = Math.PI * 2.0D * i / points;
            double px = x + Math.cos(angle) * radius;
            double pz = z + Math.sin(angle) * radius;
            level.sendParticles((i & 1) == 0 ? primary : accent, px, y, pz, 1, 0.0D, 0.0D, 0.0D, 0.0D);
        }
    }
}

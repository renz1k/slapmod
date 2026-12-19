package com.mrdim.slapmod.server;

import com.mrdim.slapmod.common.ChargedVariant;
import com.mrdim.slapmod.common.SlimeTimeline;
import com.mrdim.slapmod.network.NetworkHandler;
import com.mrdim.slapmod.network.S2CChargedStartPacket;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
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
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.PacketDistributor;
import org.joml.Vector3f;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;

/**
 * Server-authoritative driver for the charged "That Time I Got Reincarnated As A Slime" slap.
 *
 * <p>The attacker is pinned and turned toward the impact point for the whole 320-tick show
 * (2:07-2:23 soundtrack). The chosen enemy (preferred) or aimed block location is validated
 * within {@link SlimeTimeline#CAST_RANGE} blocks. Server-side particles accompany the client's
 * procedural orb / energy lines / contact stars, then at 2:18 (t=220) the blast carves a huge
 * crater, damages / ignites / knocks back everything in range, and a staggered mountain of ash
 * is raised from the crater over the following ticks. All sessions keep their impact chunk loaded
 * with a ticket and clean up on logout / server stop.
 */
public final class SlimeManager {
    private static final TicketType<ChunkPos> SHOW_TICKET =
            TicketType.create("slapmod_slime_show", Comparator.comparingLong(ChunkPos::toLong));
    private static final Logger LOGGER = LoggerFactory.getLogger("slapmod");

    private static final List<Session> SESSIONS = new ArrayList<>();
    /** Columns around the pinned attacker are never carved/buried, so a cast near the attacker cannot trap them. */
    private static final double ATTACKER_SAFE_RADIUS = 2.5D;

    // Colossal explosion crater (2:18).
    private static final int CRATER_RADIUS = 22;
    private static final int CRATER_DEPTH = 20;
    private static final int CARVE_STEPS = 12;
    private static final int CARVE_TOP_ABOVE_SURFACE = 10;

    // Mountain of ash built from the crater after the blast.
    private static final int MOUNTAIN_START = SlimeTimeline.EXPLOSION + CARVE_STEPS; // 232
    private static final int MOUNTAIN_END = SlimeTimeline.END - 24;                 // 296
    private static final double CONE_RADIUS = 18.5D;
    private static final double CONE_PEAK = 8.0D;
    private static final double CONE_SLOPE = 14.0D;

    // Blast damage / knockback / ignition.
    private static final double BLAST_RADIUS = 30.0D;
    private static final float BLAST_MAX_DAMAGE = 46.0F;

    private static final DustParticleOptions DUST_BLUE =
            new DustParticleOptions(new Vector3f(0.14F, 0.46F, 1.0F), 1.9F);
    private static final DustParticleOptions DUST_CYAN =
            new DustParticleOptions(new Vector3f(0.42F, 0.80F, 1.0F), 1.7F);
    private static final DustParticleOptions DUST_WHITE_BLUE =
            new DustParticleOptions(new Vector3f(0.82F, 0.94F, 1.0F), 1.5F);
    private static final DustParticleOptions DUST_ASH =
            new DustParticleOptions(new Vector3f(0.56F, 0.57F, 0.60F), 2.4F);

    private static final class Session {
        final ServerLevel level;
        final ServerPlayer attacker;
        final LivingEntity target; // nullable when aimed at a location
        final UUID attackerId;
        final UUID targetId;       // nullable
        final int attackerEntityId;
        final int targetEntityId;  // -1 when aimed at a location
        final long startTick;

        final double attackerX, attackerY, attackerZ;
        final double impactX, impactY, impactZ;
        final double dirX, dirZ;
        final float bbWidth, bbHeight;
        final ChunkPos ticketPos;

        int prevT = -1;
        int carveStep;
        int levelsDone;
        final int mountainMinY;
        final int mountainTotalLevels;
        float yaw;
        float pitch;

        Session(ServerLevel level, ServerPlayer attacker, LivingEntity target,
                double attackerX, double attackerY, double attackerZ,
                double impactX, double impactY, double impactZ,
                double dirX, double dirZ, float bbWidth, float bbHeight, ChunkPos ticketPos) {
            this.level = level;
            this.attacker = attacker;
            this.target = target;
            this.attackerId = attacker.getUUID();
            this.targetId = target != null ? target.getUUID() : null;
            this.attackerEntityId = attacker.getId();
            this.targetEntityId = target != null ? target.getId() : -1;
            this.startTick = level.getGameTime();
            this.attackerX = attackerX;
            this.attackerY = attackerY;
            this.attackerZ = attackerZ;
            this.impactX = impactX;
            this.impactY = impactY;
            this.impactZ = impactZ;
            this.dirX = dirX;
            this.dirZ = dirZ;
            this.bbWidth = bbWidth;
            this.bbHeight = bbHeight;
            this.ticketPos = ticketPos;
            this.mountainMinY = Mth.floor(impactY - CRATER_DEPTH) + 1;
            int maxY = Mth.floor(impactY + CONE_PEAK + 4.0D);
            this.mountainTotalLevels = Math.max(1, maxY - this.mountainMinY + 1);
            this.yaw = attacker.getYRot();
            this.pitch = Mth.clamp(attacker.getXRot(), -85.0F, 85.0F);
        }
    }

    private SlimeManager() {}

    // ------------------------------------------------------------------ queries

    public static boolean isBusy(Entity entity) {
        for (Session session : SESSIONS) {
            if (session.attacker == entity || (session.target != null && session.target == entity)) {
                return true;
            }
        }
        return false;
    }

    public static boolean isBusy(UUID playerId) {
        for (Session session : SESSIONS) {
            if (session.attackerId.equals(playerId)
                    || (session.targetId != null && session.targetId.equals(playerId))) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ lifecycle

    /**
     * Starts the Slime cinematic. {@code target} may be null for an aimed block location.
     * Returns false if busy, invalid, out of range, or the location is not consistent with the
     * attacker's line of sight.
     */
    public static boolean start(ServerLevel level, ServerPlayer attacker, LivingEntity target,
                                double aimedX, double aimedY, double aimedZ) {
        if (attacker == null || level == null) {
            return false;
        }
        if (isBusy(attacker) || (target != null && isBusy(target))) {
            LOGGER.info("Slime cast rejected: busy attacker={}", attacker.getScoreboardName());
            return false;
        }
        if (!attacker.isAlive() || attacker.isSpectator() || attacker.level() != level) {
            LOGGER.info("Slime cast rejected: attacker not available ({})", attacker.getScoreboardName());
            return false;
        }
        if (target != null && (!target.isAlive() || target == attacker || target.level() != level)) {
            LOGGER.info("Slime cast rejected: invalid target ({})", target.getScoreboardName());
            return false;
        }

        Vec3 eye = attacker.getEyePosition();
        double range = SlimeTimeline.CAST_RANGE;
        double ix, iy, iz;

        if (target != null) {
            Vec3 tp = target.position();
            double distSq = eye.distanceToSqr(tp.x, tp.y + target.getBbHeight() * 0.5D, tp.z);
            if (distSq > (range + 2.0D) * (range + 2.0D)) {
                LOGGER.info("Slime cast rejected: target out of range dist={}", String.format("%.2f", Math.sqrt(distSq)));
                return false;
            }
            ix = tp.x;
            iz = tp.z;
            // Prefer the ground under the enemy so the crater and ash mountain sit on terrain.
            double floor = findFloorY(level, ix, tp.y + 1.0D, iz, 12.0D);
            iy = Double.isNaN(floor) ? tp.y : floor;
        } else {
            if (!Double.isFinite(aimedX) || !Double.isFinite(aimedY) || !Double.isFinite(aimedZ)) {
                LOGGER.info("Slime cast rejected: non-finite aim location");
                return false;
            }
            double distSq = eye.distanceToSqr(aimedX, aimedY, aimedZ);
            if (distSq < 0.25D || distSq > (range + 2.0D) * (range + 2.0D)) {
                LOGGER.info("Slime cast rejected: aim location out of range dist={}", String.format("%.2f", Math.sqrt(distSq)));
                return false;
            }
            // Validate the location against a real block ray from the attacker's eyes. The ray must
            // continue slightly past the aimed surface point: clipping exactly to a face can report
            // MISS because the endpoint lies on the boundary and never enters the block.
            Vec3 delta = new Vec3(aimedX - eye.x, aimedY - eye.y, aimedZ - eye.z);
            double dist = delta.length();
            double extend = Math.min(dist + 1.5D, (range + 2.0D) + 1.5D);
            Vec3 end = eye.add(delta.scale(extend / dist));
            BlockHitResult hit = level.clip(new ClipContext(
                    eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, attacker));
            if (hit.getType() == HitResult.Type.MISS) {
                LOGGER.info("Slime cast rejected: aim ray missed blocks at ({}, {}, {}) from eye=({}, {}, {})",
                        String.format("%.2f", aimedX), String.format("%.2f", aimedY), String.format("%.2f", aimedZ),
                        String.format("%.2f", eye.x), String.format("%.2f", eye.y), String.format("%.2f", eye.z));
                return false;
            }
            Vec3 hp = hit.getLocation();
            if (hp.distanceToSqr(aimedX, aimedY, aimedZ) > 12.25D) {
                // The client's ray can be a tick stale (movement / lag) or clipped a corner differently.
                // The server ray still proves line of sight, so use its first surface as the impact.
                LOGGER.info("Slime cast adjusted: client aim ({}, {}, {}) -> server hit ({}, {}, {})",
                        String.format("%.2f", aimedX), String.format("%.2f", aimedY), String.format("%.2f", aimedZ),
                        String.format("%.2f", hp.x), String.format("%.2f", hp.y), String.format("%.2f", hp.z));
            }
            ix = hp.x;
            iy = hp.y;
            iz = hp.z;
        }

        Vec3 aAnchor = attacker.position();
        double dx = ix - aAnchor.x;
        double dz = iz - aAnchor.z;
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len < SlimeTimeline.MIN_YAW_HORIZONTAL) {
            // Impact almost straight below/above the attacker: tiny dx/dz would give a random
            // horizontal direction. Use the attacker's current facing instead.
            double yawRad = Math.toRadians(attacker.getYRot());
            dx = -Math.sin(yawRad);
            dz = Math.cos(yawRad);
            len = Math.sqrt(dx * dx + dz * dz);
        }
        if (len < 1.0E-3D || !Double.isFinite(len)) {
            dx = 0.0D;
            dz = 1.0D;
            len = 1.0D;
        }
        dx /= len;
        dz /= len;

        int bx = Mth.floor(ix) >> 4;
        int bz = Mth.floor(iz) >> 4;
        ChunkPos impactChunk = new ChunkPos(bx, bz);
        try {
            level.getChunkSource().addRegionTicket(SHOW_TICKET, impactChunk,
                    SlimeTimeline.TICKET_RADIUS, impactChunk);
            level.getChunk(bx, bz);
        } catch (RuntimeException ex) {
            try {
                level.getChunkSource().removeRegionTicket(SHOW_TICKET, impactChunk,
                        SlimeTimeline.TICKET_RADIUS, impactChunk);
            } catch (RuntimeException ignored) {
            }
            return false;
        }

        float bbWidth = target != null ? Math.max(0.3F, target.getBbWidth()) : 0.6F;
        float bbHeight = target != null ? Math.max(0.9F, target.getBbHeight()) : 1.8F;

        Session session = new Session(level, attacker, target,
                aAnchor.x, aAnchor.y, aAnchor.z,
                ix, iy, iz, dx, dz, bbWidth, bbHeight, impactChunk);
        SESSIONS.add(session);

        // Pin and turn the attacker toward the impact point from the very first tick.
        pinAttacker(session);
        LOGGER.info("Slime cast start: attacker={} target={} impact=({}, {}, {}) attackerPos=({}, {}, {}) horizontal={} dy={} dir=({}, {})",
                attacker.getScoreboardName(),
                target != null ? target.getScoreboardName() : "location",
                String.format("%.2f", ix), String.format("%.2f", iy), String.format("%.2f", iz),
                String.format("%.2f", aAnchor.x), String.format("%.2f", aAnchor.y), String.format("%.2f", aAnchor.z),
                String.format("%.2f", Math.sqrt((ix - aAnchor.x) * (ix - aAnchor.x) + (iz - aAnchor.z) * (iz - aAnchor.z))),
                String.format("%.2f", iy - (aAnchor.y + SlimeTimeline.EYE_HEIGHT)),
                String.format("%.2f", dx), String.format("%.2f", dz));

        S2CChargedStartPacket packet = new S2CChargedStartPacket(
                ChargedVariant.SLIME.id(),
                session.attackerEntityId,
                session.targetEntityId,
                session.startTick,
                session.attackerX, session.attackerY, session.attackerZ,
                session.impactX, session.impactY, session.impactZ,
                session.impactX, session.impactY, session.impactZ,
                session.impactX, session.impactY, session.impactZ,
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
                cleanup(session);
                iterator.remove();
                continue;
            }
            boolean attackerOk = session.attacker != null && !session.attacker.isRemoved()
                    && session.attacker.isAlive() && !session.attacker.isSpectator()
                    && session.attacker.level() == session.level;
            if (!attackerOk) {
                cleanup(session);
                SlapLogic.clearCooldown(session.attackerId);
                iterator.remove();
                continue;
            }
            long now = session.level.getGameTime();
            int t = (int) Math.max(0L, now - session.startTick);
            if (t > SlimeTimeline.END + 6) {
                cleanup(session);
                iterator.remove();
                continue;
            }
            runCrossedEvents(session, t);
            if (t < SlimeTimeline.END) {
                pinAttacker(session);
            }
            runContinuousFx(session, t);
            if (t >= SlimeTimeline.EXPLOSION) {
                runAftermath(session, t);
            }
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
                cleanup(session);
                iterator.remove();
            }
            // A target logging out does not cancel the blast; the aim point is already fixed.
        }
    }

    public static void clearAll() {
        for (Session session : SESSIONS) {
            cleanup(session);
        }
        SESSIONS.clear();
    }

    private static void cleanup(Session session) {
        try {
            session.level.getChunkSource().removeRegionTicket(SHOW_TICKET, session.ticketPos,
                    SlimeTimeline.TICKET_RADIUS, session.ticketPos);
        } catch (RuntimeException ignored) {
        }
    }

    // ------------------------------------------------------------------ per-tick control

    private static void pinAttacker(Session session) {
        ServerPlayer attacker = session.attacker;
        if (attacker == null || attacker.isRemoved() || attacker.level() != session.level) {
            return;
        }
        Vec3 eye = new Vec3(session.attackerX, session.attackerY + SlimeTimeline.EYE_HEIGHT, session.attackerZ);
        double dx = session.impactX - eye.x;
        double dy = session.impactY - eye.y;
        double dz = session.impactZ - eye.z;
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        // Keep the last stable facing when the impact is almost straight above/below the
        // attacker; only pitch follows the vertical direction in that case.
        if (horizontal > SlimeTimeline.MIN_YAW_HORIZONTAL) {
            session.yaw = (float) (Mth.atan2(dz, dx) * (180.0D / Math.PI)) - 90.0F;
        }
        if (horizontal > SlimeTimeline.MIN_YAW_HORIZONTAL || Math.abs(dy) > 0.05D) {
            session.pitch = Mth.clamp(
                    (float) (-(Mth.atan2(dy, horizontal) * (180.0D / Math.PI))), -85.0F, 85.0F);
        }
        attacker.setDeltaMovement(0.0D, 0.0D, 0.0D);
        attacker.fallDistance = 0.0F;
        attacker.connection.teleport(session.attackerX, session.attackerY, session.attackerZ,
                session.yaw, session.pitch);
    }

    // ------------------------------------------------------------------ events

    private static void runCrossedEvents(Session session, int t) {
        int prev = session.prevT;
        if (prev < SlimeTimeline.RAISE && t >= SlimeTimeline.RAISE) {
            onRaise(session);
        }
        if (prev < SlimeTimeline.ORB_START && t >= SlimeTimeline.ORB_START) {
            onOrbStart(session);
        }
        if (prev < SlimeTimeline.BURST && t >= SlimeTimeline.BURST) {
            onBurst(session);
        }
        if (prev < SlimeTimeline.LOWER_START && t >= SlimeTimeline.LOWER_START) {
            onLower(session);
        }
        if (prev < SlimeTimeline.AIM && t >= SlimeTimeline.AIM) {
            onAim(session);
        }
        if (prev < SlimeTimeline.IMPACT && t >= SlimeTimeline.IMPACT) {
            onImpact(session);
        }
        if (prev < SlimeTimeline.EXPLOSION && t >= SlimeTimeline.EXPLOSION) {
            onExplosion(session);
        }
    }

    private static Vec3 energyAt(Session s, double t) {
        return SlimeTimeline.energyCenter(s.attackerX, s.attackerY, s.attackerZ,
                s.impactX, s.impactY, s.impactZ, t);
    }

    private static void onRaise(Session s) {
        ServerLevel level = s.level;
        Vec3 c = energyAt(s, SlimeTimeline.RAISE);
        level.sendParticles(DUST_CYAN, c.x, c.y, c.z, 8, 0.26D, 0.20D, 0.26D, 0.03D);
        level.sendParticles(DUST_BLUE, c.x, c.y, c.z, 5, 0.22D, 0.18D, 0.22D, 0.03D);
    }

    private static void onOrbStart(Session s) {
        ServerLevel level = s.level;
        Vec3 c = energyAt(s, SlimeTimeline.ORB_START);
        level.sendParticles(DUST_BLUE, c.x, c.y, c.z, 14, 0.16D, 0.16D, 0.16D, 0.03D);
        level.sendParticles(DUST_CYAN, c.x, c.y, c.z, 8, 0.14D, 0.14D, 0.14D, 0.03D);
        level.sendParticles(ParticleTypes.END_ROD, c.x, c.y, c.z, 4, 0.20D, 0.20D, 0.20D, 0.04D);
        spawnDustRing(level, c.x, c.z, c.y, 0.42D, 12, DUST_BLUE, DUST_CYAN);
    }

    private static void onBurst(Session s) {
        ServerLevel level = s.level;
        Vec3 c = energyAt(s, SlimeTimeline.BURST + 6);
        level.sendParticles(ParticleTypes.FLASH, c.x, c.y, c.z, 1, 0.0D, 0.0D, 0.0D, 0.0D);
        level.sendParticles(DUST_BLUE, c.x, c.y, c.z, 44, 1.22D, 1.22D, 1.22D, 0.08D);
        level.sendParticles(DUST_CYAN, c.x, c.y, c.z, 32, 1.12D, 1.12D, 1.12D, 0.08D);
        level.sendParticles(DUST_WHITE_BLUE, c.x, c.y, c.z, 16, 0.95D, 0.95D, 0.95D, 0.06D);
        level.sendParticles(ParticleTypes.END_ROD, c.x, c.y, c.z, 16, 1.10D, 1.10D, 1.10D, 0.10D);
        level.sendParticles(ParticleTypes.FIREWORK, c.x, c.y, c.z, 12, 1.05D, 1.05D, 1.05D, 0.10D);
        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, c.x, c.y, c.z, 10, 0.95D, 0.95D, 0.95D, 0.14D);
        spawnDustRing(level, c.x, c.z, c.y, 2.3D, 24, DUST_BLUE, DUST_CYAN);
        spawnDustRing(level, c.x, c.z, c.y, 3.5D, 30, DUST_BLUE, DUST_WHITE_BLUE);
    }

    private static void onLower(Session s) {
        ServerLevel level = s.level;
        Vec3 c = energyAt(s, SlimeTimeline.LOWER_START + 4);
        level.sendParticles(DUST_CYAN, c.x, c.y, c.z, 14, 0.55D, 0.45D, 0.55D, 0.05D);
        level.sendParticles(DUST_BLUE, c.x, c.y, c.z, 8, 0.50D, 0.40D, 0.50D, 0.05D);
    }

    private static void onAim(Session s) {
        ServerLevel level = s.level;
        Vec3 c = energyAt(s, SlimeTimeline.AIM);
        level.sendParticles(DUST_CYAN, c.x, c.y, c.z, 26, 0.60D, 0.55D, 0.60D, 0.08D);
        level.sendParticles(DUST_WHITE_BLUE, c.x, c.y, c.z, 18, 0.52D, 0.50D, 0.52D, 0.07D);
        level.sendParticles(DUST_BLUE, c.x, c.y, c.z, 14, 0.62D, 0.55D, 0.62D, 0.08D);
        level.sendParticles(ParticleTypes.END_ROD, c.x, c.y, c.z, 12, 0.55D, 0.55D, 0.55D, 0.10D);
        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, c.x, c.y, c.z, 10, 0.50D, 0.50D, 0.50D, 0.14D);
        level.sendParticles(ParticleTypes.SWEEP_ATTACK, c.x, c.y, c.z, 2, 0.25D, 0.25D, 0.25D, 0.0D);
        spawnDustRing(level, c.x, c.z, c.y, 1.1D, 18, DUST_BLUE, DUST_CYAN);
    }

    private static void onImpact(Session s) {
        ServerLevel level = s.level;
        double x = s.impactX, y = s.impactY + 0.6D, z = s.impactZ;
        level.sendParticles(ParticleTypes.FLASH, x, y, z, 1, 0.0D, 0.0D, 0.0D, 0.0D);
        Vec3 impact = new Vec3(x, s.impactY, z);
        for (int i = 0; i < SlimeTimeline.LINE_COUNT; i++) {
            Vec3 star = impact.add(SlimeTimeline.starOffset(i, 1.15D));
            level.sendParticles(DUST_WHITE_BLUE, star.x, star.y + 0.4D, star.z, 1, 0.03D, 0.03D, 0.03D, 0.01D);
            level.sendParticles(DUST_CYAN, star.x, star.y + 0.4D, star.z, 1, 0.06D, 0.06D, 0.06D, 0.02D);
            if ((i & 1) == 0) {
                level.sendParticles(ParticleTypes.END_ROD, star.x, star.y + 0.4D, star.z, 1, 0.05D, 0.05D, 0.05D, 0.01D);
            }
        }
        level.sendParticles(DUST_BLUE, x, y, z, 36, 1.1D, 0.9D, 1.1D, 0.10D);
        level.sendParticles(DUST_CYAN, x, y, z, 26, 1.0D, 0.85D, 1.0D, 0.09D);
        level.sendParticles(ParticleTypes.FIREWORK, x, y, z, 20, 1.0D, 0.9D, 1.0D, 0.10D);
        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, x, y, z, 14, 0.9D, 0.8D, 0.9D, 0.14D);
        level.sendParticles(ParticleTypes.CRIT, x, y, z, 16, 0.9D, 0.8D, 0.9D, 0.18D);
        spawnDustRing(level, x, z, y, 1.8D, 22, DUST_BLUE, DUST_CYAN);
        spawnDustRing(level, x, z, y, 3.0D, 30, DUST_WHITE_BLUE, DUST_CYAN);
    }

    private static void onExplosion(Session s) {
        ServerLevel level = s.level;
        double x = s.impactX;
        double y = s.impactY + 0.8D;
        double z = s.impactZ;

        level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, x, y + 0.6D, z, 1, 0.0D, 0.0D, 0.0D, 0.0D);
        level.sendParticles(ParticleTypes.FLASH, x, y + 0.6D, z, 1, 0.0D, 0.0D, 0.0D, 0.0D);
        level.sendParticles(ParticleTypes.EXPLOSION, x, y + 0.6D, z, 10, 2.6D, 0.9D, 2.6D, 0.02D);
        level.sendParticles(DUST_BLUE, x, y + 1.0D, z, 90, 3.6D, 3.2D, 3.6D, 0.26D);
        level.sendParticles(DUST_CYAN, x, y + 1.2D, z, 64, 3.2D, 3.0D, 3.2D, 0.24D);
        level.sendParticles(DUST_WHITE_BLUE, x, y + 1.4D, z, 40, 2.6D, 2.6D, 2.6D, 0.20D);
        level.sendParticles(ParticleTypes.END_ROD, x, y + 2.0D, z, 30, 3.0D, 3.8D, 3.0D, 0.16D);
        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, x, y + 1.8D, z, 26, 3.2D, 3.4D, 3.2D, 0.28D);
        level.sendParticles(ParticleTypes.FIREWORK, x, y + 2.2D, z, 24, 3.4D, 3.4D, 3.4D, 0.18D);
        level.sendParticles(ParticleTypes.CLOUD, x, y + 0.4D, z, 36, 5.2D, 0.8D, 5.2D, 0.14D);
        level.sendParticles(ParticleTypes.LARGE_SMOKE, x, y + 1.8D, z, 30, 4.2D, 3.0D, 4.2D, 0.06D);
        level.sendParticles(ParticleTypes.ASH, x, y + 3.0D, z, 70, 9.0D, 5.0D, 9.0D, 0.10D);
        level.sendParticles(ParticleTypes.WHITE_ASH, x, y + 3.5D, z, 70, 10.0D, 6.0D, 10.0D, 0.12D);
        level.sendParticles(ParticleTypes.LAVA, x, y + 0.4D, z, 14, 2.0D, 1.0D, 2.0D, 0.3D);
        spawnDustRing(level, x, z, y + 0.4D, 6.0D, 40, DUST_BLUE, DUST_CYAN);
        spawnDustRing(level, x, z, y + 0.4D, 11.0D, 52, DUST_WHITE_BLUE, DUST_ASH);
        spawnDustRing(level, x, z, y + 0.4D, 18.0D, 64, DUST_ASH, DUST_BLUE);

        applyBlast(s);
    }

    private static void applyBlast(Session s) {
        ServerLevel level = s.level;
        double cx = s.impactX;
        double cy = s.impactY + 0.8D;
        double cz = s.impactZ;
        AABB box = new AABB(
                cx - BLAST_RADIUS, cy - CRATER_DEPTH - 6.0D, cz - BLAST_RADIUS,
                cx + BLAST_RADIUS, cy + 30.0D, cz + BLAST_RADIUS
        );
        List<LivingEntity> hits = level.getEntitiesOfClass(LivingEntity.class, box);
        if (hits.isEmpty()) {
            return;
        }
        Holder<DamageType> magicType = level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE)
                .getHolderOrThrow(DamageTypes.MAGIC);
        DamageSource source = new DamageSource(magicType, s.attacker, s.attacker);

        for (LivingEntity entity : hits) {
            if (entity == s.attacker) {
                continue;
            }
            if (!entity.isAlive() || entity.isRemoved() || entity.level() != level) {
                continue;
            }
            if (entity instanceof Player player && (player.isCreative() || player.isSpectator())) {
                continue;
            }
            if (entity.isSpectator() || entity.isInvulnerable()) {
                continue;
            }
            Vec3 center = entity.position().add(0.0D, entity.getBbHeight() * 0.5D, 0.0D);
            double dist = Math.sqrt(center.distanceToSqr(cx, cy, cz));
            if (dist > BLAST_RADIUS) {
                continue;
            }
            double falloff = 1.0D - dist / BLAST_RADIUS;
            float damage = (float) Math.max(3.0D, BLAST_MAX_DAMAGE * (0.32D + 0.68D * falloff));
            entity.invulnerableTime = 0;
            entity.hurt(source, damage);

            double px = entity.getX() - cx;
            double pz = entity.getZ() - cz;
            double plen = Math.sqrt(px * px + pz * pz);
            if (plen < 1.0E-3D) {
                double ang = level.random.nextDouble() * Math.PI * 2.0D;
                px = Math.cos(ang);
                pz = Math.sin(ang);
            } else {
                px /= plen;
                pz /= plen;
            }
            double strength = 1.2D + 1.9D * falloff;
            entity.push(px * strength, 0.45D + 0.45D * falloff, pz * strength);
            entity.hurtMarked = true;
            if (entity.isAlive()) {
                entity.setSecondsOnFire(6);
            }
        }
    }

    // ------------------------------------------------------------------ continuous emitters

    private static void runContinuousFx(Session s, int t) {
        ServerLevel level = s.level;
        if (t >= SlimeTimeline.ORB_START && t < SlimeTimeline.BURST) {
            Vec3 c = energyAt(s, t);
            level.sendParticles(DUST_BLUE, c.x, c.y, c.z, 1, 0.10D, 0.10D, 0.10D, 0.02D);
            if ((t & 1) == 0) {
                level.sendParticles(DUST_CYAN, c.x, c.y, c.z, 1, 0.12D, 0.12D, 0.12D, 0.02D);
            }
        } else if (t >= SlimeTimeline.BURST && t < SlimeTimeline.LOWER_START) {
            Vec3 c = energyAt(s, t);
            double r = SlimeTimeline.orbRadius(t);
            if ((t & 1) == 0) {
                level.sendParticles(DUST_CYAN, c.x, c.y, c.z, 2, r * 0.9D, r * 0.9D, r * 0.9D, 0.04D);
                level.sendParticles(DUST_BLUE, c.x, c.y, c.z, 2, r * 1.05D, r * 1.05D, r * 1.05D, 0.04D);
            }
            if ((t % 6) == 0) {
                level.sendParticles(ParticleTypes.END_ROD, c.x, c.y, c.z, 2, r * 0.8D, r * 0.8D, r * 0.8D, 0.05D);
            }
        } else if (t >= SlimeTimeline.LOWER_START && t < SlimeTimeline.AIM) {
            Vec3 c = energyAt(s, t);
            level.sendParticles(DUST_CYAN, c.x, c.y, c.z, 1, 0.35D, 0.30D, 0.35D, 0.04D);
            if ((t & 1) == 0) {
                level.sendParticles(DUST_BLUE, c.x, c.y, c.z, 1, 0.35D, 0.30D, 0.35D, 0.04D);
            }
        } else if (t >= SlimeTimeline.AIM && t < SlimeTimeline.IMPACT) {
            Vec3 origin = SlimeTimeline.energyCenterAtLaunch(s.attackerX, s.attackerY, s.attackerZ,
                    s.impactX, s.impactY, s.impactZ);
            Vec3 impact = new Vec3(s.impactX, s.impactY + 0.6D, s.impactZ);
            // Overflowing energy around the hands.
            level.sendParticles(DUST_CYAN, origin.x, origin.y, origin.z, 2, 0.35D, 0.35D, 0.35D, 0.05D);
            level.sendParticles(DUST_WHITE_BLUE, origin.x, origin.y, origin.z, 1, 0.30D, 0.30D, 0.30D, 0.05D);
            // Bright heads of the flying blue energy lines.
            for (int k = 0; k < 4; k++) {
                int i = (t * 7 + k * 5) % SlimeTimeline.LINE_COUNT;
                int start = SlimeTimeline.AIM + (i % 3);
                int arrive = SlimeTimeline.IMPACT - 3 + (i % 4);
                if (t < start || t >= arrive) {
                    continue;
                }
                double u = Mth.clamp((t - start + 0.5D) / (arrive - start), 0.0D, 1.0D);
                Vec3 p = SlimeTimeline.linePoint(origin, impact, i, u);
                level.sendParticles(DUST_CYAN, p.x, p.y, p.z, 1, 0.04D, 0.04D, 0.04D, 0.01D);
                if ((k & 1) == 0) {
                    level.sendParticles(DUST_WHITE_BLUE, p.x, p.y, p.z, 1, 0.04D, 0.04D, 0.04D, 0.01D);
                }
            }
        } else if (t >= SlimeTimeline.IMPACT && t < SlimeTimeline.EXPLOSION) {
            if ((t & 1) == 0) {
                Vec3 impact = new Vec3(s.impactX, s.impactY + 0.6D, s.impactZ);
                for (int k = 0; k < 5; k++) {
                    int i = (t * 3 + k * 7) % SlimeTimeline.LINE_COUNT;
                    Vec3 star = impact.add(SlimeTimeline.starOffset(i, 1.1D));
                    level.sendParticles(k % 2 == 0 ? DUST_CYAN : DUST_WHITE_BLUE,
                            star.x, star.y, star.z, 1, 0.05D, 0.05D, 0.05D, 0.02D);
                }
                level.sendParticles(DUST_BLUE, impact.x, impact.y, impact.z, 2, 0.8D, 0.7D, 0.8D, 0.06D);
            }
        } else if (t >= SlimeTimeline.EXPLOSION && t <= SlimeTimeline.END + 4) {
            if ((t & 1) == 0) {
                int age = t - SlimeTimeline.EXPLOSION;
                double spread = 6.0D + Math.min(14.0D, age * 0.35D);
                double x = s.impactX + (level.random.nextDouble() * 2.0D - 1.0D) * spread;
                double z = s.impactZ + (level.random.nextDouble() * 2.0D - 1.0D) * spread;
                double y = s.impactY + level.random.nextDouble() * 20.0D;
                level.sendParticles(ParticleTypes.WHITE_ASH, x, y + 3.0D, z, 2, 1.2D, 0.8D, 1.2D, 0.03D);
                level.sendParticles(ParticleTypes.ASH, x, y + 2.0D, z, 1, 1.0D, 0.7D, 1.0D, 0.03D);
                if ((t % 6) == 0) {
                    level.sendParticles(ParticleTypes.LARGE_SMOKE, s.impactX + (level.random.nextDouble() - 0.5D) * 6.0D,
                            s.impactY + 4.0D + level.random.nextDouble() * 10.0D,
                            s.impactZ + (level.random.nextDouble() - 0.5D) * 6.0D,
                            1, 1.8D, 1.2D, 1.8D, 0.02D);
                }
                if (age < 44 && (t & 3) == 0) {
                    level.sendParticles(DUST_CYAN, s.impactX, s.impactY + 2.0D + level.random.nextDouble() * 6.0D,
                            s.impactZ, 2, spread * 0.6D, 2.2D, spread * 0.6D, 0.05D);
                }
            }
        }
    }

    // ------------------------------------------------------------------ 2:18 crater + mountain of ash

    private static void runAftermath(Session s, int t) {
        if (t >= SlimeTimeline.EXPLOSION && t < SlimeTimeline.EXPLOSION + CARVE_STEPS) {
            carveCraterSlice(s, t - SlimeTimeline.EXPLOSION);
        }
        if (t >= MOUNTAIN_START) {
            stepMountain(s, t);
        }
    }

    /**
     * Excavates one radial slice of the giant crater bowl (final radius 22, depth 20). Called
     * once per tick for {@value #CARVE_STEPS} ticks so the hole expands progressively.
     */
    private static void carveCraterSlice(Session s, int step) {
        ServerLevel level = s.level;
        double cx = s.impactX;
        double surf = s.impactY;
        double cz = s.impactZ;
        double rOut = CRATER_RADIUS * Math.sqrt((step + 1.0D) / CARVE_STEPS);
        double rIn = CRATER_RADIUS * Math.sqrt(step / (double) CARVE_STEPS);
        double rOutSq = rOut * rOut;
        double rInSq = rIn * rIn;
        double fullSq = (double) CRATER_RADIUS * CRATER_RADIUS;

        int minX = Mth.floor(cx - rOut);
        int maxX = Mth.floor(cx + rOut);
        int minZ = Mth.floor(cz - rOut);
        int maxZ = Mth.floor(cz + rOut);
        int minBuild = level.getMinBuildHeight();
        int maxBuild = level.getMaxBuildHeight();
        int topCap = Mth.floor(surf + CARVE_TOP_ABOVE_SURFACE);
        int broken = 0;

        for (int bx = minX; bx <= maxX; bx++) {
            for (int bz = minZ; bz <= maxZ; bz++) {
                double dx = bx + 0.5D - cx;
                double dz = bz + 0.5D - cz;
                double dSq = dx * dx + dz * dz;
                if (dSq > rOutSq || dSq < rInSq) {
                    continue;
                }
                if (isNearAttacker(s, bx, bz)) {
                    // Keep the pinned attacker's footing intact instead of opening a pit under them.
                    continue;
                }
                double profile = Math.sqrt(Math.max(0.0D, 1.0D - dSq / fullSq));
                int floorBy = Mth.floor(surf - CRATER_DEPTH * profile - 0.5D);
                int groundTop = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz) - 1;
                int topY = Math.max(Mth.floor(surf + 0.8D), Math.min(topCap, groundTop));
                topY = Math.min(maxBuild - 1, topY);
                for (int by = Math.max(minBuild, floorBy); by <= topY; by++) {
                    BlockPos pos = new BlockPos(bx, by, bz);
                    BlockState state = level.getBlockState(pos);
                    if (!canSmash(level, pos, state)) {
                        continue;
                    }
                    level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
                    if ((broken % 11) == 0) {
                        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, state),
                                bx + 0.5D, by + 0.5D, bz + 0.5D, 2, 0.4D, 0.4D, 0.4D, 0.16D);
                    }
                    broken++;
                }
            }
        }
    }

    private static void stepMountain(Session s, int t) {
        int target;
        if (t >= MOUNTAIN_END) {
            target = s.mountainTotalLevels;
        } else {
            double progress = (t - MOUNTAIN_START + 1.0D) / (MOUNTAIN_END - MOUNTAIN_START);
            target = (int) Math.ceil(Mth.clamp(progress, 0.0D, 1.0D) * s.mountainTotalLevels);
        }
        while (s.levelsDone < target) {
            placeMountainLayer(s, s.mountainMinY + s.levelsDone);
            s.levelsDone++;
        }
    }

    /** Places one horizontal layer of the cone-shaped mountain of ash inside/above the crater. */
    private static void placeMountainLayer(Session s, int by) {
        ServerLevel level = s.level;
        double cx = s.impactX;
        double surf = s.impactY;
        double cz = s.impactZ;
        double fullSq = (double) CRATER_RADIUS * CRATER_RADIUS;
        int radius = Mth.ceil(CONE_RADIUS) + 2;
        int cxFloor = Mth.floor(cx);
        int czFloor = Mth.floor(cz);

        for (int dx = -radius; dx <= radius; dx++) {
            int bx = cxFloor + dx;
            for (int dz = -radius; dz <= radius; dz++) {
                int bz = czFloor + dz;
                double ox = bx + 0.5D - cx;
                double oz = bz + 0.5D - cz;
                double d = Math.sqrt(ox * ox + oz * oz);
                if (d > CONE_RADIUS) {
                    continue;
                }
                if (isNearAttacker(s, bx, bz)) {
                    // Never bury the pinned attacker in the rising ash mountain.
                    continue;
                }
                double ang = Math.atan2(oz, ox);
                double coneTop = surf + CONE_PEAK - (d / CONE_RADIUS) * CONE_SLOPE;
                double jag = (1.5D * Math.sin(ang * 5.0D + 0.7D)
                        + 1.0D * Math.sin(ang * 11.0D + bx * 0.37D)
                        + 0.7D * Math.sin(d * 0.9D + ang * 3.0D)) * (1.0D - 0.55D * d / CONE_RADIUS);
                coneTop += jag;
                if (by > Math.floor(coneTop)) {
                    continue;
                }
                double dSq = d * d;
                double profile = dSq < fullSq ? Math.sqrt(Math.max(0.0D, 1.0D - dSq / fullSq)) : 0.0D;
                double craterFloor = surf - CRATER_DEPTH * profile;
                if (by <= Math.floor(craterFloor)) {
                    continue;
                }
                BlockPos pos = new BlockPos(bx, by, bz);
                BlockState existing = level.getBlockState(pos);
                if (!existing.isAir() && existing.getFluidState().isEmpty()
                        && !existing.getCollisionShape(level, pos).isEmpty()) {
                    continue;
                }
                if (blockIntersectsPlayer(level, bx, by, bz)) {
                    // Do not encase the target or any nearby player in ash blocks.
                    continue;
                }
                level.setBlock(pos, ashState(bx, by, bz), 3);
            }
        }
    }

    private static BlockState ashState(int bx, int by, int bz) {
        int h = (bx * 73856093) ^ (by * 19349663) ^ (bz * 83492791);
        int k = Math.floorMod(h, 100);
        if (k < 34) {
            return Blocks.GRAY_CONCRETE.defaultBlockState();
        }
        if (k < 54) {
            return Blocks.LIGHT_GRAY_CONCRETE.defaultBlockState();
        }
        if (k < 64) {
            return Blocks.BLACK_CONCRETE.defaultBlockState();
        }
        if (k < 74) {
            return Blocks.TUFF.defaultBlockState();
        }
        if (k < 84) {
            return Blocks.BASALT.defaultBlockState();
        }
        if (k < 90) {
            return Blocks.GRAVEL.defaultBlockState();
        }
        if (k < 95) {
            return Blocks.COBBLED_DEEPSLATE.defaultBlockState();
        }
        return Blocks.ANDESITE.defaultBlockState();
    }

    private static boolean isNearAttacker(Session s, int bx, int bz) {
        double dx = bx + 0.5D - s.attackerX;
        double dz = bz + 0.5D - s.attackerZ;
        return dx * dx + dz * dz < ATTACKER_SAFE_RADIUS * ATTACKER_SAFE_RADIUS;
    }

    private static boolean blockIntersectsPlayer(ServerLevel level, int bx, int by, int bz) {
        AABB block = new AABB(bx, by, bz, bx + 1.0D, by + 1.0D, bz + 1.0D);
        for (ServerPlayer player : level.players()) {
            if (player.isSpectator() || player.isRemoved()) {
                continue;
            }
            if (player.getBoundingBox().inflate(0.35D).intersects(block)) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ world helpers

    /** Scans down from the block at/just below {@code nearY} (callers pass feet Y + 1). */
    private static double findFloorY(ServerLevel level, double x, double nearY, double z, double searchDown) {
        int bx = Mth.floor(x);
        int bz = Mth.floor(z);
        int start = Mth.floor(nearY - 1.0D);
        int min = Math.max(level.getMinBuildHeight() + 1, Mth.floor(nearY - searchDown));
        for (int by = start; by >= min; by--) {
            BlockPos pos = new BlockPos(bx, by, bz);
            BlockState state = level.getBlockState(pos);
            if (!state.isAir() && state.getFluidState().isEmpty()) {
                return by + state.getCollisionShape(level, pos).max(Direction.Axis.Y);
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

package com.mrdim.slapmod.common;

import net.minecraft.world.phys.Vec3;

/**
 * Shared timeline for the charged "Excalibur Alter" slap.
 *
 * <p>All tick values are relative to the moment the cinematic starts, which is also the moment the
 * trimmed soundtrack begins at the 1:15 mark of the original audio:
 * <ul>
 *     <li>t=0 (1:15) - target turns its butt toward the attacker, audio starts, attacker winds up;</li>
 *     <li>t=60 (1:18) - weak purple-red aura around the wrist/hand;</li>
 *     <li>t=100 (1:20) - animated burst, aura becomes much brighter;</li>
 *     <li>t=140 (1:22) - swing from the windup pose toward the butt;</li>
 *     <li>t=180 (1:24) - hand contacts the butt, aura erupts, slow-motion, target does not fly yet;</li>
 *     <li>t=240 (1:27) - target starts flying, slow-motion ends by ~1:28-1:29, breaks blocks, fire trail;</li>
 *     <li>t=440 (1:37) - target lands/stops, landing explosion;</li>
 *     <li>t=480 (1:39) - huge red-purple neon sky beam strikes down until t=700 (1:50);</li>
 *     <li>t=700..780 (1:50..end) - residual wind / destruction visuals, then cleanup.</li>
 * </ul>
 * Server and client both compute positions from this class so the synchronized FX line up.
 */
public final class ExcaliburTimeline {
    /** Hold the slap key this long after the 0.5 s pre-hold delay to fire the cinematic. */
    public static final int HOLD_TICKS = 50; // 2.5 s of charging (3.0 s total with the delay below)
    /** Slap key must stay down this long before the hold starts charging; shorter presses are classic slaps. */
    public static final int HOLD_DELAY_TICKS = 10; // 0.5 s
    public static final int AURA_START = 60;   // 1:18
    public static final int BURST = 100;       // 1:20
    public static final int SWING_START = 140; // 1:22
    public static final int CONTACT = 180;     // 1:24
    public static final int LAUNCH = 240;      // 1:27
    public static final int FULL_SPEED = 280;  // 1:28
    public static final int LAND = 440;        // 1:37
    public static final int BEAM_START = 480;  // 1:39
    public static final int BEAM_END = 700;    // 1:50
    public static final int END = 780;         // end of the trimmed track
    public static final int FIRST_PERSON_END = 300;
    public static final int COOLDOWN_AFTER = 20;

    /** Horizontal flight distance of the launched target in blocks. */
    public static final double FLIGHT_DISTANCE = 96.0D;
    /** Mid-flight vertical arc in blocks. */
    public static final double FLIGHT_ARC = 2.4D;
    public static final double BUTT_HEIGHT_FACTOR = 0.42D;
    public static final double BUTT_RADIUS_FACTOR = 0.45D;

    public static double buttRadius(float bbWidth) {
        return Math.max(0.25D, bbWidth * BUTT_RADIUS_FACTOR);
    }

    public static Vec3 buttPoint(double x, double y, double z, double dirX, double dirZ,
                                 double buttRadius, double bbHeight) {
        // dir points from attacker toward target; the target faces away from the attacker, so its rear
        // surface is shifted back toward the attacker.
        return new Vec3(x - dirX * buttRadius, y + bbHeight * BUTT_HEIGHT_FACTOR, z - dirZ * buttRadius);
    }

    /** Slow-start / high-speed / soft-landing flight progress in [0, 1] (smootherstep). */
    public static double flightProgress(double t) {
        if (t <= LAUNCH) {
            return 0.0D;
        }
        if (t >= LAND) {
            return 1.0D;
        }
        double u = (t - LAUNCH) / (double) (LAND - LAUNCH);
        return u * u * u * (u * (u * 6.0D - 15.0D) + 10.0D);
    }

    /** Target feet position along the flight path at time {@code t}. */
    public static Vec3 flightPos(double anchorX, double anchorY, double anchorZ,
                                 double landingX, double landingY, double landingZ, double t) {
        double f = flightProgress(t);
        double x = anchorX + (landingX - anchorX) * f;
        double z = anchorZ + (landingZ - anchorZ) * f;
        double y = anchorY + (landingY - anchorY) * f + FLIGHT_ARC * Math.sin(Math.PI * f);
        return new Vec3(x, y, z);
    }

    private ExcaliburTimeline() {}
}

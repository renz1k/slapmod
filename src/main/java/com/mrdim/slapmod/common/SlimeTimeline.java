package com.mrdim.slapmod.common;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * Shared timeline and geometry for the charged "That Time I Got Reincarnated As A Slime" slap.
 *
 * <p>All tick values are relative to the moment the cinematic starts, which is also the start of
 * the 2:07 mark of the soundtrack (trimmed 2:07-2:23 = 16 s = 320 ticks):
 * <ul>
 *     <li>t=0   (2:07) - audio starts;</li>
 *     <li>t=20  (2:08) - both hands are raised in front of the face, not clasped;</li>
 *     <li>t=40  (2:09) - a small blue orb appears between the hands, thin lines radiate;</li>
 *     <li>t=60  (2:10) - the orb sharply grows into a huge blue glow with four flash tails;</li>
 *     <li>t=140 (2:14) - the hands begin lowering toward the enemy/aimed point;</li>
 *     <li>t=160 (2:15) - hands are aimed with overflowing energy, 20 blue lines launch;</li>
 *     <li>t=200 (2:17) - every line reaches the target; bright blue stars appear on contact;</li>
 *     <li>t=220 (2:18) - colossal explosion and mountain of ash;</li>
 *     <li>t=320 (2:23) - the soundtrack ends.</li>
 * </ul>
 */
public final class SlimeTimeline {
    /** Charge time after the 0.5 s pre-hold delay (same as the first variant; see ExcaliburTimeline.HOLD_DELAY_TICKS). */
    public static final int HOLD_TICKS = 50;
    public static final int RAISE = 20;       // 2:08
    public static final int ORB_START = 40;   // 2:09
    public static final int BURST = 60;       // 2:10
    public static final int LOWER_START = 140;// 2:14
    public static final int AIM = 160;        // 2:15
    public static final int IMPACT = 200;     // 2:17
    public static final int EXPLOSION = 220;  // 2:18
    public static final int END = 320;        // 2:23 (soundtrack ends)
    public static final int FIRST_PERSON_END = 300;
    public static final int COOLDOWN_AFTER = 20;
    public static final int TICKET_RADIUS = 5;

    /** Maximum casting distance in blocks (entity or aimed location). */
    public static final double CAST_RANGE = 100.0D;
    /** Number of energy lines launched at 2:15 (requirement: at least 16). */
    public static final int LINE_COUNT = 20;
    public static final double EYE_HEIGHT = 1.62D;
    /**
     * Minimum horizontal eye-to-impact distance for recomputing yaw/facing. Below this the
     * target is almost straight above/below the attacker and atan2(dz, dx) is numerically
     * unstable (it would snap the camera to an arbitrary/backwards yaw), so current yaw is kept.
     */
    public static final double MIN_YAW_HORIZONTAL = 0.35D;

    public static double orbRadius(double t) {
        if (t < ORB_START || t >= EXPLOSION) {
            return 0.0D;
        }
        if (t < BURST) {
            return 0.05D + 0.16D * smooth((t - ORB_START) / (double) (BURST - ORB_START));
        }
        if (t < LOWER_START) {
            double grow = easeOutCubic(Math.min(1.0D, (t - BURST) / 16.0D));
            double pulse = 0.06D * Math.sin(t * 0.42D) * grow;
            return 0.21D + 1.14D * grow + pulse;
        }
        if (t < AIM) {
            double u = smooth((t - LOWER_START) / (double) (AIM - LOWER_START));
            return Mth.lerp(u, 1.35D, 0.62D) + 0.05D * Math.sin(t * 0.7D);
        }
        double pulse = 0.075D * Math.sin(t * 0.55D) + 0.035D * Math.sin(t * 1.3D + 1.1D);
        return 0.62D + pulse + 0.06D * smooth((t - IMPACT) / (double) (EXPLOSION - IMPACT));
    }

    public static double raiseAmount(double t) {
        return smooth(t / (double) RAISE);
    }

    public static double lowerAmount(double t) {
        return smooth((t - LOWER_START) / (double) (AIM - LOWER_START));
    }

    public static double growAmount(double t) {
        return easeOutCubic(Mth.clamp((t - BURST) / 16.0D, 0.0D, 1.0D));
    }

    /** Normalized eye-to-impact direction. */
    public static Vec3 aimDir(double ax, double ay, double az, double ix, double iy, double iz) {
        Vec3 eye = new Vec3(ax, ay + EYE_HEIGHT, az);
        Vec3 d = new Vec3(ix - eye.x, iy - eye.y, iz - eye.z);
        if (d.lengthSqr() < 1.0E-6D) {
            return new Vec3(0.0D, 0.0D, 1.0D);
        }
        return d.normalize();
    }

    /** Horizontal normalized attack direction used by the server and third-person effects. */
    public static double[] horizontalDir(double ax, double az, double ix, double iz) {
        double dx = ix - ax;
        double dz = iz - az;
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len < 1.0E-3D) {
            return new double[]{0.0D, 1.0D};
        }
        return new double[]{dx / len, dz / len};
    }

    /** World-space center of the blue orb / overflowing hand energy at session time {@code t}. */
    public static Vec3 energyCenter(double ax, double ay, double az,
                                    double ix, double iy, double iz, double t) {
        Vec3 eye = new Vec3(ax, ay + EYE_HEIGHT, az);
        Vec3 aim = aimDir(ax, ay, az, ix, iy, iz);
        double grow = growAmount(t);
        double lower = lowerAmount(t);
        double wantedForward = 1.55D + 0.55D * grow;
        wantedForward = Mth.lerp(lower, wantedForward, 1.75D);
        // Keep the orb strictly between the eye and the impact point. For close or steeply
        // downward aims (e.g. a block at the attacker's feet) the full forward offset would
        // pass through the target point and bury the orb inside the ground, hiding it behind
        // the depth test while the first-person hands keep rendering.
        double eyeDist = Math.sqrt((ix - eye.x) * (ix - eye.x)
                + (iy - eye.y) * (iy - eye.y) + (iz - eye.z) * (iz - eye.z));
        double forward = Math.min(wantedForward, Math.max(0.40D, eyeDist * 0.60D));
        double upScale = wantedForward > 1.0E-4D ? forward / wantedForward : 1.0D;
        double up = Mth.lerp(lower, 0.52D, 0.02D) * upScale;
        // Slight push forward at the burst so the huge sphere never swallows the camera.
        double tremble = 0.025D * Math.sin(t * 0.31D) * (0.3D + 0.7D * lower);
        return eye.add(aim.scale(forward + tremble)).add(0.0D, up, 0.0D);
    }

    public static Vec3 energyCenterAtLaunch(double ax, double ay, double az,
                                            double ix, double iy, double iz) {
        return energyCenter(ax, ay, az, ix, iy, iz, AIM);
    }

    /**
     * Point on energy line {@code index} at normalized flight progress {@code u} in [0, 1].
     * All lines start at the overflowing hand energy and converge on the impact point; each one
     * follows a different curved/jagged trajectory.
     */
    public static Vec3 linePoint(Vec3 origin, Vec3 impact, int index, double u) {
        u = Mth.clamp(u, 0.0D, 1.0D);
        Vec3 start = origin;
        Vec3 delta = impact.subtract(start);
        double length = delta.length();
        if (length < 1.0E-4D) {
            return impact;
        }
        Vec3 fwd = delta.scale(1.0D / length);
        Vec3 ref = Math.abs(fwd.y) > 0.92D ? new Vec3(1.0D, 0.0D, 0.0D) : new Vec3(0.0D, 1.0D, 0.0D);
        Vec3 side = fwd.cross(ref);
        if (side.lengthSqr() < 1.0E-6D) {
            side = new Vec3(1.0D, 0.0D, 0.0D);
        } else {
            side = side.normalize();
        }
        Vec3 up = side.cross(fwd).normalize();

        double theta = index * 2.399963229728653D + 0.37D * Math.sin(index * 1.7D);
        double amp = 2.6D + ((index * 37) % 11) * 0.82D;
        double wave = Math.sin(Math.PI * u);
        double swirl = Math.cos(theta) * wave;
        double tilt = Math.sin(theta) * wave;
        double sCurve = 1.35D * Math.sin(Math.PI * 2.0D * u + index * 0.9D) * wave;
        // Jagged lightning tremor, zero at both ends so every line converges exactly on target.
        double jag = 0.28D * Math.sin(u * 31.0D + index * 2.1D) * wave;
        double jag2 = 0.22D * Math.cos(u * 27.0D + index * 1.3D) * wave;
        double lift = 0.55D * ((index % 5) - 2) * wave;

        Vec3 offset = side.scale(amp * swirl + sCurve + jag)
                .add(up.scale(amp * tilt + lift + jag2));
        return start.add(delta.scale(u)).add(offset);
    }

    /** Deterministic small offset around the impact where line {@code index}'s blue star lands. */
    public static Vec3 starOffset(int index, double scale) {
        double a = index * 2.399963229728653D;
        double r = (0.35D + ((index * 13) % 7) * 0.24D) * scale;
        double y = (((index * 7) % 5) - 2.0D) * 0.32D * scale;
        return new Vec3(Math.cos(a) * r, y, Math.sin(a) * r);
    }

    public static double smooth(double x) {
        x = Mth.clamp(x, 0.0D, 1.0D);
        return x * x * (3.0D - 2.0D * x);
    }

    public static double easeOutCubic(double x) {
        double inv = 1.0D - Mth.clamp(x, 0.0D, 1.0D);
        return 1.0D - inv * inv * inv;
    }

    private SlimeTimeline() {}
}

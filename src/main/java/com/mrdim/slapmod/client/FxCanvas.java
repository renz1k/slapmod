package com.mrdim.slapmod.client;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/** Immediate-mode additive billboard/ribbon canvas shared by the procedural cinematic renderers. */
final class FxCanvas {
    final Matrix4f matrix;
    final double camX, camY, camZ;
    final Vec3 right;
    final Vec3 up;
    private BufferBuilder buffer;
    private boolean drawing;

    FxCanvas(Matrix4f matrix, Vec3 camPos, Vec3 right, Vec3 up) {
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

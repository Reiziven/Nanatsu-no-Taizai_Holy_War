package com.nanatsu.nntz.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.nanatsu.nntz.NntzHolyArk;
import com.nanatsu.nntz.NntzMod;
import com.nanatsu.nntz.NntzSkills;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;

/**
 * Draws the shape skills of {@link NntzSkills} (Black Hole, Sword Rain, Judgment Pillar) as real translucent models, like the Dark Sphere:
 * no particles, so they cost almost nothing and can be seen from every side. Everything is drawn around the effect entity's position.
 */
public final class NntzShapeRenderer {
    private NntzShapeRenderer() {}

    private static ResourceLocation tex(String name) {
        return ResourceLocation.fromNamespaceAndPath(NntzMod.MODID, "textures/entity/" + name + ".png");
    }

    private static final ResourceLocation BLACK_HOLE = tex("black_hole");
    private static final ResourceLocation SWORD_RAIN = tex("sword_rain");
    private static final ResourceLocation PILLAR = tex("judgment_pillar");
    private static final ResourceLocation HELLBLAZE = tex("hellblaze_wave");
    private static final ResourceLocation HOLY_ARK = tex("holy_ark");
    private static final ResourceLocation HOLY_RING = tex("holy_ark_ring");

    public static boolean handles(String entityName) {
        return entityName.equals("black_hole") || entityName.equals("sword_rain") || entityName.equals("judgment_pillar") || entityName.equals("holy_ark") || entityName.equals("hellblaze_wave");
    }

    public static void draw(String name, int tickCount, float partialTick, PoseStack ps, MultiBufferSource buf, int seed) {
        draw(name, tickCount, partialTick, ps, buf, seed, 0.0f);
    }

    /** {@code barrierRadius} > 0 draws the Holy Ark sphere as a Holy Barrier of that radius (stays up, no fade-out). */
    public static void draw(String name, int tickCount, float partialTick, PoseStack ps, MultiBufferSource buf, int seed, float barrierRadius) {
        float t = tickCount + partialTick;
        switch (name) {
            case "black_hole" -> blackHole(t, ps, buf);
            case "sword_rain" -> swordRain(t, ps, buf, seed);
            case "judgment_pillar" -> pillar(t, ps, buf);
            case "holy_ark" -> holyArk(t, ps, buf, barrierRadius);
            case "hellblaze_wave" -> hellblaze(t, ps, buf, seed);
            default -> { }
        }
    }

    private static float clamp01(float v) {
        return v < 0.0f ? 0.0f : Math.min(v, 1.0f);
    }

    private static float smooth(float v) {
        v = clamp01(v);
        return v * v * (3.0f - 2.0f * v);
    }

    // ------------------------------------------------------------------ Black Hole
    private static void blackHole(float t, PoseStack ps, MultiBufferSource buf) {
        VertexConsumer vc = buf.getBuffer(RenderType.entityTranslucent(BLACK_HOLE));
        float grow = smooth(t / 15.0f);
        float end = clamp01((t - (NntzSkills.BH_DURATION - 10)) / 10.0f); // swells right before it explodes
        float core = NntzSkills.BH_CORE * grow * (1.0f + 0.6f * end);
        if (core < 0.05f) return;
        ps.pushPose();
        sphere(vc, ps.last(), core, 255, t * 0.01f);
        sphere(vc, ps.last(), core * 1.7f, 80, -t * 0.006f);
        ps.mulPose(Axis.XP.rotationDegrees(16.0f));
        ps.mulPose(Axis.YP.rotationDegrees(t * 10.0f));
        float in = core * 1.15f;
        disc(vc, ps.last(), 0.0f, in, in + 6.0f * grow, 48, 220, 3.0f);
        ps.mulPose(Axis.YP.rotationDegrees(-t * 22.0f));
        disc(vc, ps.last(), 0.05f, in * 1.1f, in + 3.0f * grow, 48, 200, 2.0f);
        ps.popPose();
    }

    // ------------------------------------------------------------------ Sword Rain
    private static void swordRain(float t, PoseStack ps, MultiBufferSource buf, int seed) {
        VertexConsumer vc = buf.getBuffer(RenderType.entityTranslucent(SWORD_RAIN));
        float radius = (float) NntzSkills.SR_RADIUS;
        float sig = clamp01(t / 10.0f) * (1.0f - clamp01((t - (NntzSkills.SR_TOTAL - 20)) / 20.0f));
        if (sig > 0.0f) {
            ps.pushPose();
            ps.mulPose(Axis.YP.rotationDegrees(t * 1.5f));
            disc(vc, ps.last(), 0.05f, 0.0f, radius, 48, (int) (110 * sig), 4.0f);
            disc(vc, ps.last(), 0.06f, radius - 0.6f, radius, 48, (int) (230 * sig), 12.0f);
            disc(vc, ps.last(), 0.06f, radius * 0.5f - 0.3f, radius * 0.5f, 40, (int) (200 * sig), 8.0f);
            ps.popPose();
        }
        for (int i = 0; i < NntzSkills.SR_COUNT; i++) {
            float start = i * NntzSkills.SR_INTERVAL;
            if (t < start) break;
            float fall = (t - start) / NntzSkills.SR_FALL;
            float y;
            int alpha = 255;
            if (fall < 1.0f) {
                y = NntzSkills.SR_HEIGHT * (1.0f - fall * fall); // speeds up as it falls
            } else {
                y = -0.3f;
                float stuck = t - start - NntzSkills.SR_FALL;
                if (stuck > NntzSkills.SR_STAY) continue;
                alpha = (int) (255 * (1.0f - clamp01((stuck - (NntzSkills.SR_STAY - 10)) / 10.0f)));
            }
            double[] o = NntzSkills.swordOffset(seed, i);
            sword(ps, vc, (float) o[0], y, (float) o[1], (float) o[2], alpha);
        }
    }

    /** A sword stuck point-down: tapered blade, cross-guard and grip. */
    private static void sword(PoseStack ps, VertexConsumer vc, float x, float y, float z, float yaw, int a) {
        ps.pushPose();
        ps.translate(x, y, z);
        ps.mulPose(Axis.YP.rotationDegrees(yaw));
        PoseStack.Pose pose = ps.last();
        float w = 0.22f, len = 2.4f;
        float[] tip = p(0, 0, 0, 0.5f, 0);
        float[] c0 = p(-w, len, -w, 0, 1), c1 = p(w, len, -w, 1, 1), c2 = p(w, len, w, 0, 1), c3 = p(-w, len, w, 1, 1);
        quad(vc, pose, a, tip, c1, c0, tip);
        quad(vc, pose, a, tip, c2, c1, tip);
        quad(vc, pose, a, tip, c3, c2, tip);
        quad(vc, pose, a, tip, c0, c3, tip);
        box(vc, pose, 0, len + 0.12f, 0, 0.5f, 0.07f, 0.1f, a);
        box(vc, pose, 0, len + 0.54f, 0, 0.06f, 0.35f, 0.06f, a);
        ps.popPose();
    }

    // ------------------------------------------------------------------ Judgment Pillar
    private static void pillar(float t, PoseStack ps, MultiBufferSource buf) {
        VertexConsumer vc = buf.getBuffer(RenderType.entityTranslucent(PILLAR));
        float radius = NntzSkills.JP_RADIUS;
        float h = NntzSkills.JP_HEIGHT;
        if (t < NntzSkills.JP_WARN) { // warning: a ring closes in on the spot and a thin ray of light appears
            float p = t / NntzSkills.JP_WARN;
            float out = radius * (1.0f + (1.0f - p) * 1.2f);
            ps.pushPose();
            ps.mulPose(Axis.YP.rotationDegrees(t * 4.0f));
            disc(vc, ps.last(), 0.06f, out - 0.5f, out, 48, (int) (230 * p), 12.0f);
            disc(vc, ps.last(), 0.05f, 0.0f, radius, 48, (int) (90 * p), 4.0f);
            ps.popPose();
            cylinder(vc, ps.last(), 0.25f, 0.25f, 0.0f, h, 12, (int) (130 * p), -t * 0.08f, 6.0f);
            return;
        }
        float s = t - NntzSkills.JP_WARN;
        if (s > NntzSkills.JP_STRIKE) return;
        float env = clamp01(s / 3.0f) * (1.0f - clamp01((s - (NntzSkills.JP_STRIKE - 8)) / 8.0f));
        if (env <= 0.0f) return;
        float r = radius * env;
        float scroll = -t * 0.08f;
        cylinder(vc, ps.last(), r * 1.4f, r * 1.4f, 0.0f, h, 28, (int) (70 * env), scroll * 0.5f, 6.0f);
        cylinder(vc, ps.last(), r, r, 0.0f, h, 28, (int) (200 * env), scroll, 8.0f);
        cylinder(vc, ps.last(), r * 0.45f, r * 0.45f, 0.0f, h, 20, (int) (255 * env), scroll * 1.6f, 8.0f);
        ps.pushPose();
        ps.mulPose(Axis.YP.rotationDegrees(t * 6.0f));
        disc(vc, ps.last(), 0.07f, 0.0f, radius * 1.6f * env, 40, (int) (200 * env), 4.0f);
        ps.popPose();
    }



    // ------------------------------------------------------------------ Hellblaze
    /**
     * Meliodas' Hellblaze: the black flames sweep out from the caster and then stay as a dome of fire: a scorched floor, a shell of
     * rising flames, a wall of fire and rows of flame tongues, until the ability ends.
     */
    private static void hellblaze(float t, PoseStack ps, MultiBufferSource buf, int seed) {
        VertexConsumer vc = buf.getBuffer(RenderType.entityTranslucent(HELLBLAZE));
        float r = NntzSkills.HW_START + (NntzSkills.HW_END - NntzSkills.HW_START) * smooth(t / NntzSkills.HW_EXPAND);
        float fade = 1.0f - clamp01((t - (NntzSkills.HW_DURATION - 20)) / 20.0f);
        float env = smooth(t / 6.0f) * fade;
        if (env <= 0.0f) return;
        int a = (int) (255 * env);
        PoseStack.Pose pose = ps.last();
        disc(vc, pose, 0.05f, 0.0f, r, 48, (int) (150 * env), 6.0f); // scorched floor
        dome(vc, pose, r, (int) (105 * env), -t * 0.015f); // shell of rising flames
        cylinder(vc, pose, r, r, 0.0f, 1.8f * env, 48, a, 0.0f, 1.0f); // low wall of fire
        float[] radius = {1.0f, 0.72f, 0.44f};
        int[] count = {30, 22, 14};
        float[] height = {4.2f, 3.0f, 2.2f};
        for (int row = 0; row < 3; row++) {
            for (int i = 0; i < count[row]; i++) {
                double ang = Math.PI * 2.0 * (i + 0.5 * row) / count[row] + (seed % 7) * 0.2;
                float h = (height[row] + 0.45f * height[row] * (float) Math.sin(i * 1.7 + t * 0.45 + row)) * env;
                float rr = r * radius[row] + 0.5f * (float) Math.sin(i * 2.3 + t * 0.3);
                spike(vc, pose, (float) Math.cos(ang) * rr, 0.0f, (float) Math.sin(ang) * rr, 0.95f - 0.12f * row, h, (int) (a * (1.0f - 0.1f * row)));
            }
        }
    }

    /** Upper half of a sphere, seen from inside and outside; the flame texture runs from the rim up to the top and scrolls upward. */
    private static void dome(VertexConsumer vc, PoseStack.Pose pose, float r, int a, float scroll) {
        final int lat = 12, lon = 40;
        for (int i = 0; i < lat; i++) {
            for (int j = 0; j < lon; j++) {
                quad(vc, pose, a, ds(r, i, j, lat, lon, scroll), ds(r, i, j + 1, lat, lon, scroll), ds(r, i + 1, j + 1, lat, lon, scroll), ds(r, i + 1, j, lat, lon, scroll));
            }
        }
    }

    private static float[] ds(float r, int i, int j, int lat, int lon, float scroll) {
        double theta = Math.PI * 0.5 * i / lat; // 0 = top, 90 degrees = rim on the ground
        double phi = 2.0 * Math.PI * j / lon;
        return p((float) (Math.sin(theta) * Math.cos(phi)) * r, (float) Math.cos(theta) * r, (float) (Math.sin(theta) * Math.sin(phi)) * r,
                j * 4.0f / lon, (lat - i) * 1.0f / lat + scroll);
    }

    /** A flame tongue: four-sided pyramid, wide at the bottom of the texture's flame and fading to the tip. */
    private static void spike(VertexConsumer vc, PoseStack.Pose pose, float cx, float y, float cz, float hw, float h, int a) {
        float[] c0 = p(cx - hw, y, cz - hw, 0, 0), c1 = p(cx + hw, y, cz - hw, 1, 0), c2 = p(cx + hw, y, cz + hw, 0, 0), c3 = p(cx - hw, y, cz + hw, 1, 0);
        float[] tip = p(cx, y + h, cz, 0.5f, 1);
        quad(vc, pose, a, c0, c1, tip, tip);
        quad(vc, pose, a, c1, c2, tip, tip);
        quad(vc, pose, a, c2, c3, tip, tip);
        quad(vc, pose, a, c3, c0, tip, tip);
    }

    // ------------------------------------------------------------------ Holy Ark
    /**
     * Holy Ark: a filled sphere of soft white-gold radiance (shafts of light and sparkles, visible from inside and outside), three
     * slowly turning halo bands around it like an armillary sphere, and a rotating sigil on the ground. Bright by design: flat
     * lighting for the shell, additive light for the bands and sigil.
     */
    private static void holyArk(float t, PoseStack ps, MultiBufferSource buf, float barrierRadius) {
        float grow = smooth(t / 20.0f);
        boolean barrier = barrierRadius > 0.0f;
        float fade = barrier ? 1.0f : clamp01((NntzHolyArk.DURATION_TICKS - t) / 15.0f);
        float r = (barrier ? barrierRadius : (float) NntzHolyArk.RADIUS) * grow;
        if (r < 0.05f || fade <= 0.0f) return;
        int a = (int) (255 * fade);
        ps.pushPose();
        ps.mulPose(Axis.YP.rotationDegrees(t * 0.35f));
        // the sphere itself (the Holy Ark has two layers, the Holy Barrier one): a filled, translucent shell of radiance with vertical shafts of light and sparkles (seen from inside and outside)
        VertexConsumer shell = buf.getBuffer(RenderType.entityTranslucent(HOLY_ARK));
        softSphere(shell, ps.last(), r, (int) (185 * fade), t * 0.006f);
        if (!barrier) softSphere(shell, ps.last(), r * 0.72f, (int) (70 * fade), -t * 0.009f); // second (inner) layer: Holy Ark only, the Holy Barrier has a single layer
        ps.popPose();

        VertexConsumer vc = buf.getBuffer(RenderType.eyes(HOLY_RING));
        for (int k = 0; k < 3; k++) { // halo bands
            ps.pushPose();
            ps.mulPose(Axis.YP.rotationDegrees(t * (0.9f + 0.3f * k) * (k % 2 == 0 ? 1.0f : -1.0f) + k * 60.0f));
            ps.mulPose(Axis.XP.rotationDegrees(k < 2 ? 90.0f : 24.0f));
            cylinder(vc, ps.last(), r * 0.995f, r * 0.995f, -1.0f, 1.0f, 64, a, 0.0f, 1.0f);
            ps.popPose();
        }
        ps.pushPose(); // sigil on the ground
        ps.mulPose(Axis.YP.rotationDegrees(t * 1.2f));
        disc(vc, ps.last(), 0.05f, r - 1.4f, r, 72, a, 36.0f);
        ps.mulPose(Axis.YP.rotationDegrees(-t * 2.4f));
        disc(vc, ps.last(), 0.06f, r * 0.66f - 1.0f, r * 0.66f, 56, a, 24.0f);
        ps.mulPose(Axis.YP.rotationDegrees(t * 3.6f));
        disc(vc, ps.last(), 0.07f, r * 0.33f - 0.8f, r * 0.33f, 40, a, 12.0f);
        ps.popPose();
    }

    /** True while a shape is drawn with flat "up" normals, so the lighting never darkens it (used for the Holy Ark's shell). */
    private static boolean upNormals = false;

    private static void softSphere(VertexConsumer vc, PoseStack.Pose pose, float r, int a, float scroll) {
        final int lat = 24, lon = 48;
        upNormals = true;
        for (int i = 0; i < lat; i++) {
            for (int j = 0; j < lon; j++) {
                quad(vc, pose, a, ss(r, i, j, lat, lon, scroll), ss(r, i, j + 1, lat, lon, scroll), ss(r, i + 1, j + 1, lat, lon, scroll), ss(r, i + 1, j, lat, lon, scroll));
            }
        }
        upNormals = false;
    }

    private static float[] ss(float r, int i, int j, int lat, int lon, float scroll) {
        double theta = Math.PI * i / lat;
        double phi = 2.0 * Math.PI * j / lon;
        return p((float) (Math.sin(theta) * Math.cos(phi)) * r, (float) Math.cos(theta) * r, (float) (Math.sin(theta) * Math.sin(phi)) * r,
                j * 3.0f / lon, i * 2.0f / lat + scroll);
    }

    // ------------------------------------------------------------------ geometry helpers
    private static float[] p(float x, float y, float z, float u, float v) {
        return new float[]{x, y, z, u, v};
    }

    /** One quad; the normal comes from the first three corners (up when they are degenerate). */
    private static void quad(VertexConsumer vc, PoseStack.Pose pose, int a, float[] p0, float[] p1, float[] p2, float[] p3) {
        float ax = p1[0] - p0[0], ay = p1[1] - p0[1], az = p1[2] - p0[2];
        float bx = p2[0] - p0[0], by = p2[1] - p0[1], bz = p2[2] - p0[2];
        float nx = ay * bz - az * by, ny = az * bx - ax * bz, nz = ax * by - ay * bx;
        float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (upNormals) {
            nx = 0.0f;
            ny = 1.0f;
            nz = 0.0f;
        } else if (len < 1.0e-6f) {
            nx = 0.0f;
            ny = 1.0f;
            nz = 0.0f;
        } else {
            nx /= len;
            ny /= len;
            nz /= len;
        }
        vtx(vc, pose, p0, a, nx, ny, nz);
        vtx(vc, pose, p1, a, nx, ny, nz);
        vtx(vc, pose, p2, a, nx, ny, nz);
        vtx(vc, pose, p3, a, nx, ny, nz);
    }

    private static void vtx(VertexConsumer vc, PoseStack.Pose pose, float[] q, int a, float nx, float ny, float nz) {
        float x = q[0], y = q[1], z = q[2], u = q[3], v = q[4];
        vc.addVertex(pose, x, y, z).setColor(255, 255, 255, a).setUv(u, v).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(pose, nx, ny, nz);
    }

    private static void sphere(VertexConsumer vc, PoseStack.Pose pose, float r, int a, float scroll) {
        final int lat = 20, lon = 32;
        for (int i = 0; i < lat; i++) {
            for (int j = 0; j < lon; j++) {
                quad(vc, pose, a, sp(r, i, j, lat, lon, scroll), sp(r, i, j + 1, lat, lon, scroll), sp(r, i + 1, j + 1, lat, lon, scroll), sp(r, i + 1, j, lat, lon, scroll));
            }
        }
    }

    private static float[] sp(float r, int i, int j, int lat, int lon, float scroll) {
        double theta = Math.PI * i / lat;
        double phi = 2.0 * Math.PI * j / lon;
        return p((float) (Math.sin(theta) * Math.cos(phi)) * r, (float) Math.cos(theta) * r, (float) (Math.sin(theta) * Math.sin(phi)) * r,
                j * 3.0f / lon, i * 2.0f / lat + scroll);
    }

    /** Flat ring (or full disc when {@code rIn} is 0) lying at height {@code y}; the texture repeats {@code rep} times around it. */
    private static void disc(VertexConsumer vc, PoseStack.Pose pose, float y, float rIn, float rOut, int segs, int a, float rep) {
        for (int j = 0; j < segs; j++) {
            double a0 = 2.0 * Math.PI * j / segs, a1 = 2.0 * Math.PI * (j + 1) / segs;
            float u0 = j * rep / segs, u1 = (j + 1) * rep / segs;
            quad(vc, pose, a,
                    p((float) Math.cos(a0) * rIn, y, (float) Math.sin(a0) * rIn, u0, 0),
                    p((float) Math.cos(a0) * rOut, y, (float) Math.sin(a0) * rOut, u0, 1),
                    p((float) Math.cos(a1) * rOut, y, (float) Math.sin(a1) * rOut, u1, 1),
                    p((float) Math.cos(a1) * rIn, y, (float) Math.sin(a1) * rIn, u1, 0));
        }
    }

    /** Open cylinder (both sides visible): the texture scrolls along its height by {@code vScroll}. */
    private static void cylinder(VertexConsumer vc, PoseStack.Pose pose, float rBot, float rTop, float y0, float y1, int segs, int a, float vScroll, float vRep) {
        for (int j = 0; j < segs; j++) {
            double a0 = 2.0 * Math.PI * j / segs, a1 = 2.0 * Math.PI * (j + 1) / segs;
            float u0 = j * 4.0f / segs, u1 = (j + 1) * 4.0f / segs;
            quad(vc, pose, a,
                    p((float) Math.cos(a0) * rBot, y0, (float) Math.sin(a0) * rBot, u0, vScroll),
                    p((float) Math.cos(a0) * rTop, y1, (float) Math.sin(a0) * rTop, u0, vScroll + vRep),
                    p((float) Math.cos(a1) * rTop, y1, (float) Math.sin(a1) * rTop, u1, vScroll + vRep),
                    p((float) Math.cos(a1) * rBot, y0, (float) Math.sin(a1) * rBot, u1, vScroll));
        }
    }

    private static void box(VertexConsumer vc, PoseStack.Pose pose, float cx, float cy, float cz, float hx, float hy, float hz, int a) {
        float x0 = cx - hx, x1 = cx + hx, y0 = cy - hy, y1 = cy + hy, z0 = cz - hz, z1 = cz + hz;
        quad(vc, pose, a, p(x0, y0, z0, 0, 0), p(x1, y0, z0, 1, 0), p(x1, y1, z0, 1, 1), p(x0, y1, z0, 0, 1));
        quad(vc, pose, a, p(x1, y0, z1, 0, 0), p(x0, y0, z1, 1, 0), p(x0, y1, z1, 1, 1), p(x1, y1, z1, 0, 1));
        quad(vc, pose, a, p(x0, y0, z1, 0, 0), p(x0, y0, z0, 1, 0), p(x0, y1, z0, 1, 1), p(x0, y1, z1, 0, 1));
        quad(vc, pose, a, p(x1, y0, z0, 0, 0), p(x1, y0, z1, 1, 0), p(x1, y1, z1, 1, 1), p(x1, y1, z0, 0, 1));
        quad(vc, pose, a, p(x0, y1, z0, 0, 0), p(x1, y1, z0, 1, 0), p(x1, y1, z1, 1, 1), p(x0, y1, z1, 0, 1));
        quad(vc, pose, a, p(x0, y0, z1, 0, 0), p(x1, y0, z1, 1, 0), p(x1, y0, z0, 1, 1), p(x0, y0, z0, 0, 1));
    }
}

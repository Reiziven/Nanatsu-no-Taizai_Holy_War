package com.nanatsu.nntz.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.nanatsu.nntz.NntzMod;
import com.nanatsu.nntz.NntzPortal;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;

/**
 * Dark Portal / Holy Portal drawn as half of the Dark Sphere (Holy Ark for the holy one): a dome whose pole faces the caster, so the swirl
 * you liked at the top of the sphere ends up in the middle of the gate, spinning into the center. The open side faces the caster, close to the
 * ground, and you walk into it. Two layers (inner dome + a thinner shell turning the other way) give it depth.
 */
public final class NntzPortalRenderer {
    private NntzPortalRenderer() {}

    private static final ResourceLocation DARK = tex("dark_sphere");
    private static final ResourceLocation HOLY = tex("holy_ark");
    private static final int LAT = 12;
    private static final int LON = 40;
    /** +1 = the dome bulges toward the caster, so the swirling front is what you see when it opens; -1 = it goes away from the caster (you look into it). */
    private static final float DOME_DIR = 1.0f;

    private static ResourceLocation tex(String name) {
        return ResourceLocation.fromNamespaceAndPath(NntzMod.MODID, "textures/entity/" + name + ".png");
    }

    private static float smooth(float v) {
        v = v < 0.0f ? 0.0f : Math.min(v, 1.0f);
        return v * v * (3.0f - 2.0f * v);
    }

    /** Draws the gate at the entity's position, facing the way the entity is turned ({@code yaw}); it opens and closes by itself. */
    public static void draw(boolean holy, int tickCount, float partialTick, float yaw, float size, PoseStack ps, MultiBufferSource buf) {
        float t = tickCount + partialTick;
        float s = Math.min(smooth(t / NntzPortal.OPEN_TICKS), smooth((NntzPortal.DURATION_TICKS - t) / NntzPortal.CLOSE_TICKS));
        if (s < 0.02f) return;
        float a = NntzPortal.HALF_WIDTH * s * size;
        float b = NntzPortal.HALF_HEIGHT * s * size;
        float depth = NntzPortal.DOME_DEPTH * s * size * DOME_DIR;
        VertexConsumer vc = buf.getBuffer(RenderType.entityTranslucent(holy ? HOLY : DARK));
        ps.pushPose();
        ps.mulPose(Axis.YP.rotationDegrees(-yaw));
        ps.translate(0.0f, b + 0.05f, 0.0f);
        PoseStack.Pose pose = ps.last();
        dome(vc, pose, a, b, depth, 240, t * 0.012f, t * 0.010f);
        dome(vc, pose, a * 1.07f, b * 1.07f, depth * 1.12f, 100, -t * 0.008f, -t * 0.006f);
        ps.popPose();
    }

    /** Half a sphere (flattened to an ellipse of semi-axes a, b and depth d), pole in the middle of the open side, like the pole of the Dark Sphere. */
    private static void dome(VertexConsumer vc, PoseStack.Pose pose, float a, float b, float d, int alpha, float spin, float scroll) {
        for (int i = 0; i < LAT; i++) {
            for (int j = 0; j < LON; j++) {
                corner(vc, pose, a, b, d, i, j, alpha, spin, scroll);
                corner(vc, pose, a, b, d, i, j + 1, alpha, spin, scroll);
                corner(vc, pose, a, b, d, i + 1, j + 1, alpha, spin, scroll);
                corner(vc, pose, a, b, d, i + 1, j, alpha, spin, scroll);
            }
        }
    }

    private static void corner(VertexConsumer vc, PoseStack.Pose pose, float a, float b, float d, int i, int j, int alpha, float spin, float scroll) {
        double theta = 0.5 * Math.PI * i / LAT;
        double phi = 2.0 * Math.PI * j / LON;
        float x = (float) (Math.sin(theta) * Math.cos(phi)) * a;
        float y = (float) (Math.sin(theta) * Math.sin(phi)) * b;
        float z = (float) Math.cos(theta) * d;
        float u = j * 3.0f / LON + spin;
        float v = (float) i / LAT + scroll;
        vc.addVertex(pose, x, y, z).setColor(255, 255, 255, alpha).setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(pose, 0.0f, 0.0f, 1.0f);
    }
}

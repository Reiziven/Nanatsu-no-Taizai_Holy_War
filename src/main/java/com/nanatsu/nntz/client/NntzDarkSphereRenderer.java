package com.nanatsu.nntz.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.nanatsu.nntz.NntzDarkSphere;
import com.nanatsu.nntz.NntzMod;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;

/**
 * The Dark Sphere (Estarossa / Rebellion) drawn as one big translucent dark sphere with a swirling texture instead of thousands of
 * particles: it covers the whole radius, you see it from inside and from outside, and it costs almost nothing.
 */
public final class NntzDarkSphereRenderer {
    private NntzDarkSphereRenderer() {}

    private static final ResourceLocation TEXTURE = ResourceLocation.fromNamespaceAndPath(NntzMod.MODID, "textures/entity/dark_sphere.png");

    private static final int LAT = 24;
    private static final int LON = 40;
    private static final float FADE_TICKS = 15.0f;

    /** Draws the sphere around the entity: it grows in the first second, turns slowly and fades out in the last 15 ticks. */
    public static void draw(int tickCount, float partialTick, PoseStack poseStack, MultiBufferSource buffer) {
        draw(TEXTURE, tickCount, partialTick, poseStack, buffer);
    }

    private static void draw(ResourceLocation texture, int tickCount, float partialTick, PoseStack poseStack, MultiBufferSource buffer) {
        float t = tickCount + partialTick;
        float grow = Math.min(1.0f, t / 20.0f);
        grow = grow * grow * (3.0f - 2.0f * grow);
        float fade = Math.max(0.0f, Math.min(1.0f, (NntzDarkSphere.DURATION_TICKS - t) / FADE_TICKS));
        float r = (float) NntzDarkSphere.RADIUS * grow;
        if (r < 0.05f || fade <= 0.0f) return;
        int alpha = (int) (235.0f * fade);
        poseStack.pushPose();
        poseStack.mulPose(Axis.YP.rotationDegrees(t * 0.6f));
        PoseStack.Pose pose = poseStack.last();
        VertexConsumer vc = buffer.getBuffer(RenderType.entityTranslucent(texture));
        float scroll = t * 0.004f;
        for (int i = 0; i < LAT; i++) {
            for (int j = 0; j < LON; j++) {
                corner(vc, pose, r, i, j, alpha, scroll);
                corner(vc, pose, r, i, j + 1, alpha, scroll);
                corner(vc, pose, r, i + 1, j + 1, alpha, scroll);
                corner(vc, pose, r, i + 1, j, alpha, scroll);
            }
        }
        poseStack.popPose();
    }

    private static void corner(VertexConsumer vc, PoseStack.Pose pose, float r, int i, int j, int alpha, float scroll) {
        double theta = Math.PI * i / LAT;
        double phi = 2.0 * Math.PI * j / LON;
        float nx = (float) (Math.sin(theta) * Math.cos(phi));
        float ny = (float) Math.cos(theta);
        float nz = (float) (Math.sin(theta) * Math.sin(phi));
        vc.addVertex(pose, nx * r, ny * r, nz * r).setColor(255, 255, 255, alpha)
                .setUv(j * 3.0f / LON, i * 2.0f / LAT + scroll)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(pose, -nx, -ny, -nz);
    }
}

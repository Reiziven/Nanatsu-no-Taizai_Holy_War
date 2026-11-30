package com.nanatsu.nntz.client;

import com.nanatsu.nntz.NntzMod;
import net.minecraft.Util;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;

/** The look of a body turned to water (Water Form): a translucent, bright water texture that slowly flows over the model. */
public final class NntzWaterOverlay {
    private NntzWaterOverlay() {}

    public static final ResourceLocation TEXTURE = ResourceLocation.fromNamespaceAndPath(NntzMod.MODID, "textures/misc/water_form.png");

    /** Translucent, unlit, with the texture scrolling over the surface so the water seems to move. */
    public static RenderType renderType() {
        float t = (Util.getMillis() % 1_000_000L) / 50.0f;
        float u = ((t * 0.006f) % 1.0f);
        float v = ((t * 0.015f) % 1.0f);
        return RenderType.energySwirl(TEXTURE, u, v);
    }
}

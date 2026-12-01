package com.nanatsu.nntz.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.nanatsu.nntz.NntzEffectEntity;
import com.nanatsu.nntz.NntzEntityDef;
import com.nanatsu.nntz.NntzGeo;
import com.nanatsu.nntz.NntzWaterForm;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.world.entity.Entity;
import software.bernie.geckolib.renderer.GeoEntityRenderer;

/** Plain GeckoLib renderer: model + texture + animation from the entity's definition. Wings/armor/swords are drawn by NntzExtraLayer. */
public class NntzRenderer<T extends Entity & NntzGeo> extends GeoEntityRenderer<T> {
    /** The Dark Sphere effect is not a GeckoLib model: see {@link NntzDarkSphereRenderer}. */
    private final boolean darkSphere;
    /** Name of the shape skill this entity draws (Black Hole, Sword Rain, Judgment Pillar), or null. */
    private final String shape;

    public NntzRenderer(EntityRendererProvider.Context context, NntzEntityDef def) {
        super(context, new NntzGeoModel<T>());
        this.darkSphere = def.name().equals("dark_sphere");
        this.shape = NntzShapeRenderer.handles(def.name()) ? def.name() : null;
        withScale(def.scale());
        if (def.layers().length > 0) addRenderLayer(new NntzExtraLayer<>(this));
        this.shadowRadius = Math.max(0.2f, def.width() * def.scale() * 0.5f);
    }

    @Override
    public void render(T entity, float entityYaw, float partialTick, PoseStack poseStack, MultiBufferSource bufferSource, int packedLight) {
        if (darkSphere) {
            NntzDarkSphereRenderer.draw(entity.tickCount, partialTick, poseStack, bufferSource);
            return;
        }
        if (shape != null) {
            float barrier = entity instanceof NntzEffectEntity fx ? fx.barrierRadius() : 0.0f; // Holy Barrier: its own size, never fades
            NntzShapeRenderer.draw(shape, entity.tickCount, partialTick, poseStack, bufferSource, entity.getId(), barrier);
            return;
        }
        water = NntzWaterForm.clientActive(entity);
        try {
            super.render(entity, entityYaw, partialTick, poseStack, bufferSource, packedLight);
        } finally {
            water = false;
        }
    }

    /** True only while an entity in Water Form is being drawn: the whole model is drawn with the water texture instead of its own. */
    private boolean water = false;

    @Override
    public ResourceLocation getTextureLocation(T animatable) {
        return water ? NntzWaterOverlay.TEXTURE : super.getTextureLocation(animatable);
    }

    @Override
    public RenderType getRenderType(T animatable, ResourceLocation texture, MultiBufferSource bufferSource, float partialTick) {
        return water ? NntzWaterOverlay.renderType() : super.getRenderType(animatable, texture, bufferSource, partialTick);
    }

    /** The sphere is far bigger than its bounding box: never cull it. */
    @Override
    public boolean shouldRender(T entity, Frustum frustum, double camX, double camY, double camZ) {
        return darkSphere || shape != null || super.shouldRender(entity, frustum, camX, camY, camZ);
    }
}

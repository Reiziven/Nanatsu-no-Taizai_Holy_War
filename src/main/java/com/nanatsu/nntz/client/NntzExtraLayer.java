package com.nanatsu.nntz.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.nanatsu.nntz.NntzEntityDef;
import com.nanatsu.nntz.NntzGeo;
import com.nanatsu.nntz.NntzMod;
import com.nanatsu.nntz.NntzWaterForm;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import software.bernie.geckolib.cache.GeckoLibCache;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.renderer.GeoRenderer;
import software.bernie.geckolib.renderer.layer.GeoRenderLayer;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Draws the extra models of an entity (wings, armor, swords) on top of its main model.
 * Bones that exist in both models copy the main model's animated pose, so the extra layer follows the
 * body.
 */
public class NntzExtraLayer<T extends Entity & NntzGeo> extends GeoRenderLayer<T> {
    private boolean failed = false;

    public NntzExtraLayer(GeoRenderer<T> renderer) {
        super(renderer);
    }

    @Override
    public void render(PoseStack poseStack, T animatable, BakedGeoModel mainModel, RenderType renderType,
                       MultiBufferSource bufferSource, VertexConsumer buffer, float partialTick,
                       int packedLight, int packedOverlay) {
        if (failed) return;
        try {
            // in Water Form the wings / armor turn to water too: same models, drawn with the flowing water texture
            renderLayers(poseStack, animatable, mainModel, bufferSource, partialTick, packedLight, NntzWaterForm.clientActive(animatable));
        } catch (RuntimeException e) {
            failed = true; // never crash the client because of a decorative layer
            NntzMod.LOGGER.error("Disabling extra layers (wings/armor) after error", e);
        }
    }

    private void renderLayers(PoseStack poseStack, T animatable, BakedGeoModel mainModel,
                              MultiBufferSource bufferSource, float partialTick, int packedLight, boolean water) {
        List<NntzEntityDef.Layer> layers = animatable.def().parsedLayers();
        if (layers.isEmpty()) return;

        Map<String, GeoBone> mainBones = new HashMap<>();
        collect(mainModel.topLevelBones(), mainBones);

        for (NntzEntityDef.Layer layer : layers) {
            ResourceLocation modelId = ResourceLocation.fromNamespaceAndPath(NntzMod.MODID, "geo/entity/" + layer.geo() + ".geo.json");
            BakedGeoModel model = GeckoLibCache.getBakedModels().get(modelId);
            if (model == null) continue;

            Map<String, GeoBone> layerBones = new HashMap<>();
            collect(model.topLevelBones(), layerBones);
            for (GeoBone bone : layerBones.values()) {
                // Layer models are never run through GeckoLib's animation processor, so their
                // initial snapshot is null until we create it ourselves (this was the NPE crash).
                if (bone.getInitialSnapshot() == null) bone.saveInitialSnapshot();
                GeoBone main = mainBones.get(key(bone.getName()));
                if (main != null && main.getInitialSnapshot() != null) {
                    bone.setRotX(bone.getInitialSnapshot().getRotX() + main.getRotX() - main.getInitialSnapshot().getRotX());
                    bone.setRotY(bone.getInitialSnapshot().getRotY() + main.getRotY() - main.getInitialSnapshot().getRotY());
                    bone.setRotZ(bone.getInitialSnapshot().getRotZ() + main.getRotZ() - main.getInitialSnapshot().getRotZ());
                    bone.setPosX(main.getPosX());
                    bone.setPosY(main.getPosY());
                    bone.setPosZ(main.getPosZ());
                    bone.setScaleX(main.getScaleX());
                    bone.setScaleY(main.getScaleY());
                    bone.setScaleZ(main.getScaleZ());
                }
            }
            ResourceLocation tex = ResourceLocation.fromNamespaceAndPath(NntzMod.MODID, "textures/entity/" + layer.tex() + ".png");
            RenderType type = water ? NntzWaterOverlay.renderType() : RenderType.entityTranslucent(tex);
            getRenderer().reRender(model, poseStack, bufferSource, animatable, type, bufferSource.getBuffer(type),
                    partialTick, packedLight, OverlayTexture.NO_OVERLAY, 0xFFFFFFFF);
        }
    }

    private static String key(String name) {
        return name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    private static void collect(List<GeoBone> bones, Map<String, GeoBone> out) {
        for (GeoBone b : bones) {
            out.putIfAbsent(key(b.getName()), b);
            collect(b.getChildBones(), out);
        }
    }
}

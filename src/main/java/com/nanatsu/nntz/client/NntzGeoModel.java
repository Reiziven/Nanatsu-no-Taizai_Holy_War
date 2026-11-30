package com.nanatsu.nntz.client;

import com.nanatsu.nntz.NntzGeo;
import com.nanatsu.nntz.NntzMod;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;

/** Resolves model/texture/animation files from the entity's definition. */
public class NntzGeoModel<T extends NntzGeo> extends GeoModel<T> {
    @Override
    public ResourceLocation getModelResource(T animatable) {
        return ResourceLocation.fromNamespaceAndPath(NntzMod.MODID, "geo/entity/" + animatable.def().geo() + ".geo.json");
    }

    @Override
    public ResourceLocation getTextureResource(T animatable) {
        return ResourceLocation.fromNamespaceAndPath(NntzMod.MODID, "textures/entity/" + animatable.def().tex() + ".png");
    }

    @Override
    public ResourceLocation getAnimationResource(T animatable) {
        return ResourceLocation.fromNamespaceAndPath(NntzMod.MODID, "animations/entity/" + animatable.def().geo() + ".animation.json");
    }
}

package com.nanatsu.nntz.client;

import com.nanatsu.nntz.NntzMod;
import com.nanatsu.nntz.NntzSwordItem;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;

import java.util.Map;

/** Model / texture lookup for the 3D held swords (geo/item/&lt;name&gt;.geo.json). */
public class NntzSwordModel extends GeoModel<NntzSwordItem> {
    /** Swords that reuse the real Bedrock weapon model take its texture from the entity textures. */
    private static final Map<String, String> ENTITY_TEXTURES = Map.of(
            "gideon", "weapons_gideon",
            "rhitta", "weapons_rhitta",
            "lostvayne", "weapons_lostvayne",
            "lostvayne_assault", "weapons_lostvayne_assault",
            "espada_rei", "weapons_espada_rei");

    @Override
    public ResourceLocation getModelResource(NntzSwordItem item) {
        return ResourceLocation.fromNamespaceAndPath(NntzMod.MODID, "geo/item/" + item.swordName() + ".geo.json");
    }

    @Override
    public ResourceLocation getTextureResource(NntzSwordItem item) {
        String name = item.swordName();
        String entityTex = ENTITY_TEXTURES.get(name);
        return ResourceLocation.fromNamespaceAndPath(NntzMod.MODID,
                entityTex != null ? "textures/entity/" + entityTex + ".png" : "textures/item/" + name + ".png");
    }

    @Override
    public ResourceLocation getAnimationResource(NntzSwordItem item) {
        return ResourceLocation.fromNamespaceAndPath(NntzMod.MODID, "animations/item/sword.animation.json");
    }
}

package com.nanatsu.nntz;

import com.google.gson.JsonObject;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.common.crafting.conditions.ICondition;
import net.minecraftforge.common.crafting.conditions.IConditionSerializer;

/** {"type": "nntz:crafts_enabled"} in "forge:conditions": true while the craftsEnabled config is on. */
public record CraftsEnabledCondition() implements ICondition {
    public static final CraftsEnabledCondition INSTANCE = new CraftsEnabledCondition();
    public static final ResourceLocation ID = new ResourceLocation(NntzMod.MODID, "crafts_enabled");

    @Override
    public ResourceLocation getID() {
        return ID;
    }

    @Override
    public boolean test(IContext context) {
        return NntzConfig.craftsEnabled();
    }

    public static class Serializer implements IConditionSerializer<CraftsEnabledCondition> {
        public static final Serializer INSTANCE = new Serializer();

        @Override
        public void write(JsonObject json, CraftsEnabledCondition value) {
        }

        @Override
        public CraftsEnabledCondition read(JsonObject json) {
            return CraftsEnabledCondition.INSTANCE;
        }

        @Override
        public ResourceLocation getID() {
            return ID;
        }
    }
}

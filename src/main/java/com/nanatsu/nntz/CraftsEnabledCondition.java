package com.nanatsu.nntz;

import com.mojang.serialization.MapCodec;
import net.neoforged.neoforge.common.conditions.ICondition;

/** {"type": "nntz:crafts_enabled"} in "neoforge:conditions": true while the craftsEnabled config is on. */
public record CraftsEnabledCondition() implements ICondition {
    public static final CraftsEnabledCondition INSTANCE = new CraftsEnabledCondition();
    public static final MapCodec<CraftsEnabledCondition> CODEC = MapCodec.unit(INSTANCE);

    @Override
    public boolean test(IContext context) {
        return NntzConfig.craftsEnabled();
    }

    @Override
    public MapCodec<? extends ICondition> codec() {
        return CODEC;
    }
}

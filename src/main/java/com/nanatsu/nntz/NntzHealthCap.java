package com.nanatsu.nntz;

import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.attributes.RangedAttribute;

import java.lang.reflect.Field;

/**
 * Vanilla clamps generic.max_health to 1024 through its RangedAttribute. Every call to setBaseValue /
 * addModifier / the attribute builder runs the value through that clamp, so no mob or player could ever go
 * above 1024 HP. This raises the upper bound of the attribute itself (on both client and server, since the
 * mod is loaded on both) so the Bedrock health values (5000-6600) work as they are.
 */
public final class NntzHealthCap {
    public static final double VANILLA_MAX = 1024.0;
    public static final double NEW_MAX = 1_000_000.0;

    private NntzHealthCap() {
    }

    /** Must run before EntityAttributeCreationEvent (mod constructor is early enough). Safe to call twice. */
    public static void lift() {
        try {
            if (!(Attributes.MAX_HEALTH.value() instanceof RangedAttribute ranged)) return;
            if (ranged.getMaxValue() >= NEW_MAX) return;
            Field target = null;
            for (Field f : RangedAttribute.class.getDeclaredFields()) {
                if (f.getType() != double.class || java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
                f.setAccessible(true);
                // maxValue is the field that currently holds the vanilla cap (minValue is 1.0)
                if (f.getDouble(ranged) == ranged.getMaxValue()) {
                    target = f;
                    break;
                }
            }
            if (target == null) throw new IllegalStateException("maxValue field not found");
            target.setDouble(ranged, NEW_MAX);
            NntzMod.LOGGER.info("Raised generic.max_health cap from {} to {}", VANILLA_MAX, NEW_MAX);
        } catch (Throwable t) {
            NntzMod.LOGGER.error("Could not raise the max health cap; mobs above 1024 HP fall back to damage scaling", t);
        }
    }

    public static boolean isLifted() {
        return Attributes.MAX_HEALTH.value() instanceof RangedAttribute r && r.getMaxValue() > VANILLA_MAX;
    }
}

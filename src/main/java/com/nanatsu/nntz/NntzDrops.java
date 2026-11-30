package com.nanatsu.nntz;

import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;

/** craftsEnabled = false: nntz entities drop nothing, so no part of the crafting tree can be farmed in survival. */
@EventBusSubscriber(modid = NntzMod.MODID)
public final class NntzDrops {
    private NntzDrops() {}

    @SubscribeEvent
    public static void onDrops(LivingDropsEvent event) {
        if (event.getEntity() instanceof NntzEntity && !NntzConfig.craftsEnabled()) {
            event.setCanceled(true);
        }
    }
}

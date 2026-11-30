package com.nanatsu.nntz;

import net.minecraftforge.event.entity.living.LivingDropsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;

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

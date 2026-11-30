package com.nanatsu.nntz;

import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.AnvilUpdateEvent;

/** clothesEnchantable = false: the anvil also refuses to put enchantments (books or other enchanted items) on clothes. */
@EventBusSubscriber(modid = NntzMod.MODID)
public final class NntzEnchantGate {
    private NntzEnchantGate() {}

    @SubscribeEvent
    public static void onAnvil(AnvilUpdateEvent event) {
        if (NntzConfig.clothesEnchantable() || !(event.getLeft().getItem() instanceof NntzClothesItem)) return;
        if (!EnchantmentHelper.getEnchantmentsForCrafting(event.getRight()).isEmpty()) {
            event.setCanceled(true);
        }
    }
}

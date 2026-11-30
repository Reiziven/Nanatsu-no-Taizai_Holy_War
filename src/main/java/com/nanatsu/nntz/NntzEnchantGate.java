package com.nanatsu.nntz;

import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraftforge.event.AnvilUpdateEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;

/** clothesEnchantable = false: the anvil also refuses to put enchantments (books or other enchanted items) on clothes. */
@EventBusSubscriber(modid = NntzMod.MODID)
public final class NntzEnchantGate {
    private NntzEnchantGate() {}

    @SubscribeEvent
    public static void onAnvil(AnvilUpdateEvent event) {
        if (NntzConfig.clothesEnchantable() || !(event.getLeft().getItem() instanceof NntzClothesItem)) return;
        if (!EnchantmentHelper.getEnchantments(event.getRight()).isEmpty()) {
            event.setCanceled(true);
        }
    }
}

package com.nanatsu.nntz;

import net.minecraft.core.Holder;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorMaterial;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;

/**
 * Clothes (and the boss leggings) of the addon: plain armor. Enchanting is off unless {@code clothesEnchantable} is set in the
 * config. The worn model is drawn by the client (NntzFormRenderer) from {@link NntzPortDefs.Cloth}.
 */
public class NntzClothesItem extends ArmorItem {
    public NntzClothesItem(Holder<ArmorMaterial> material, Type type, Properties properties) {
        super(material, type, properties);
    }

    @Override
    public boolean isEnchantable(ItemStack stack) {
        return NntzConfig.clothesEnchantable() && super.isEnchantable(stack);
    }

    @Override
    public boolean supportsEnchantment(ItemStack stack, Holder<Enchantment> enchantment) {
        return NntzConfig.clothesEnchantable() && super.supportsEnchantment(stack, enchantment);
    }

    /** Indestructible: using or wearing it never costs durability (NeoForge's damage hook). */
    @Override
    public <T extends net.minecraft.world.entity.LivingEntity> int damageItem(ItemStack stack, int amount, T entity,
                                                                               java.util.function.Consumer<net.minecraft.world.item.Item> onBroken) {
        return 0;
    }
}

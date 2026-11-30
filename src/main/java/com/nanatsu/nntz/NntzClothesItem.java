package com.nanatsu.nntz;

import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorMaterial;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.enchantment.Enchantment;

import java.util.function.Consumer;

/**
 * Clothes (and the boss leggings) of the addon: plain armor. Enchanting is off unless {@code clothesEnchantable} is set in the
 * config. The worn model is drawn by the client (NntzFormRenderer) from {@link NntzPortDefs.Cloth}.
 * <p>
 * In 1.20.1 armor materials are not a registry, so the addon's material is a plain {@link ArmorMaterial} implementation.
 */
public class NntzClothesItem extends ArmorItem {
    public static final ArmorMaterial CLOTHES_MATERIAL = new ArmorMaterial() {
        @Override
        public String getName() {
            return "nntz_clothes";
        }

        @Override
        public int getDurabilityForType(ArmorItem.Type type) {
            return switch (type) {
                case CHESTPLATE -> 450;
                case LEGGINGS -> 358;
                default -> 0;
            };
        }

        @Override
        public int getDefenseForType(ArmorItem.Type type) {
            return type == ArmorItem.Type.CHESTPLATE ? 20 : 0;
        }

        @Override
        public int getEnchantmentValue() {
            return 10;
        }

        @Override
        public SoundEvent getEquipSound() {
            return SoundEvents.ARMOR_EQUIP_LEATHER;
        }

        @Override
        public Ingredient getRepairIngredient() {
            return Ingredient.EMPTY;
        }

        @Override
        public float getToughness() {
            return 0.0F;
        }

        @Override
        public float getKnockbackResistance() {
            return 0.0F;
        }
    };

    public NntzClothesItem(ArmorMaterial material, Type type, Properties properties) {
        super(material, type, properties);
    }

    @Override
    public boolean isEnchantable(ItemStack stack) {
        return NntzConfig.clothesEnchantable() && super.isEnchantable(stack);
    }

    @Override
    public boolean canApplyAtEnchantingTable(ItemStack stack, Enchantment enchantment) {
        return NntzConfig.clothesEnchantable() && super.canApplyAtEnchantingTable(stack, enchantment);
    }

    /**
     * No visible vanilla armor layer: the worn model is drawn by NntzFormRenderer. Returning null would NOT hide it on 1.20.1
     * (Forge falls back to textures/models/armor/nntz_clothes_layer_1.png, which does not exist: a purple-black missing-texture
     * armor), so the layer is given a fully transparent texture instead.
     */
    @Override
    public String getArmorTexture(ItemStack stack, Entity entity, EquipmentSlot slot, String type) {
        return "nntz:textures/models/armor/empty.png";
    }

    /** Indestructible: using or wearing it never costs durability (Forge's damage hook). */
    @Override
    public <T extends LivingEntity> int damageItem(ItemStack stack, int amount, T entity, Consumer<T> onBroken) {
        return 0;
    }
}

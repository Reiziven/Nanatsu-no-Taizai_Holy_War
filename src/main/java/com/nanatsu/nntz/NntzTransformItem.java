package com.nanatsu.nntz;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

import java.util.List;

/** Right-click to transform into {@code form}; using it again (or the remove item, form == null) goes back to normal. */
public class NntzTransformItem extends Item {
    private final NntzFormDefs.Form form;

    public NntzTransformItem(NntzFormDefs.Form form) {
        super(new Item.Properties().stacksTo(1));
        this.form = form;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!level.isClientSide && player instanceof ServerPlayer sp) {
            NntzFormDefs.Form cur = NntzForms.current(sp);
            NntzForms.set(sp, form == null || cur == form ? null : form);
            sp.getCooldowns().addCooldown(this, 20);
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    @Override
    public void appendHoverText(ItemStack stack, net.minecraft.world.level.Level level, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable(form == null ? "tooltip.nntz.transform_remove" : "tooltip.nntz.transform"));
    }
}

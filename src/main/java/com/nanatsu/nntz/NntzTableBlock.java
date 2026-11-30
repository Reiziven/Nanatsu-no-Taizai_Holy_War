package com.nanatsu.nntz;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraftforge.network.NetworkHooks;
import java.util.List;
import net.minecraft.world.phys.BlockHitResult;

/** Magic table / holy table: a crafting table that only knows its own recipes. */
public class NntzTableBlock extends Block {
    private final TableRecipe.Kind kind;

    public NntzTableBlock(Properties properties, TableRecipe.Kind kind) {
        super(properties);
        this.kind = kind;
    }

    /** Always drops itself when broken (done here so it does not depend on the loot table being found). */
    @Override
    public List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
        return List.of(new ItemStack(this));
    }

    @Override
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        NetworkHooks.openScreen((ServerPlayer) player, state.getMenuProvider(level, pos));
        return InteractionResult.CONSUME;
    }

    @Override
    public MenuProvider getMenuProvider(BlockState state, Level level, BlockPos pos) {
        String key = kind == TableRecipe.Kind.MAGIC ? "container.nntz.magic_table" : "container.nntz.holy_table";
        return new SimpleMenuProvider((id, inventory, player) ->
                new NntzTableMenu(id, inventory, ContainerLevelAccess.create(level, pos), kind), Component.translatable(key));
    }
}

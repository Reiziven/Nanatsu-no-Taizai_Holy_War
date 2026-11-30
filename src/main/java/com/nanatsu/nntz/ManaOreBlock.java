package com.nanatsu.nntz;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootParams;

import java.util.List;

/** Mana ore: drops mana_raw (loot table), nothing while the crafts config is off. */
public class ManaOreBlock extends Block {
    public ManaOreBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
        return NntzConfig.craftsEnabled() ? super.getDrops(state, params) : List.of();
    }
}

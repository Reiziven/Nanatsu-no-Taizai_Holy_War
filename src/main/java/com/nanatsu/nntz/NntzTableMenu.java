package com.nanatsu.nntz;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.ResultContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.Level;

import java.util.Optional;

/**
 * The 3x3 crafting GUI of the magic / holy table. It is the vanilla crafting menu (so the vanilla screen works on the client,
 * nothing to register there) that looks recipes up in this table's own recipe type instead of {@code minecraft:crafting}.
 */
public class NntzTableMenu extends CraftingMenu {
    private final ContainerLevelAccess access;
    private final Player owner;
    private final TableRecipe.Kind kind;

    public NntzTableMenu(int id, Inventory inventory, ContainerLevelAccess access, TableRecipe.Kind kind) {
        super(id, inventory, access);
        this.access = access;
        this.owner = inventory.player;
        this.kind = kind;
    }

    @Override
    public boolean stillValid(Player player) {
        return stillValid(access, player, kind == TableRecipe.Kind.MAGIC ? NntzMod.MAGIC_TABLE.get() : NntzMod.HOLY_TABLE.get());
    }

    @Override
    public void slotsChanged(Container container) {
        access.execute((level, pos) -> refresh(level));
    }

    private void refresh(Level level) {
        if (level.isClientSide || !(owner instanceof ServerPlayer player)) return;
        // slot 0 is the result, slots 1..9 the grid (CraftingMenu keeps both containers private)
        ResultContainer result = (ResultContainer) getSlot(0).container;
        CraftingContainer grid = (CraftingContainer) getSlot(1).container;
        CraftingInput input = grid.asCraftInput();

        ItemStack out = ItemStack.EMPTY;
        RecipeHolder<TableRecipe> used = null;
        if (NntzConfig.craftsEnabled()) {
            Optional<RecipeHolder<TableRecipe>> found = level.getRecipeManager().getRecipeFor(TableRecipe.type(kind), input, level);
            if (found.isPresent()) {
                ItemStack assembled = found.get().value().assemble(input, level.registryAccess());
                if (assembled.isItemEnabled(level.enabledFeatures())) {
                    out = assembled;
                    used = found.get();
                }
            }
        }
        result.setItem(0, out);
        result.setRecipeUsed(used);
        setRemoteSlot(0, out);
        player.connection.send(new ClientboundContainerSetSlotPacket(containerId, incrementStateId(), 0, out));
    }
}

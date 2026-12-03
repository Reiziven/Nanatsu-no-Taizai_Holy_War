package com.nanatsu.nntz;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Eternal Light: a player in a goddess-clan form of Angel rank or above (same rule as the Holy Ark: holy clan, form rank GREATER
 * or above, editable in the config) can switch on a light around itself (Alt + scroll to pick "Eternal Light", Alt + left click to
 * toggle). No cooldown: it stays on until switched off or the form ends. It is a light-emitting (invisible) block that follows the player and is removed as soon as the player moves on,
 * leaves the form, dies or logs out.
 */
@EventBusSubscriber(modid = NntzMod.MODID)
public final class NntzEternalLight {
    private NntzEternalLight() {}

    private static final int LIGHT_LEVEL = 15;

    private record Spot(ResourceKey<Level> dimension, BlockPos pos) {}

    private static final Map<UUID, Spot> SPOTS = new HashMap<>();

    public static boolean hasLight(NntzFormDefs.Form form) {
        return form != null && NntzClan.clanOf(form) == NntzClan.Clan.HOLY && NntzConfig.formRank(form).atLeast(NntzRank.GREATER);
    }

    private static final String ON_KEY = "nntz_eternal_light";

    public static boolean isOn(Player p) {
        return p.getPersistentData().getBoolean(ON_KEY);
    }

    /** Alt + left click: switches the light on or off. No cooldown. */
    public static void toggle(ServerPlayer player) {
        boolean on = !isOn(player);
        player.getPersistentData().putBoolean(ON_KEY, on);
        player.displayClientMessage(net.minecraft.network.chat.Component.translatable(on ? "message.nntz.eternal_light_on" : "message.nntz.eternal_light_off"), true);
        if (!on) remove(player.getServer(), player.getUUID());
    }

    private static boolean active(Player p) {
        return p.isAlive() && !p.isSpectator() && isOn(p) && hasLight(NntzForms.current(p));
    }

    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.side.isClient()) return;
        Player p = event.player;
        if (!(p instanceof ServerPlayer player) || !(player.level() instanceof ServerLevel level)) return;
        if (!active(player)) {
            remove(player.getServer(), player.getUUID());
            return;
        }
        BlockPos target = findSpot(level, player);
        Spot old = SPOTS.get(player.getUUID());
        if (target == null) {
            remove(player.getServer(), player.getUUID());
            return;
        }
        if (old != null && old.dimension().equals(level.dimension()) && old.pos().equals(target)
                && level.getBlockState(target).is(Blocks.LIGHT)) return; // already there
        remove(player.getServer(), player.getUUID());
        boolean water = level.getFluidState(target).is(Fluids.WATER);
        level.setBlock(target, Blocks.LIGHT.defaultBlockState()
                .setValue(LightBlock.LEVEL, LIGHT_LEVEL)
                .setValue(LightBlock.WATERLOGGED, water), 3);
        SPOTS.put(player.getUUID(), new Spot(level.dimension(), target));
    }

    /** Chest height first, then the feet, then the head: the first block that is air or still water. */
    private static BlockPos findSpot(ServerLevel level, Player p) {
        BlockPos[] tries = {
                BlockPos.containing(p.getX(), p.getY() + p.getBbHeight() * 0.6D, p.getZ()),
                p.blockPosition(),
                BlockPos.containing(p.getEyePosition())};
        for (BlockPos pos : tries) {
            BlockState state = level.getBlockState(pos);
            if (state.isAir() || state.is(Blocks.LIGHT) && SPOTS.containsValue(new Spot(level.dimension(), pos))
                    || state.is(Blocks.WATER) && state.getFluidState().isSource()) return pos;
        }
        return null;
    }

    private static void remove(MinecraftServer server, UUID id) {
        Spot spot = SPOTS.remove(id);
        if (spot == null || server == null) return;
        ServerLevel level = server.getLevel(spot.dimension());
        if (level == null || !level.isLoaded(spot.pos())) return;
        BlockState state = level.getBlockState(spot.pos());
        if (!state.is(Blocks.LIGHT)) return; // someone built over it
        level.setBlock(spot.pos(), state.getValue(LightBlock.WATERLOGGED)
                ? Blocks.WATER.defaultBlockState() : Blocks.AIR.defaultBlockState(), 3);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) remove(p.getServer(), p.getUUID());
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        for (UUID id : java.util.List.copyOf(SPOTS.keySet())) remove(event.getServer(), id);
    }
}

package com.nanatsu.nntz;

import net.minecraft.world.entity.player.Player;

/**
 * Per-ability cooldowns of a player, keyed by ability. Only the SAME ability shares a cooldown (e.g. the Full Counter of any sword
 * and of any form); different abilities never block each other. Stored as the game time at which the cooldown ends.
 */
public final class NntzCooldown {
    private NntzCooldown() {}

    private static final String PREFIX = "nntz_cd_";

    public static boolean active(Player player, String key) {
        return player.getPersistentData().getLong(PREFIX + key) > player.level().getGameTime();
    }

    public static void start(Player player, String key, int ticks) {
        player.getPersistentData().putLong(PREFIX + key, player.level().getGameTime() + ticks);
    }
}

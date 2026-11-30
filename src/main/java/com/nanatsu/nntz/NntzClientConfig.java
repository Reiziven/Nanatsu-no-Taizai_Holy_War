package com.nanatsu.nntz;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * Client config (config/nntz-client.toml): purely visual options, every player can tune them for themselves.
 * The ambient aura is drawn on the client only, so it costs the server nothing.
 */
public final class NntzClientConfig {
    private NntzClientConfig() {
    }

    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.BooleanValue AURA_ENABLED;
    public static final ModConfigSpec.DoubleValue AURA_DENSITY;
    public static final ModConfigSpec.BooleanValue AURA_HALO;
    public static final ModConfigSpec.BooleanValue AURA_FORMS;
    public static final ModConfigSpec.IntValue AURA_DISTANCE;

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        b.comment("Ambient aura: slow blinking sparkles around the strong beings (angels, demons, commandments...).").push("aura");
        AURA_ENABLED = b.comment("Master switch for the aura.").define("enabled", true);
        AURA_DENSITY = b.comment("How many sparkles. 1.0 = default, 0.5 = half, 2.0 = double.")
                .defineInRange("density", 1.0D, 0.0D, 4.0D);
        AURA_FORMS = b.comment("Aura around transformed players.").define("forms", true);
        AURA_HALO = b.comment("Slowly rotating ring of sparkles above the head of angels.").define("halo", true);
        AURA_DISTANCE = b.comment("Only draw the aura of beings closer than this many blocks (the game never draws particles beyond 32).")
                .defineInRange("distance", 32, 8, 32);
        b.pop();
        SPEC = b.build();
    }
}

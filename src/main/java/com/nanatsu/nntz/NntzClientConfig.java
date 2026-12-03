package com.nanatsu.nntz;

import net.minecraftforge.common.ForgeConfigSpec;

/**
 * Client config (config/nntz-client.toml): purely visual options, every player can tune them for themselves.
 * The ambient aura is drawn on the client only, so it costs the server nothing.
 */
public final class NntzClientConfig {
    private NntzClientConfig() {
    }

    public static final ForgeConfigSpec SPEC;
    public static final ForgeConfigSpec.BooleanValue AURA_ENABLED;
    public static final ForgeConfigSpec.DoubleValue AURA_DENSITY;
    public static final ForgeConfigSpec.BooleanValue AURA_HALO;
    public static final ForgeConfigSpec.BooleanValue AURA_FORMS;
    public static final ForgeConfigSpec.IntValue AURA_DISTANCE;
    public static final ForgeConfigSpec.BooleanValue FORM_EYES;
    public static final ForgeConfigSpec.BooleanValue BARRIER_SEE_INSIDE;
    public static final ForgeConfigSpec.BooleanValue BARRIER_SEE_OUTSIDE;

    static {
        ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();
        b.comment("Ambient aura: slow blinking sparkles around the strong beings (angels, demons, commandments...).").push("aura");
        AURA_ENABLED = b.comment("Master switch for the aura.").define("enabled", true);
        AURA_DENSITY = b.comment("How many sparkles. 1.0 = default, 0.5 = half, 2.0 = double.")
                .defineInRange("density", 1.0D, 0.0D, 4.0D);
        AURA_FORMS = b.comment("Aura around transformed players.").define("forms", true);
        AURA_HALO = b.comment("Slowly rotating ring of sparkles above the head of angels.").define("halo", true);
        AURA_DISTANCE = b.comment("Only draw the aura of beings closer than this many blocks (the game never draws particles beyond 32).")
                .defineInRange("distance", 32, 8, 32);
        b.pop();
        b.comment("Look of the transformation models drawn on players.").push("transformations");
        FORM_EYES = b.comment("Draw the eye models of transformations (demon / angel / fairy eyes...). They are not perfect and can be",
                        "bigger than your skin's own eyes: set to false to keep only your own eyes. Applies to every player you see.",
                        "(Eyes and marks are never drawn on your own player in first person, whatever this says.)")
                .define("eyes", true);
        b.pop();
        b.comment("Holy Barrier look (only changes what you see; the barrier works the same either way).").push("holyBarrier");
        BARRIER_SEE_INSIDE = b.comment("Draw the barrier while the camera is inside the sphere (true = you see the wall of light from inside).")
                .define("seeFromInside", false);
        BARRIER_SEE_OUTSIDE = b.comment("Draw the barrier while the camera is outside the sphere.")
                .define("seeFromOutside", true);
        b.pop();
        SPEC = b.build();
    }
}

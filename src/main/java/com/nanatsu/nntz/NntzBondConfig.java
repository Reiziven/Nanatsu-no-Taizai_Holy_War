package com.nanatsu.nntz;

import net.minecraftforge.common.ForgeConfigSpec;

/**
 * Config of the servant and guardian angel systems (config/nntz-bonds.toml). Kept apart from {@link NntzConfig} so the big generated
 * file stays untouched. Values may only be read once the config is loaded (always true at runtime, never in a static initializer).
 */
public final class NntzBondConfig {
    private NntzBondConfig() {}

    public static final ForgeConfigSpec SPEC;

    // ---- servants
    public static final ForgeConfigSpec.BooleanValue SERVANTS_ENABLED;
    public static final ForgeConfigSpec.BooleanValue ALLOW_CONTRACT;
    public static final ForgeConfigSpec.IntValue MAX_BONDED;
    public static final ForgeConfigSpec.IntValue MAX_ACTIVE;
    public static final ForgeConfigSpec.IntValue SUMMON_COOLDOWN;
    public static final ForgeConfigSpec.IntValue FALLEN_SECONDS;
    public static final ForgeConfigSpec.IntValue TAME_SECONDS;
    public static final ForgeConfigSpec.IntValue MAX_LEVEL;
    public static final ForgeConfigSpec.DoubleValue LEVEL_BONUS;
    public static final ForgeConfigSpec.BooleanValue FRIENDLY_FIRE_PROTECTION;

    // ---- guardian angel
    public static final ForgeConfigSpec.BooleanValue GUARDIAN_ENABLED;
    public static final ForgeConfigSpec.DoubleValue GUARDIAN_AEGIS;
    public static final ForgeConfigSpec.IntValue INTERVENTION_COOLDOWN;
    public static final ForgeConfigSpec.IntValue VOID_COOLDOWN;
    public static final ForgeConfigSpec.IntValue PRAYER_COOLDOWN;
    public static final ForgeConfigSpec.DoubleValue RETRIBUTION_DAMAGE;

    static {
        ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();
        b.comment("Servants: bonded beings you can summon at any time (/servant ...)").push("servants");
        SERVANTS_ENABLED = b.comment("Master switch of the servant system.").define("enabled", true);
        ALLOW_CONTRACT = b.comment("true = a player may forge a pact with /servant contract (no wild being needed). false = taming only (/servant tame) or an admin grant.")
                .define("allowContract", true);
        MAX_BONDED = b.comment("How many servants one player can be bonded to.").defineInRange("maxBonded", 6, 1, 64);
        MAX_ACTIVE = b.comment("How many servants can be out at the same time.").defineInRange("maxActive", 3, 1, 16);
        SUMMON_COOLDOWN = b.comment("Seconds before the same servant can be summoned again after a manual summon.").defineInRange("summonCooldownSeconds", 5, 0, 3600);
        FALLEN_SECONDS = b.comment("Seconds a servant that was slain needs before it can come back (beings that cannot be slain never need it).").defineInRange("fallenSeconds", 300, 0, 86400);
        TAME_SECONDS = b.comment("Seconds the taming oath takes (you must stand still next to the being).").defineInRange("tameSeconds", 5, 1, 120);
        MAX_LEVEL = b.comment("Highest bond level of a servant.").defineInRange("maxLevel", 10, 1, 100);
        LEVEL_BONUS = b.comment("Max health and attack gained per bond level (0.06 = +6% each).").defineInRange("levelBonus", 0.06D, 0.0D, 1.0D);
        FRIENDLY_FIRE_PROTECTION = b.comment("No friendly fire: you, your servants, your guardian angel and your sword clones can never hurt each other.")
                .define("noFriendlyFire", true);
        b.pop();
        b.comment("Guardian angel: protects players that are NOT in a transformation (/guardian ...)").push("guardian");
        GUARDIAN_ENABLED = b.comment("Master switch of the guardian angel system.").define("enabled", true);
        GUARDIAN_AEGIS = b.comment("Base share of incoming damage the guardian absorbs (0.10 = 10% less). Creed and devotion add to it, never above 45%.")
                .defineInRange("aegis", 0.10D, 0.0D, 0.45D);
        INTERVENTION_COOLDOWN = b.comment("Seconds between two Divine Interventions (the guardian cancels a lethal hit). Devotion shortens it by 30s per level, never below 120s.")
                .defineInRange("interventionCooldownSeconds", 600, 30, 86400);
        VOID_COOLDOWN = b.comment("Seconds between two Void Graspings (the guardian catches you when you fall out of the world).").defineInRange("voidCooldownSeconds", 60, 0, 3600);
        PRAYER_COOLDOWN = b.comment("Seconds between two prayers (/guardian pray).").defineInRange("prayerCooldownSeconds", 300, 0, 86400);
        RETRIBUTION_DAMAGE = b.comment("Base damage of the guardian's retribution against whatever hits you (Cherub x1, Warden x2, Seraph none). Grows with devotion.")
                .defineInRange("retributionDamage", 6.0D, 0.0D, 10000.0D);
        b.pop();
        SPEC = b.build();
    }
}

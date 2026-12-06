package com.nanatsu.nntz;

import net.minecraftforge.common.ForgeConfigSpec;

import java.util.function.Supplier;

/** Guardian angel options (config/nntz-angel.toml, server side). */
public final class NntzAngelConfig {
    private NntzAngelConfig() {}

    public static final ForgeConfigSpec SPEC;
    private static final ForgeConfigSpec.BooleanValue ENABLED;
    private static final ForgeConfigSpec.IntValue UNLOCK_LEVEL;
    private static final ForgeConfigSpec.IntValue UNLOCK_COST;
    private static final ForgeConfigSpec.IntValue PRAYER_COOLDOWN;
    private static final ForgeConfigSpec.IntValue FATAL_COOLDOWN;
    private static final ForgeConfigSpec.IntValue APPEAR_COOLDOWN;
    private static final ForgeConfigSpec.IntValue STAY_SECONDS;
    private static final ForgeConfigSpec.IntValue REDIRECT_MIN_BOND;
    private static final ForgeConfigSpec.IntValue BARRIER_SECONDS;
    private static final ForgeConfigSpec.BooleanValue CAN_REFUSE;
    private static final ForgeConfigSpec.IntValue REDIRECT_PERCENT;
    private static final ForgeConfigSpec.IntValue SAVE_INVULNERABLE_SECONDS;
    private static final ForgeConfigSpec.ConfigValue<java.util.List<? extends Integer>> SUMMON_STAY_SECONDS;
    private static final ForgeConfigSpec.BooleanValue MAX_BOND_FOREVER;
    private static final ForgeConfigSpec.IntValue MAX_BOND_STAY_SECONDS;
    private static final ForgeConfigSpec.ConfigValue<String> PRAY_BANISH_LIST;
    private static final ForgeConfigSpec.IntValue PRAY_BANISH_RADIUS;
    private static final java.util.List<Integer> DEFAULT_SUMMON_STAY = java.util.List.of(60, 180, 300, 600, 900);

    static {
        ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();
        b.comment("Guardian angel (press H, rebindable in Controls): an angel that watches over you, appears in critical moments,",
                "catches you from fatal blows and grows closer to you (bond level 0-5).").push("guardianAngel");
        ENABLED = b.comment("Master switch. false = no menu actions, no interventions.").define("enabled", true);
        UNLOCK_LEVEL = b.comment("XP level needed to unlock the Archangel Furriel (furriel_end) as your guardian. Unlocked once, for good.")
                .defineInRange("archangelUnlockLevel", 60, 0, 10000);
        UNLOCK_COST = b.comment("XP levels consumed when unlocking the Archangel (0 = the level is only a requirement).")
                .defineInRange("archangelUnlockCostLevels", 0, 0, 10000);
        PRAYER_COOLDOWN = b.comment("Seconds between two prayers.").defineInRange("prayerCooldownSeconds", 300, 0, 86400);
        FATAL_COOLDOWN = b.comment("Base seconds before she can catch you from a fatal blow again (shrinks as the bond grows).")
                .defineInRange("fatalCooldownSeconds", 300, 10, 86400);
        APPEAR_COOLDOWN = b.comment("Base seconds between two appearances she decides on herself in critical moments (shrinks as the bond grows).")
                .defineInRange("appearCooldownSeconds", 120, 10, 86400);
        STAY_SECONDS = b.comment("Base seconds she stays after an intervention (extended while you are still in danger).")
                .defineInRange("staySeconds", 25, 5, 600);
        REDIRECT_MIN_BOND = b.comment("Bond level from which she takes big hits in your place (the damage is cancelled on you and dealt to her).")
                .defineInRange("redirectMinBond", 2, 0, 5);
        REDIRECT_PERCENT = b.comment("While she is standing next to you (bond level >= redirectMinBond), this percent of every hit an enemy lands on you is cancelled",
                        "on you and dealt to her instead. 100 = you are untouchable (no damage, no hurt animation, no knockback), 50 = you take half, 0 = off.")
                .defineInRange("redirectPercent", 100, 0, 100);
        SAVE_INVULNERABLE_SECONDS = b.comment("After she saves you from a fatal blow (or from the void) you cannot be hurt for this many seconds. 0 = off.")
                .defineInRange("invulnerableAfterSaveSeconds", 10, 0, 600);
        SUMMON_STAY_SECONDS = b.comment("How long she stays after you ask her to come (menu), per bond level 0 to 4, in seconds.",
                        "Default: 60 / 180 / 300 / 600 / 900 = 1 / 3 / 5 / 10 / 15 minutes. Bond level 5 is set by the two options below.")
                .defineList("summonStaySeconds", DEFAULT_SUMMON_STAY, o -> o instanceof Integer i && i >= 1);
        MAX_BOND_FOREVER = b.comment("true = at bond level 5 she stays until you send her away. false = she leaves after maxBondStaySeconds like at the other levels.")
                .define("maxBondStaysForever", true);
        MAX_BOND_STAY_SECONDS = b.comment("Bond level 5 stay, in seconds, when maxBondStaysForever is false (1200 = 20 minutes).")
                .defineInRange("maxBondStaySeconds", 1200, 1, 86400);
        PRAY_BANISH_LIST = b.comment("Only works when [biblical] enabled is true. Praying also makes these entities disappear (horror entities), within prayBanishRadius.",
                        "Comma separated entity ids. \"modid:name\" = that entity, \"modid:*\" (or \"modid*\") = every entity of that mod. * works anywhere (e.g. \"scary:*_stalker\").",
                        "Players and nntz beings are never removed. Empty = nothing.")
                .define("prayBanishEntities", "");
        PRAY_BANISH_RADIUS = b.comment("How far around you (blocks) a prayer looks for the entities of prayBanishEntities.")
                .defineInRange("prayBanishRadius", 128, 8, 512);
        BARRIER_SECONDS = b.comment("How long the Holy Barrier she raises for you lasts.").defineInRange("barrierSeconds", 30, 5, 3600);
        CAN_REFUSE = b.comment("true = a guardian angel may refuse to come or to leave (a servant never does). false = she always obeys.")
                .define("canRefuse", true);
        b.pop();
        SPEC = b.build();
    }

    private static <T> T safe(Supplier<T> s, T fallback) {
        try {
            return s.get();
        } catch (IllegalStateException notLoadedYet) {
            return fallback;
        }
    }

    public static boolean enabled() { return safe(ENABLED::get, true); }
    public static int unlockLevel() { return safe(UNLOCK_LEVEL::get, 60); }
    public static int unlockCost() { return safe(UNLOCK_COST::get, 0); }
    public static int prayerCooldownTicks() { return safe(PRAYER_COOLDOWN::get, 300) * 20; }
    public static int fatalCooldownTicks() { return safe(FATAL_COOLDOWN::get, 300) * 20; }
    public static int appearCooldownTicks() { return safe(APPEAR_COOLDOWN::get, 120) * 20; }
    public static int stayTicks() { return safe(STAY_SECONDS::get, 25) * 20; }
    public static int redirectMinBond() { return safe(REDIRECT_MIN_BOND::get, 2); }
    public static int barrierTicks() { return safe(BARRIER_SECONDS::get, 30) * 20; }
    public static boolean canRefuse() { return safe(CAN_REFUSE::get, true); }
    public static int redirectPercent() { return safe(REDIRECT_PERCENT::get, 100); }
    public static int saveInvulnerableTicks() { return safe(SAVE_INVULNERABLE_SECONDS::get, 10) * 20; }
    public static int prayBanishRadius() { return safe(PRAY_BANISH_RADIUS::get, 128); }
    public static String prayBanishList() { return safe(PRAY_BANISH_LIST::get, ""); }

    /** Ticks she stays after being asked to come at this bond level, or -1 for "until sent away". */
    public static long summonStayTicks(int level) {
        if (level >= 5) return safe(MAX_BOND_FOREVER::get, true) ? -1L : safe(MAX_BOND_STAY_SECONDS::get, 1200) * 20L;
        java.util.List<? extends Integer> l = safe(SUMMON_STAY_SECONDS::get, DEFAULT_SUMMON_STAY);
        int sec = level >= 0 && level < l.size() ? l.get(level) : DEFAULT_SUMMON_STAY.get(Math.max(0, Math.min(level, 4)));
        return sec * 20L;
    }

    /** True when {@code id} (e.g. "somemod:ghost") is in the prayBanishEntities list. */
    public static boolean banishes(String id) {
        for (String raw : prayBanishList().split(",")) {
            String t = raw.trim().toLowerCase(java.util.Locale.ROOT);
            if (t.isEmpty()) continue;
            if (t.indexOf('*') < 0) {
                if (t.equals(id)) return true;
                continue;
            }
            StringBuilder re = new StringBuilder();
            String[] parts = t.split("\\*", -1);
            for (int i = 0; i < parts.length; i++) {
                if (i > 0) re.append(".*");
                if (!parts[i].isEmpty()) re.append(java.util.regex.Pattern.quote(parts[i]));
            }
            try {
                if (id.matches(re.toString())) return true;
            } catch (java.util.regex.PatternSyntaxException ignored) {
                // bad entry: skipped
            }
        }
        return false;
    }
}

package com.nanatsu.nntz;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.player.Player;

/**
 * What the game remembers about a player's guardian angel: bond, whether they have prayed, which angel they chose, her role and
 * the ability switches. Lives in the player's persistent data (copied over on death, see {@link NntzGuardianAngel}).
 */
public final class NntzAngelData {
    private NntzAngelData() {}

    static final String ROOT = "nntz_angel";

    /** Bond points needed for bond level 0..5. */
    public static final int[] THRESHOLDS = {0, 100, 300, 700, 1400, 2500};
    public static final int MAX_LEVEL = THRESHOLDS.length - 1;

    public static final String FURRIEL = "furriel";
    public static final String FURRIEL_END = "furriel_end";

    /** Her abilities. {@code remote} ones work without her being there (she is watching you). */
    public enum Ability {
        HEAL("heal", 2, 600, true),
        BLESS("bless", 2, 1200, true),
        BARRIER("barrier", 2, 2400, false),
        PILLAR("pillar", 3, 1800, false),
        CIRCLE("circle", 4, 3000, false),
        ARK("ark", 3, 1800, false);

        public final String id;
        public final int minBond;
        public final int cooldownTicks;
        public final boolean remote;

        Ability(String id, int minBond, int cooldownTicks, boolean remote) {
            this.id = id;
            this.minBond = minBond;
            this.cooldownTicks = cooldownTicks;
            this.remote = remote;
        }
    }

    public static final Ability[] ABILITIES = Ability.values();
    public static final int ALL_MASK = (1 << ABILITIES.length) - 1;

    // ------------------------------------------------------------------ bond maths (both sides)
    public static int levelOf(int bond) {
        int level = 0;
        for (int i = 0; i < THRESHOLDS.length; i++) if (bond >= THRESHOLDS[i]) level = i;
        return level;
    }

    // ------------------------------------------------------------------ storage
    /** For writing: creates the compound the first time. */
    static CompoundTag tag(Player p) {
        CompoundTag root = p.getPersistentData();
        if (!root.contains(ROOT, 10)) root.put(ROOT, new CompoundTag());
        return root.getCompound(ROOT);
    }

    /** For reading: never touches the player's data, so players who never use the angel get no extra tag. */
    private static CompoundTag view(Player p) {
        CompoundTag root = p.getPersistentData();
        return root.contains(ROOT, 10) ? root.getCompound(ROOT) : new CompoundTag();
    }

    public static int bond(Player p) { return view(p).getInt("bond"); }
    public static int level(Player p) { return levelOf(bond(p)); }
    public static void addBond(Player p, int amount) {
        CompoundTag t = tag(p);
        t.putInt("bond", Math.max(0, Math.min(THRESHOLDS[MAX_LEVEL] + 5000, t.getInt("bond") + amount)));
    }
    public static void setBond(Player p, int value) { tag(p).putInt("bond", Math.max(0, value)); }

    public static boolean prayed(Player p) { return view(p).getBoolean("prayed"); }
    public static void setPrayed(Player p, boolean v) { tag(p).putBoolean("prayed", v); }

    public static boolean archangelUnlocked(Player p) { return view(p).getBoolean("end_unlocked"); }
    public static void setArchangelUnlocked(Player p, boolean v) { tag(p).putBoolean("end_unlocked", v); }

    /** The angel that watches over this player: Furriel, or the Archangel once unlocked and chosen. */
    public static String variant(Player p) {
        CompoundTag t = view(p);
        return t.getBoolean("end_unlocked") && t.getBoolean("end_chosen") ? FURRIEL_END : FURRIEL;
    }
    public static void chooseArchangel(Player p, boolean v) { tag(p).putBoolean("end_chosen", v); }

    /** false = guardian (decides for herself), true = servant (obeys, but only acts when told to). */
    public static boolean servant(Player p) { return view(p).getBoolean("servant"); }
    public static void setServant(Player p, boolean v) { tag(p).putBoolean("servant", v); }

    /** Master switch of her own initiative (interventions, catching, taking hits). Default on. */
    public static boolean auto(Player p) {
        CompoundTag t = view(p);
        return !t.contains("auto") || t.getBoolean("auto");
    }
    public static void setAuto(Player p, boolean v) { tag(p).putBoolean("auto", v); }

    /** Abilities she may use on her own. Default: all. */
    public static int autoMask(Player p) {
        CompoundTag t = view(p);
        return t.contains("auto_mask") ? t.getInt("auto_mask") : ALL_MASK;
    }
    public static void setAutoMask(Player p, int mask) { tag(p).putInt("auto_mask", mask & ALL_MASK); }

    public static long until(Player p, String key) { return view(p).getLong(key); }
    public static void setUntil(Player p, String key, long gameTime) { tag(p).putLong(key, gameTime); }

    public static String cooldownKey(Ability a) { return "cd_" + a.id; }

    /** Copies the data of a dead player over to the new body. */
    static void copy(Player from, Player to) {
        if (from.getPersistentData().contains(ROOT, 10)) {
            to.getPersistentData().put(ROOT, from.getPersistentData().getCompound(ROOT).copy());
        }
    }
}

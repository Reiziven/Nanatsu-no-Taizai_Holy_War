package com.nanatsu.nntz;

import net.minecraftforge.common.ForgeConfigSpec;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Common config (config/nntz-common.toml).
 * <ul>
 *   <li>{@code clothesEnchantable}: whether the clothes / boss leggings accept enchantments (enchanting table, anvil, books).</li>
 *   <li>{@code craftsEnabled}: the addon's crafting tree (mana, fabrics, clothes, sword parts, transformations, eggs, the two
 *       tables, mana ore). When false the recipes are not loaded, mana ore does not generate or drop, and nntz mobs drop no loot
 *       at all, so none of it can be obtained in survival (creative / commands still work).</li>
 * </ul>
 * Recipes and world generation are decided when data packs load: restart the world (or /reload) after changing craftsEnabled.
 */
public final class NntzConfig {
    private NntzConfig() {}

    public static final ForgeConfigSpec SPEC;
    public static final ForgeConfigSpec.BooleanValue CLOTHES_ENCHANTABLE;
    public static final ForgeConfigSpec.BooleanValue CRAFTS_ENABLED;
    public static final ForgeConfigSpec.BooleanValue NATURAL_SPAWNING;
    public static final ForgeConfigSpec.DoubleValue SPAWN_DENSITY;
    public static final ForgeConfigSpec.DoubleValue OVERWORLD_DENSITY;
    public static final ForgeConfigSpec.BooleanValue TELEPORT_ENABLED;
    public static final ForgeConfigSpec.DoubleValue TELEPORT_MIN_HEALTH;
    public static final ForgeConfigSpec.IntValue TELEPORT_COOLDOWN;
    // ---- holy barrier (see NntzHolyBarrier)
    public static final ForgeConfigSpec.DoubleValue PORTAL_SIZE;
    public static final ForgeConfigSpec.BooleanValue HOLY_PORTAL_WITHOUT_AETHER;
    public static final ForgeConfigSpec.DoubleValue BARRIER_RADIUS;
    public static final ForgeConfigSpec.IntValue BARRIER_DURATION;
    public static final ForgeConfigSpec.IntValue BARRIER_COOLDOWN;
    public static final ForgeConfigSpec.BooleanValue BARRIER_FOLLOW;
    public static final ForgeConfigSpec.BooleanValue BARRIER_BLOCK_SPAWNS;
    public static final ForgeConfigSpec.BooleanValue BARRIER_TELEPORT;
    public static final ForgeConfigSpec.DoubleValue BARRIER_PUSH_DISTANCE;
    public static final ForgeConfigSpec.IntValue BARRIER_CHECK_TICKS;
    public static final ForgeConfigSpec.ConfigValue<String> BARRIER_FORMS;
    public static final ForgeConfigSpec.ConfigValue<String> BARRIER_EXEMPT;
    // ---- biblical ranks (see NntzRank / NntzDivine)
    /** Who can hurt a GREATER being. */
    public enum HurtPolicy { NOBODY, SUPREME_ONLY, GREATER_AND_ABOVE, ANY_NNTZ }
    /** How a foreign entity is removed once a ranked being has hit it enough times (see NntzErase). */
    public enum EraseMode { DISCARD, FORCE, ERASE }

    public static final ForgeConfigSpec.BooleanValue BIBLICAL_ENABLED;
    public static final ForgeConfigSpec.DoubleValue LESSER_MIN_DAMAGE;
    public static final ForgeConfigSpec.BooleanValue LESSER_BLOCK_KILL;
    public static final ForgeConfigSpec.EnumValue<HurtPolicy> GREATER_HURT_BY;
    public static final ForgeConfigSpec.BooleanValue GREATER_ANCHORED;
    public static final ForgeConfigSpec.BooleanValue SUPREME_ANCHORED;
    public static final ForgeConfigSpec.EnumValue<HurtPolicy> SUPREME_HURT_BY;
    public static final ForgeConfigSpec.IntValue GREATER_ERASE_HITS;
    public static final ForgeConfigSpec.IntValue SUPREME_ERASE_HITS;
    public static final ForgeConfigSpec.BooleanValue KEEP_LOADED;
    public static final ForgeConfigSpec.BooleanValue FORM_PROTECT;
    public static final ForgeConfigSpec.IntValue FORM_ERASE_HITS;
    /** One rank per transformation, keyed by form id. */
    public static final Map<String, ForgeConfigSpec.EnumValue<NntzRank>> FORM_RANKS = new LinkedHashMap<>();
    public static final ForgeConfigSpec.EnumValue<EraseMode> ERASE_MODE;
    public static final ForgeConfigSpec.EnumValue<EraseMode> SUPREME_ERASE_MODE;
    public static final ForgeConfigSpec.BooleanValue ERASE_ESCALATE;
    public static final ForgeConfigSpec.IntValue ANTI_RESPAWN_TICKS;
    public static final ForgeConfigSpec.BooleanValue THREAT_ENABLED;
    public static final ForgeConfigSpec.IntValue THREAT_SECONDS;
    public static final ForgeConfigSpec.IntValue THREAT_RADIUS;
    public static final ForgeConfigSpec.ConfigValue<String> ERASE_BLACKLIST;
    public static final ForgeConfigSpec.ConfigValue<String> MID_ENTITIES;
    public static final ForgeConfigSpec.IntValue MID_ERASE_HITS;
    public static final ForgeConfigSpec.BooleanValue HEALTH_GUARD_LESSER;
    public static final ForgeConfigSpec.BooleanValue HEALTH_GUARD_GREATER;
    public static final ForgeConfigSpec.BooleanValue HEALTH_GUARD_SUPREME;
    public static final ForgeConfigSpec.IntValue GUARDIAN_INTERVAL;
    /** One rank per walking mob, keyed by registry name. */
    public static final Map<String, ForgeConfigSpec.EnumValue<NntzRank>> RANKS = new LinkedHashMap<>();

    /** One template per spawnable mob, keyed by registry name. */
    public static final Map<String, ForgeConfigSpec.EnumValue<NntzSpawns.Template>> SPAWN_TEMPLATES = new LinkedHashMap<>();

    /** Multipliers of one mob (or the global ones that apply to all of them). 1.0 = unchanged. */
    public record Mult(ForgeConfigSpec.DoubleValue health, ForgeConfigSpec.DoubleValue damage,
                       ForgeConfigSpec.DoubleValue speed, ForgeConfigSpec.DoubleValue regen) {}

    public static final Mult GLOBAL_MULT;
    public static final Map<String, Mult> MOB_MULTS = new LinkedHashMap<>();

    private static Mult defineMult(ForgeConfigSpec.Builder b) {
        return new Mult(
                b.comment("Effective health: incoming damage is divided by this (2.0 = takes half the damage). Max health itself is not changed.")
                        .defineInRange("health", 1.0D, 0.01D, 100.0D),
                b.comment("Damage dealt (melee and projectiles).").defineInRange("damage", 1.0D, 0.0D, 100.0D),
                b.comment("Movement speed.").defineInRange("speed", 1.0D, 0.0D, 10.0D),
                b.comment("Regeneration speed (0 = no regeneration).").defineInRange("regen", 1.0D, 0.0D, 100.0D));
    }

    static {
        ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();
        CLOTHES_ENCHANTABLE = b
                .comment("Can the clothes (and boss leggings) be enchanted? Applies to the enchanting table, anvil and books.")
                .define("clothesEnchantable", false);
        CRAFTS_ENABLED = b
                .comment("Enable the addon's crafts (mana, fabrics, clothes, sword parts, transformations, spawn eggs, magic/holy table, mana ore).",
                        "If false: no recipes, no mana ore, and nntz entities drop NO loot, so nothing from the mod can be obtained in survival.",
                        "Needs a world restart (or /reload) to take effect.")
                .define("craftsEnabled", true);
        b.push("teleport");
        TELEPORT_ENABLED = b.comment("Strong mobs (max health >= minHealth) teleport next to their target only to reach it: when it is far away, when there is no path",
                "to it, or when they are stuck while being hit. No random teleports and no teleport on hit.").define("enabled", true);
        TELEPORT_MIN_HEALTH = b.comment("Minimum max health to be able to teleport (2000 = Arthur and above; the holy knights are below).")
                .defineInRange("minHealth", 2000.0D, 0.0D, 1000000.0D);
        TELEPORT_COOLDOWN = b.comment("Minimum ticks between two teleports of the same mob (20 ticks = 1 second).")
                .defineInRange("cooldownTicks", 40, 5, 6000);
        b.pop();
        b.comment("Dark Portal / Holy Portal (Alt + scroll to pick them, Alt + left click to open). Applies to portals opened after the change.").push("portal");
        PORTAL_SIZE = b.comment("Size of the portal: 1.0 = default (about 3.4 blocks wide, 4.2 tall). 2.0 = twice as big, 0.5 = half.")
                .defineInRange("sizeMultiplier", 1.0D, 0.5D, 8.0D);
        HOLY_PORTAL_WITHOUT_AETHER = b.comment("Holy Portal when the Aether mod is NOT installed. false (default) = the angels do not get the Holy Portal at all.",
                        "true = they get it anyway and it just takes them to the Overworld (from the Nether, the End...). Ignored when the Aether is installed.")
                .define("holyPortalWithoutAether", false);
        b.pop();
        b.comment("Holy Barrier: a giant sphere of holy light raised by the archangel / supreme deity forms (Alt + scroll to pick it, Alt + left click to raise or lower it).",
                "Hostile mobs cannot spawn inside it and the ones that get in are teleported just outside. nntz beings of rank GREATER and above",
                "are never blocked nor teleported. Changes apply to barriers that are already up.").push("holyBarrier");
        BARRIER_RADIUS = b.comment("Radius of the sphere, in blocks. Big values scan a lot of space: 128+ costs noticeable server time.")
                .defineInRange("radius", 32.0D, 4.0D, 256.0D);
        BARRIER_DURATION = b.comment("How long the barrier stays up, in seconds. 0 = until the caster lowers it, dies, logs out, changes dimension or leaves the form.")
                .defineInRange("durationSeconds", 300, 0, 86400);
        BARRIER_COOLDOWN = b.comment("Seconds before the ability can be used again. The cooldown starts when the barrier ends (shared with the swords' abilities).")
                .defineInRange("cooldownSeconds", 30, 0, 86400);
        BARRIER_FOLLOW = b.comment("true = the sphere moves with the caster. false = it stays where it was raised.")
                .define("followCaster", false);
        BARRIER_BLOCK_SPAWNS = b.comment("Hostile mobs cannot spawn inside the sphere (natural spawns, spawners, structures, raids, reinforcements...).",
                "Spawn eggs, commands and dispensers still work.").define("blockSpawns", true);
        BARRIER_TELEPORT = b.comment("Hostile mobs that are inside the sphere are teleported to just outside of it.")
                .define("teleportHostiles", true);
        BARRIER_PUSH_DISTANCE = b.comment("How far beyond the edge of the sphere (blocks) a teleported mob is put.")
                .defineInRange("teleportDistanceOutside", 6.0D, 1.0D, 64.0D);
        BARRIER_CHECK_TICKS = b.comment("How often (ticks) the sphere looks for hostile mobs inside it. 10 = twice per second.")
                .defineInRange("checkIntervalTicks", 10, 1, 200);
        BARRIER_FORMS = b.comment("Transformation ids that have the Holy Barrier, comma separated (ids as in [biblical.forms.ranks]).",
                "Default: the Ocean, Tornado, Sun and Flash archangel forms and the supreme deity (divindade).")
                .define("forms", "oceano,tornado,sol,flash,divindade");
        BARRIER_EXEMPT = b.comment("Extra entity type ids the barrier never blocks nor teleports, comma separated (e.g. \"minecraft:ender_dragon,minecraft:wither\").",
                "nntz beings of rank GREATER and above are always exempt, whatever is written here.")
                .define("exemptEntities", "");
        b.pop();
        b.comment("\"Biblically accurate\" beings: low demons / angels shrug off weak hits, greater ones are invulnerable, the supreme ones",
                "(archangels, commandments...) can neither die nor be removed from the world except at the hands of each other.",
                "Which mob has which rank is listed under [biblical.entities]; the values written there are only the defaults.").push("biblical");
        BIBLICAL_ENABLED = b.comment("Master switch. false = every nntz mob is a normal mortal mob again.")
                .define("enabled", false);
        b.comment("LESSER rank: low demons and angels.").push("lesser");
        LESSER_MIN_DAMAGE = b.comment("A single hit must do MORE than this to hurt a LESSER being; anything weaker is ignored.")
                .defineInRange("minDamage", 500.0D, 0.0D, 1.0E9D);
        LESSER_BLOCK_KILL = b.comment("true = /kill (and any other 'infinite damage') does not work on LESSER beings either.")
                .define("blockKillCommand", false);
        b.pop();
        b.comment("GREATER rank: invulnerable, /kill does nothing.").push("greater");
        GREATER_HURT_BY = b.comment("Who can still hurt (and kill) a GREATER being.",
                "NOBODY = truly invulnerable | SUPREME_ONLY | GREATER_AND_ABOVE = other greater / supreme beings | ANY_NNTZ = any nntz mob or transformed player (default).")
                .defineEnum("hurtBy", HurtPolicy.ANY_NNTZ);
        GREATER_ANCHORED = b.comment("true = a GREATER being also cannot be discarded / removed by commands or other mods (like SUPREME ones).")
                .define("anchored", false);
        GREATER_ERASE_HITS = b.comment("After this many hits on the same NON-nntz entity, a GREATER being erases it (see [biblical.erase]).",
                "-1 = never | 0 = INSTANTLY, as soon as the entity is its target or it touches it (to beat mobs that erase themselves on tick 1) | N = after N hits.")
                .defineInRange("eraseAfterHits", 3, -1, 1000);
        b.pop();
        b.comment("SUPREME rank: archangels, commandments, the demon king.").push("supreme");
        SUPREME_HURT_BY = b.comment("Who can hurt (and kill) a SUPREME being. ANY_NNTZ = any nntz mob or any player in a transformation (default);",
                "SUPREME_ONLY = only SUPREME beings / forms; NOBODY. Vanilla mobs, other mods and untransformed players never can.")
                .defineEnum("hurtBy", HurtPolicy.ANY_NNTZ);
        SUPREME_ANCHORED = b.comment("true = a SUPREME being cannot be removed from the world by any means (discard, /kill, /data, void, despawn,",
                "other mods' removal code...). It only goes away if another SUPREME being kills it.",
                "A guardian also puts it back if some code deletes it behind the game's back.")
                .define("anchored", true);
        b.comment("Players that are in an nntz transformation (form).").push("forms");
        FORM_PROTECT = b.comment("true = a transformed player cannot be hurt or die by anything except nntz mobs (damage, /kill, void, other mods...).")
                .define("protect", true);
        FORM_ERASE_HITS = b.comment("After this many hits on the same NON-nntz entity, a transformed player erases it (see [biblical.erase]).",
                "-1 = never | 0 = instantly on the first hit | N = after N hits. Players and nntz mobs are never erased.")
                .defineInRange("eraseAfterHits", 3, -1, 1000);
        b.comment("Rank of every transformation: decides what a player in that form can hurt. A SUPREME form can hurt SUPREME beings,",
                "a GREATER form (and above) can hurt GREATER beings, a LESSER form hurts like a normal player. NONE = normal.").push("ranks");
        for (NntzFormDefs.Form f : NntzFormDefs.ALL) {
            FORM_RANKS.put(f.id(), b.defineEnum(f.id(), NntzRank.defaultFor(f)));
        }
        b.pop(2);
        b.comment("Health anti-tamper, one switch per rank (only active while the biblical master switch is on): true = beings of that rank",
                "refuse health being written behind the game's back (true-damage mods that edit the synched health value / NBT directly,",
                "raw writes). Allowed hits, healing and the normal damage rules are not affected.").push("healthGuard");
        HEALTH_GUARD_LESSER = b.comment("LESSER beings.").define("lesser", false);
        HEALTH_GUARD_GREATER = b.comment("GREATER beings.").define("greater", false);
        HEALTH_GUARD_SUPREME = b.comment("SUPREME beings.").define("supreme", true);
        b.pop();
        KEEP_LOADED = b.comment("true = the chunks around every anchored being stay loaded and ticking even with no player nearby or in that",
                "dimension, so it never 'disappears' because its chunk unloaded. Costs a few loaded chunks per being; set false to save them.")
                .define("keepLoaded", true);
        SUPREME_ERASE_HITS = b.comment("After this many hits on the same NON-nntz entity, a SUPREME being erases it (see [biblical.erase]).",
                "-1 = never | 0 = INSTANTLY, as soon as the entity is its target or it touches it (to beat mobs that erase themselves on tick 1) | N = after N hits.")
                .defineInRange("eraseAfterHits", 0, -1, 1000);
        b.pop();
        b.comment("How a ranked being removes foreign (non-nntz) entities. Players and nntz mobs are never erased.").push("erase");
        ERASE_MODE = b.comment("DISCARD = plain entity.discard() (can be refused by the target).",
                "FORCE   = strong discard: bypasses the target's own remove()/discard() code and deletes it straight from the world's",
                "          entity storage, so it works on entities that refuse to disappear.",
                "ERASE   = strongest: FORCE + moves it far away, resends removal to the clients and blocks the same type from joining the",
                "          world again for 'antiRespawnTicks' (for mobs that respawn or recreate themselves).")
                .defineEnum("mode", EraseMode.FORCE);
        SUPREME_ERASE_MODE = b.comment("Same as 'mode', but only for SUPREME beings (GREATER beings and transformed players use 'mode').")
                .defineEnum("supremeMode", EraseMode.ERASE);
        ERASE_ESCALATE = b.comment("If the chosen mode did not remove the entity, try ERASE right after.")
                .define("escalate", true);
        ANTI_RESPAWN_TICKS = b.comment("ERASE mode: for how many ticks entities of the erased type are refused when they try to join the world.")
                .defineInRange("antiRespawnTicks", 40, 0, 6000);
        ERASE_BLACKLIST = b.comment("Entity type ids that are never erased, comma separated (e.g. \"minecraft:ender_dragon,somemod:boss\"). Players are always safe.")
                .define("blacklist", "");
        MID_ENTITIES = b.comment("Mid-tier beings (above the cavaliers, below the greater / supreme ones), comma separated entity names (the _nether / _end copies follow the original).",
                "They ignore the rank rules above for erasing: after 'midEraseAfterHits' hits on the same NON-nntz entity they use a plain",
                "entity.discard() (no FORCE / ERASE, no escalation). Works whatever rank the being has in [biblical.entities].")
                .define("midEntities", "bellion,hendrickson2,hendrickson3,anjo,furriel,furriel_nowing");
        MID_ERASE_HITS = b.comment("Hits on the same NON-nntz entity before a mid-tier being discards it. -1 = never | N = after N hits.")
                .defineInRange("midEraseAfterHits", 10, -1, 1000);
        b.pop();
        b.comment("Threat awareness: a ranked being notices when something tries to hurt it, targets it, or tries to remove / kill it behind the",
                "game's API, and then FORCES that entity as its target (bypassing every target filter, team, 'cannot be targeted' event...),",
                "so it fights back even against entities made to never be targeted. It then uses the normal erase rules ([biblical.erase]).").push("threat");
        THREAT_ENABLED = b.comment("false = ranked beings only react to threats the normal way (vanilla target goals).")
                .define("enabled", true);
        THREAT_SECONDS = b.comment("How long (seconds) a being keeps a forced target after the last sign of a threat.")
                .defineInRange("memorySeconds", 20, 1, 3600);
        THREAT_RADIUS = b.comment("How far (blocks) a ranked being looks for mobs that have it as their target.")
                .defineInRange("scanRadius", 48, 8, 256);
        b.pop();
        GUARDIAN_INTERVAL = b.comment("How often (ticks) the guardian checks that every anchored being is still in the world.")
                .defineInRange("guardianIntervalTicks", 10, 1, 200);
        b.comment("Rank of every walking mob: NONE, LESSER, GREATER or SUPREME. Default rule: angels as strong as Sariel (health AND attack) and demons as strong as Zeldris = SUPREME,",
                "other demons and angels from 1500 HP (Fraudrin, Galand, Drole...) = GREATER, weaker ones = LESSER, everything else (humans, fairies, giants, Sins) = NONE.").push("entities");
        for (NntzEntityDef d : NntzEntityDefs.ALL) {
            if (d.kind() == NntzEntityDef.Kind.WALKER && !RANKS.containsKey(d.name())) {
                RANKS.put(d.name(), b.defineEnum(d.name(), NntzRank.defaultFor(d)));
            }
        }
        b.pop(2);
        b.push("spawn");
        NATURAL_SPAWNING = b
                .comment("Master switch for the natural spawning of ALL nntz mobs. false = they only appear from eggs, commands and spawners.")
                .define("naturalSpawning", true);
        SPAWN_DENSITY = b
                .comment("Global spawn density 0.0 - 1.0 (multiplies every mob's spawn chance). Lower it if there are too many nntz mobs.",
                        "Where each mob spawns (taiga fairies, desert giants, Nether demons...) and how common it is comes from its spawn rules.")
                .defineInRange("spawnDensity", 1.0D, 0.0D, 1.0D);
        OVERWORLD_DENSITY = b
                .comment("Extra spawn density 0.0 - 1.0 for the OVERWORLD only (on top of spawnDensity). Lower it if the Overworld has too many nntz mobs.")
                .defineInRange("overworldDensity", 0.35D, 0.0D, 1.0D);
        b.comment("Spawn template per mob: OFF (never), VERY_RARE (x0.15), RARE (x0.4), DEFAULT (x1), COMMON (x2), VERY_COMMON (x4).",
                "Multiplies that mob's spawn chance; where it can spawn (taiga, desert, Overworld land, Nether, Aether) is fixed by its spawn rules.",
                "Mobs without a spawn rule (same as in the Bedrock addon) are not listed: they only come from eggs, commands and spawners.").push("entities");
        for (NntzEntityDef d : NntzEntityDefs.ALL) {
            if (NntzSpawns.spawnable(d) && !SPAWN_TEMPLATES.containsKey(d.name())) {
                SPAWN_TEMPLATES.put(d.name(), b.defineEnum(d.name(), NntzSpawns.Template.DEFAULT));
            }
        }
        b.pop(2);
        b.comment("Multipliers (1.0 = unchanged). Final value for a mob = global multiplier x that mob's own multiplier.",
                "Applied to every nntz mob however it spawned (natural, egg, command).").push("multipliers");
        b.comment("Applied to ALL nntz mobs.").push("global");
        GLOBAL_MULT = defineMult(b);
        b.pop();
        b.comment("One section per mob, named like its registry id.").push("entities");
        for (NntzEntityDef d : NntzEntityDefs.ALL) {
            if (d.kind() != NntzEntityDef.Kind.WALKER || MOB_MULTS.containsKey(d.name())) continue;
            b.push(d.name());
            MOB_MULTS.put(d.name(), defineMult(b));
            b.pop();
        }
        b.pop(2);
        SPEC = b.build();
    }

    private static boolean read(ForgeConfigSpec.BooleanValue value, boolean fallback) {
        try {
            return value.get();
        } catch (IllegalStateException notLoadedYet) {
            return fallback;
        }
    }

    public static boolean clothesEnchantable() {
        return read(CLOTHES_ENCHANTABLE, false);
    }

    public static boolean craftsEnabled() {
        return read(CRAFTS_ENABLED, true);
    }

    public static boolean naturalSpawning() {
        return read(NATURAL_SPAWNING, true);
    }

    public static double spawnDensity() {
        try {
            return SPAWN_DENSITY.get();
        } catch (IllegalStateException notLoadedYet) {
            return 1.0D;
        }
    }

    public static double overworldDensity() {
        try {
            return OVERWORLD_DENSITY.get();
        } catch (IllegalStateException notLoadedYet) {
            return 0.35D;
        }
    }

    public static NntzSpawns.Template template(String entityName) {
        ForgeConfigSpec.EnumValue<NntzSpawns.Template> v = SPAWN_TEMPLATES.get(entityName);
        if (v == null) return NntzSpawns.Template.DEFAULT;
        try {
            return v.get();
        } catch (IllegalStateException notLoadedYet) {
            return NntzSpawns.Template.DEFAULT;
        }
    }

    public enum Stat { HEALTH, DAMAGE, SPEED, REGEN }

    private static double get(ForgeConfigSpec.DoubleValue v) {
        try {
            return v.get();
        } catch (IllegalStateException notLoadedYet) {
            return 1.0D;
        }
    }

    private static ForgeConfigSpec.DoubleValue pick(Mult m, Stat stat) {
        return switch (stat) {
            case HEALTH -> m.health();
            case DAMAGE -> m.damage();
            case SPEED -> m.speed();
            case REGEN -> m.regen();
        };
    }

    /** Global multiplier x the mob's own multiplier for one stat. */
    public static double mult(String entityName, Stat stat) {
        double m = get(pick(GLOBAL_MULT, stat));
        Mult own = MOB_MULTS.get(entityName);
        return own == null ? m : m * get(pick(own, stat));
    }

    // ------------------------------------------------------------------ biblical accessors (never throw before the config is loaded)

    private static <T> T safe(java.util.function.Supplier<T> value, T fallback) {
        try {
            return value.get();
        } catch (IllegalStateException notLoadedYet) {
            return fallback;
        }
    }

    // ------------------------------------------------------------------ portal accessors

    public static boolean holyPortalWithoutAether() {
        return safe(HOLY_PORTAL_WITHOUT_AETHER::get, false);
    }

    public static double portalSize() {
        return safe(PORTAL_SIZE::get, 1.0D);
    }

    // ------------------------------------------------------------------ holy barrier accessors

    public static double barrierRadius() {
        return safe(BARRIER_RADIUS::get, 32.0D);
    }

    public static int barrierDurationSeconds() {
        return safe(BARRIER_DURATION::get, 300);
    }

    public static int barrierCooldownSeconds() {
        return safe(BARRIER_COOLDOWN::get, 30);
    }

    public static boolean barrierFollowsCaster() {
        return safe(BARRIER_FOLLOW::get, false);
    }

    public static boolean barrierBlockSpawns() {
        return safe(BARRIER_BLOCK_SPAWNS::get, true);
    }

    public static boolean barrierTeleportHostiles() {
        return safe(BARRIER_TELEPORT::get, true);
    }

    public static double barrierPushDistance() {
        return safe(BARRIER_PUSH_DISTANCE::get, 6.0D);
    }

    public static int barrierCheckTicks() {
        return safe(BARRIER_CHECK_TICKS::get, 10);
    }

    public static String barrierForms() {
        return safe(BARRIER_FORMS::get, "oceano,tornado,sol,flash,divindade");
    }

    public static String barrierExempt() {
        return safe(BARRIER_EXEMPT::get, "");
    }

    /** Set by {@code /nntz biblical on|off} (null = follow the config file). Lasts until the game restarts. */
    private static volatile Boolean biblicalOverride = null;

    /** The master switch: the {@code /nntz biblical} override if there is one, otherwise the config file. */
    public static boolean biblicalEnabled() {
        Boolean override = biblicalOverride;
        if (override != null) return override;
        return safe(BIBLICAL_ENABLED::get, true);
    }

    /** What the config file says, ignoring the command override (for {@code /nntz biblical}). */
    public static boolean biblicalConfigValue() {
        return safe(BIBLICAL_ENABLED::get, true);
    }

    public static boolean hasBiblicalOverride() {
        return biblicalOverride != null;
    }

    public static void setBiblicalOverride(Boolean value) {
        biblicalOverride = value;
    }

    /** Configured rank of a mob (the default rule if the config is not loaded or has no entry). */
    public static NntzRank rank(NntzEntityDef def) {
        ForgeConfigSpec.EnumValue<NntzRank> v = RANKS.get(def.name());
        if (v == null) return NntzRank.NONE;
        return safe(v::get, NntzRank.defaultFor(def));
    }

    public static double lesserMinDamage() {
        return safe(LESSER_MIN_DAMAGE::get, 500.0D);
    }

    public static boolean lesserBlockKill() {
        return safe(LESSER_BLOCK_KILL::get, false);
    }

    public static HurtPolicy greaterHurtBy() {
        return safe(GREATER_HURT_BY::get, HurtPolicy.ANY_NNTZ);
    }

    public static HurtPolicy supremeHurtBy() {
        return safe(SUPREME_HURT_BY::get, HurtPolicy.ANY_NNTZ);
    }

    public static boolean greaterAnchored() {
        return safe(GREATER_ANCHORED::get, false);
    }

    public static boolean supremeAnchored() {
        return safe(SUPREME_ANCHORED::get, true);
    }

    /** Hits on one foreign entity before a being of this rank erases it (-1 = never, 0 = instantly). */
    public static int eraseHits(NntzRank rank) {
        return switch (rank) {
            case SUPREME -> safe(SUPREME_ERASE_HITS::get, 0);
            case GREATER -> safe(GREATER_ERASE_HITS::get, 3);
            default -> -1;
        };
    }

    private static String midRaw = null;
    private static java.util.Set<String> midSet = java.util.Set.of();

    /** True for the mid-tier beings (config {@code biblical.erase.midEntities}) that use the plain discard. */
    public static boolean isMidEntity(String name) {
        String raw = safe(MID_ENTITIES::get, "");
        if (!raw.equals(midRaw)) {
            java.util.Set<String> out = new java.util.HashSet<>();
            for (String t : raw.split(",")) {
                String n = t.trim().toLowerCase(java.util.Locale.ROOT);
                if (!n.isEmpty()) out.add(n);
            }
            midSet = out;
            midRaw = raw;
        }
        for (String suffix : new String[]{"_nether", "_end"}) {
            if (name.endsWith(suffix) && midSet.contains(name.substring(0, name.length() - suffix.length()))) return true;
        }
        return midSet.contains(name);
    }

    /** Hits before a mid-tier being discards a foreign entity (-1 = never). */
    public static int midEraseHits() {
        return safe(MID_ERASE_HITS::get, 10);
    }

    /** True if beings of this rank get the health anti-tamper ({@code biblical.healthGuard.*}). */
    public static boolean healthGuardCovers(NntzRank rank) {
        return switch (rank) {
            case LESSER -> safe(HEALTH_GUARD_LESSER::get, false);
            case GREATER -> safe(HEALTH_GUARD_GREATER::get, false);
            case SUPREME -> safe(HEALTH_GUARD_SUPREME::get, true);
            default -> false;
        };
    }

    public static EraseMode eraseMode() {
        return safe(ERASE_MODE::get, EraseMode.FORCE);
    }

    /** Erase mode of a being of this rank: SUPREME has its own setting, everything else uses {@code mode}. */
    public static EraseMode eraseMode(NntzRank rank) {
        return rank == NntzRank.SUPREME ? safe(SUPREME_ERASE_MODE::get, EraseMode.ERASE) : eraseMode();
    }

    public static boolean eraseEscalate() {
        return safe(ERASE_ESCALATE::get, true);
    }

    public static int antiRespawnTicks() {
        return safe(ANTI_RESPAWN_TICKS::get, 40);
    }

    public static String eraseBlacklist() {
        return safe(ERASE_BLACKLIST::get, "");
    }

    public static boolean threatEnabled() {
        return safe(THREAT_ENABLED::get, true);
    }

    public static int threatMemoryTicks() {
        return safe(THREAT_SECONDS::get, 20) * 20;
    }

    public static double threatRadius() {
        return safe(THREAT_RADIUS::get, 48);
    }

    public static boolean formProtect() {
        return safe(FORM_PROTECT::get, true);
    }

    public static int formEraseHits() {
        return safe(FORM_ERASE_HITS::get, 3);
    }

    /** Rank of a transformation (the default rule if the config is not loaded). */
    public static NntzRank formRank(NntzFormDefs.Form form) {
        ForgeConfigSpec.EnumValue<NntzRank> v = FORM_RANKS.get(form.id());
        return v == null ? NntzRank.NONE : safe(v::get, NntzRank.defaultFor(form));
    }

    public static boolean keepLoaded() {
        return safe(KEEP_LOADED::get, true);
    }

    public static int guardianInterval() {
        return safe(GUARDIAN_INTERVAL::get, 10);
    }

    public static boolean teleportEnabled() {
        return read(TELEPORT_ENABLED, true);
    }

    public static double teleportMinHealth() {
        try {
            return TELEPORT_MIN_HEALTH.get();
        } catch (IllegalStateException notLoadedYet) {
            return 2000.0D;
        }
    }

    public static int teleportCooldown() {
        try {
            return TELEPORT_COOLDOWN.get();
        } catch (IllegalStateException notLoadedYet) {
            return 40;
        }
    }
}

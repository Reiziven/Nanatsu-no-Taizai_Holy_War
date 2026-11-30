package com.nanatsu.nntz;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.SpawnPlacementTypes;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.MobSpawnSettings;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.neoforge.event.entity.RegisterSpawnPlacementsEvent;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Natural spawn rules, ported from the Bedrock addon's {@code spawn_rules} folder.
 * <ul>
 *   <li>Every mob has an explicit list of {@link Rule}s (biome group + weight + pack size). A mob with no rule never spawns
 *       by itself, exactly like in the addon. For a given biome the FIRST matching rule of the mob wins, so list the most
 *       specific biome first (taiga before "any land").</li>
 *   <li>Fairies live in the taiga, giants in the desert, strong demons are rare in the Nether (the addon never spawns
 *       abs3 / rei_zeldris there), weak demons are the common ones in the Nether.</li>
 *   <li>All mobs, demons included, are CREATURE-category like the addon's "animal" population control: they compete only with
 *       vanilla animals, can spawn in daylight and never despawn.</li>
 *   <li>Dilution guard: at spawn time the chance is scaled down when nntz mobs would be too big a share of the biome's spawn
 *       list for that category. This is what stops biomes with almost no vanilla spawns (mushroom fields, warped forest...)
 *       from being flooded with nntz mobs.</li>
 * </ul>
 */
public final class NntzSpawns {
    private NntzSpawns() {}

    /** Families that mark props, summons and NPCs that must never spawn on their own. */
    private static final Set<String> EXCLUDED_FAMILIES =
            Set.of("armor_stand", "stone", "portal", "npc", "clone", "dakonblackrose", "dakonblackrose1", "tnt");

    private static final TagKey<Biome> C_IS_DESERT =
            TagKey.create(Registries.BIOME, ResourceLocation.fromNamespaceAndPath("c", "is_desert"));

    /** Maximum share nntz mobs may take of a biome's creature spawn list (see {@link #dilution}). */
    private static final double CREATURE_SHARE_CAP = 0.85D;
    /** In the Overworld nntz mobs may take at most this share of a biome's creature list, so vanilla animals stay the majority. */
    private static final double OVERWORLD_SHARE_CAP = 0.2D;
    /** The Aether is meant to be the goddess clan's home, so nntz mobs may take more of its list. */
    private static final double AETHER_SHARE_CAP = 0.85D;

    /** Multiplier on Overworld rule weights of WEAK mobs only (it used to be x3 for everything, which flooded the Overworld). */
    private static final int OVERWORLD_WEIGHT_BOOST = 1;

    /** Extra per-attempt spawn chance multiplier by tier: the stronger the mob, the rarer it is (Overworld and Nether). */
    private static double tierMult(Rule rule, Tier tier) {
        if (rule.where().overworld()) {
            return switch (tier) {
                case WEAK -> 0.2D;
                case MEDIUM -> 0.1D;
                case STRONG -> 0.02D;
                case BOSS -> 0.008D;
            };
        }
        if (rule.where() == Where.NETHER) {
            return switch (tier) {
                case WEAK -> 0.8D;
                case MEDIUM -> 0.45D;
                case STRONG -> 0.15D;
                case BOSS -> 0.06D;
            };
        }
        if (rule.where() == Where.AETHER) {
            return switch (tier) {
                case WEAK -> 0.7D;
                case MEDIUM -> 0.5D;
                case STRONG -> 0.25D;
                case BOSS -> 0.12D;
            };
        }
        if (rule.where() == Where.AETHER) {
            return switch (tier) {
                case WEAK -> 0.7D;
                case MEDIUM -> 0.5D;
                case STRONG -> 0.4D;
                case BOSS -> 0.25D;
            };
        }
        return 1.0D;
    }

    /** Extra per-mob spawn chance multiplier: furriel is spawning too much, archangels a little too much. */
    private static double mobMult(NntzEntityDef d) {
        if (d.name().startsWith("furriel")) return 0.35D;
        if (java.util.List.of(d.families()).contains("arcanjo")) return 0.7D;
        return 1.0D;
    }

    /** Biome groups. ANIMAL_LAND / ANY_LAND stand for the Bedrock biome tags "animal" / "monster". */
    public enum Where {
        /** Overworld land biomes with animals: not ocean, river, beach, desert, mushroom fields or deep dark. */
        ANIMAL_LAND,
        /** Every Overworld land biome (the desert too), except mushroom fields and deep dark. */
        ANY_LAND,
        TAIGA,
        DESERT,
        NETHER,
        AETHER;

        public boolean matches(Holder<Biome> b) {
            return switch (this) {
                case NETHER -> b.is(BiomeTags.IS_NETHER);
                case AETHER -> isAether(b);
                case TAIGA -> walkableOverworld(b) && b.is(BiomeTags.IS_TAIGA);
                case DESERT -> walkableOverworld(b) && isDesert(b);
                case ANY_LAND -> walkableOverworld(b);
                case ANIMAL_LAND -> walkableOverworld(b) && !b.is(BiomeTags.IS_BEACH) && !isDesert(b);
            };
        }

        public boolean overworld() {
            return this != NETHER && this != AETHER;
        }
    }

    /**
     * One place where a mob may spawn.
     *
     * @param weight   addon weight (relative to the other nntz mobs; vanilla weights are far higher on the Overworld)
     * @param rarity   1.0 = normal, 0.5 = the addon's "rarity 2" (half the attempts succeed)
     * @param onGrass  must stand on a grass block (the addon's fairies, angels, ...)
     * @param hardOnly only on Hard difficulty (albion)
     */
    public record Rule(Where where, int weight, int min, int max, double rarity, boolean onGrass, boolean hardOnly) {
        Rule rare() {
            return new Rule(where, weight, min, max, 0.5D, onGrass, hardOnly);
        }

        Rule grassOnly() {
            return new Rule(where, weight, min, max, rarity, true, hardOnly);
        }

        Rule hard() {
            return new Rule(where, weight, min, max, rarity, onGrass, true);
        }
    }

    /** weight tier by health -> per-attempt chance. Rarity comes from the rule weights, this only caps how often a strong mob succeeds. */
    public enum Tier {
        WEAK(0.8D), MEDIUM(0.6D), STRONG(0.4D), BOSS(0.2D);
        public final double chance;
        Tier(double chance) {
            this.chance = chance;
        }
    }

    /** Per-entity config templates (multiplier on the spawn chance). */
    public enum Template {
        OFF(0.0), VERY_RARE(0.15), RARE(0.4), DEFAULT(1.0), COMMON(2.0), VERY_COMMON(4.0);
        public final double multiplier;
        Template(double multiplier) { this.multiplier = multiplier; }
    }

    // ------------------------------------------------------------------------------------------------------------------
    //  The rule table (from the addon's spawn_rules; see the comments for the places where it was adjusted on purpose)
    // ------------------------------------------------------------------------------------------------------------------

    private static final Where ANIMAL_LAND = Where.ANIMAL_LAND, ANY_LAND = Where.ANY_LAND, TAIGA = Where.TAIGA,
            DESERT = Where.DESERT, NETHER = Where.NETHER, AETHER = Where.AETHER;

    private static final Map<String, List<Rule>> RULES = new HashMap<>();

    private static Rule r(Where where, int weight, int min, int max) {
        return new Rule(where, weight, min, max, 1.0D, false, false);
    }

    private static void add(String name, Rule... rules) {
        RULES.put(name, List.of(rules));
    }

    static {
        // ---- Fairies: taiga ----------------------------------------------------------------------------------------
        add("fada", r(TAIGA, 20, 1, 5).grassOnly());
        add("elaine", r(TAIGA, 4, 1, 1).grassOnly());
        add("elaine_black", r(TAIGA, 3, 1, 1).grassOnly());
        add("gerheade", r(TAIGA, 5, 1, 2).grassOnly());
        // The addon lets these three spawn everywhere; they are fairies, so they are boosted in the taiga and rare elsewhere.
        add("king", r(TAIGA, 8, 1, 1), r(ANIMAL_LAND, 1, 1, 1).rare());
        add("helbram", r(TAIGA, 10, 1, 1), r(ANIMAL_LAND, 2, 1, 1));
        add("harlequin", r(TAIGA, 6, 1, 1), r(ANIMAL_LAND, 1, 1, 1).rare());

        // ---- Giants: desert ----------------------------------------------------------------------------------------
        add("gigante_homem", r(DESERT, 7, 1, 2));
        add("gigante_mulher", r(DESERT, 7, 1, 2));
        add("gigante_homem1", r(DESERT, 3, 1, 1), r(ANIMAL_LAND, 1, 1, 1).rare());
        add("gigante_mulher1", r(DESERT, 3, 1, 1), r(ANIMAL_LAND, 1, 1, 1).rare());
        // Diane is "everywhere, weight 10" in the addon; she is a giant, so her home is the desert.
        add("diane", r(DESERT, 10, 1, 1), r(ANIMAL_LAND, 2, 1, 1).rare());
        add("diane2", r(DESERT, 10, 1, 1), r(ANIMAL_LAND, 2, 1, 1).rare());
        // Drole is a giant demon: desert first, a few elsewhere, and (like the addon) now and then in the Nether.
        add("drole", r(DESERT, 8, 1, 1), r(ANIMAL_LAND, 2, 1, 1).rare(), r(NETHER, 1, 1, 1).rare());

        // ---- Strong demons: Overworld land, only a trickle in the Nether (addon: weight 1, rarity 2) -----------------
        add("derieri", r(ANIMAL_LAND, 5, 1, 1), r(NETHER, 1, 1, 1).rare());
        add("demonio_primordial", r(ANIMAL_LAND, 5, 1, 1), r(NETHER, 1, 1, 1).rare());
        add("estarossa", r(ANIMAL_LAND, 5, 1, 1), r(NETHER, 1, 1, 1).rare());
        add("fraudrin2", r(ANIMAL_LAND, 5, 1, 1), r(NETHER, 1, 1, 1).rare());
        add("galand", r(ANIMAL_LAND, 5, 1, 1), r(NETHER, 1, 1, 1).rare());
        add("gloxinia", r(ANIMAL_LAND, 7, 1, 1), r(NETHER, 1, 1, 1).rare());
        add("grayroad", r(ANIMAL_LAND, 5, 1, 1), r(NETHER, 1, 1, 1).rare());
        add("meliodas_assault", r(ANIMAL_LAND, 4, 1, 1), r(NETHER, 1, 1, 1).rare());
        add("meliodas_assault2", r(ANIMAL_LAND, 4, 1, 1), r(NETHER, 1, 1, 1).rare());
        add("merascylla", r(ANIMAL_LAND, 4, 1, 1), r(NETHER, 1, 1, 1).rare());
        add("monspiet", r(ANIMAL_LAND, 4, 1, 1), r(NETHER, 1, 1, 1).rare());
        add("zeldris", r(ANIMAL_LAND, 4, 1, 1), r(NETHER, 1, 1, 1).rare());
        // abs3 / rei_zeldris: the addon's Nether rules use the "animal" tag, which never exists in the Nether -> Overworld only.
        add("abs3", r(ANIMAL_LAND, 4, 1, 1));
        add("rei_zeldris", r(ANIMAL_LAND, 4, 1, 1));
        add("rei", r(ANIMAL_LAND, 4, 1, 1));
        add("bellion", r(ANIMAL_LAND, 4, 1, 1));
        add("meliodas2", r(ANIMAL_LAND, 4, 1, 1));
        add("meliodas", r(ANIMAL_LAND, 4, 1, 1));

        // ---- Weak demons: "monster" tag = any land; these are the common ones in the Nether ---------------------------
        add("cinza", r(ANY_LAND, 1, 1, 2).rare(), r(NETHER, 1, 1, 2));
        add("cinza_m", r(ANY_LAND, 1, 1, 2).rare());
        add("dng", r(ANY_LAND, 1, 1, 2).rare());
        add("dale", r(ANY_LAND, 3, 1, 2));
        add("vermelho", r(ANY_LAND, 6, 1, 2), r(NETHER, 1, 1, 2));
        add("ochre", r(ANY_LAND, 6, 1, 2), r(NETHER, 1, 1, 2));
        add("albion", r(ANY_LAND, 1, 1, 1).rare().hard());
        add("albion2", r(ANY_LAND, 1, 1, 1).rare().hard());
        add("demonio_azul", r(ANIMAL_LAND, 5, 1, 1), r(NETHER, 1, 1, 2));
        // Nether-only demons (addon: biome tag "nether"; weight = the overworld-named file + the *_nether file).
        add("demonio_verde", r(NETHER, 4, 1, 2));
        add("demonio_branco", r(NETHER, 3, 1, 4));
        add("vermelho2", r(NETHER, 5, 1, 2));

        // ---- Humans, knights, misc ------------------------------------------------------------------------------------
        add("arthur", r(ANIMAL_LAND, 10, 1, 1));
        add("ban", r(ANIMAL_LAND, 4, 1, 1));
        add("ban3", r(ANIMAL_LAND, 4, 1, 1));
        add("dogedo", r(ANIMAL_LAND, 1, 1, 1).rare());
        add("dreyfus", r(ANIMAL_LAND, 7, 1, 1));
        add("elizabeth", r(ANIMAL_LAND, 10, 1, 1));
        add("escanor", r(ANIMAL_LAND, 5, 1, 1));
        add("gil", r(ANIMAL_LAND, 10, 1, 1));
        add("golgius", r(ANIMAL_LAND, 7, 1, 1));
        add("gowther", r(ANIMAL_LAND, 5, 1, 1));
        add("gowther2", r(ANIMAL_LAND, 5, 1, 1));
        add("griamore", r(ANIMAL_LAND, 2, 1, 1));
        add("guila", r(ANIMAL_LAND, 7, 1, 1));
        add("hendrickson", r(ANIMAL_LAND, 7, 1, 1));
        add("hendrickson2", r(ANIMAL_LAND, 1, 1, 1).rare());
        add("hendrickson3", r(ANIMAL_LAND, 7, 1, 1));
        add("howzer", r(ANIMAL_LAND, 7, 1, 1));
        add("jericho", r(ANIMAL_LAND, 2, 1, 1));
        add("merlin", r(ANIMAL_LAND, 5, 1, 1));
        add("novag", r(ANIMAL_LAND, 7, 1, 1));
        add("rain", r(ANIMAL_LAND, 7, 1, 1));
        add("slader", r(ANIMAL_LAND, 7, 1, 1));
        add("twigo", r(ANIMAL_LAND, 7, 1, 1));
        add("fera", r(ANIMAL_LAND, 5, 1, 1).grassOnly());
        add("troll", r(ANIMAL_LAND, 1, 1, 1).rare().grassOnly());
        add("cardeal", r(ANIMAL_LAND, 2, 1, 1));
        add("cristal", r(ANIMAL_LAND, 3, 1, 1));
        add("diamante", r(ANIMAL_LAND, 3, 1, 1));
        add("esmeralda", r(ANIMAL_LAND, 2, 1, 1));
        add("platina", r(ANIMAL_LAND, 3, 1, 1));
        add("rubi", r(ANIMAL_LAND, 3, 1, 1));
        add("safira", r(ANIMAL_LAND, 3, 1, 1));

        // ---- Angels (the addon's End rules need grass blocks, which the End does not have, so the End stays empty) -----
        add("anjo", r(ANIMAL_LAND, 1, 1, 1).grassOnly(), r(NETHER, 1, 1, 1).rare());
        add("elizabeth_anjo", r(ANIMAL_LAND, 1, 1, 1).rare().grassOnly());
        add("furriel", new Rule(ANIMAL_LAND, 1, 1, 1, 0.12D, true, false)); // very rare
        add("mael", new Rule(ANIMAL_LAND, 2, 1, 1, 0.3D, false, false));
        add("ryudoshel", new Rule(ANIMAL_LAND, 2, 1, 1, 0.3D, false, false));
        add("tarmiel", new Rule(ANIMAL_LAND, 3, 1, 1, 0.3D, false, false));
        add("divindade", new Rule(ANIMAL_LAND, 1, 1, 1, 0.1D, false, false));

        // ---- Aether (not part of the addon): the goddess clan is the common population, strong demons only rarely ----------
        for (NntzEntityDef d : NntzEntityDefs.ALL) {
            if (!structurallySpawnable(d)) continue;
            boolean demon = isDemon(d);
            boolean angel = !demon && isAngel(d);
            Rule aether;
            if (angel) {
                // strong archangels are rare: common small goddesses, a few medium ones, a trickle of strong ones
                boolean strong = d.health() >= 2500 || d.name().startsWith("divindade");
                int weight = strong ? 1 : d.health() < 500 ? 4 : 2;
                // small / medium angels: half the attempts succeed; strong archangels: a very thin trickle
                aether = new Rule(AETHER, weight, 1, 1, d.name().startsWith("furriel") ? 0.1D : strong ? 0.02D : 0.5D, false, false);
            } else if (demon && RULES.containsKey(d.name()) && d.health() >= 2500) {
                aether = new Rule(AETHER, 1, 1, 1, 0.004D, false, false); // strong demons only, ~1 attempt in 250
            } else {
                continue;
            }
            List<Rule> merged = new java.util.ArrayList<>(RULES.getOrDefault(d.name(), List.of()));
            merged.add(aether);
            RULES.put(d.name(), List.copyOf(merged));
        }
    }

    // ------------------------------------------------------------------------------------------------------------------

    private static final TagKey<Biome> AETHER_TAG =
            TagKey.create(Registries.BIOME, ResourceLocation.fromNamespaceAndPath("aether", "is_aether"));

    private static boolean isAether(Holder<Biome> b) {
        return b.unwrapKey().map(k -> k.location().getNamespace().equals("aether")).orElse(false) || b.is(AETHER_TAG);
    }

    private static boolean isDesert(Holder<Biome> b) {
        return b.is(Biomes.DESERT) || b.is(C_IS_DESERT);
    }

    /** Overworld biomes where a mob can stand on the ground. Mushroom fields (no vanilla monsters) and the deep dark are out. */
    private static boolean walkableOverworld(Holder<Biome> b) {
        if (isAether(b) || !b.is(BiomeTags.IS_OVERWORLD)) return false;
        return !(b.is(BiomeTags.IS_OCEAN) || b.is(BiomeTags.IS_RIVER)
                || b.is(Biomes.MUSHROOM_FIELDS) || b.is(Biomes.DEEP_DARK));
    }

    private static boolean structurallySpawnable(NntzEntityDef d) {
        if (d.kind() != NntzEntityDef.Kind.WALKER) return false;
        if (d.group().equals("nether") || d.group().equals("end")) return false;
        if (d.speed() <= 0.0D || d.families().length == 0) return false;
        for (String f : d.families()) if (EXCLUDED_FAMILIES.contains(f)) return false;
        return true;
    }

    /** True for real mobs that have at least one spawn rule. */
    public static boolean spawnable(NntzEntityDef d) {
        return structurallySpawnable(d) && RULES.containsKey(d.name());
    }

    public static boolean isDemon(NntzEntityDef d) {
        return d.group().equals("demonio") || d.hasFamily("demonio") || d.hasFamily("mandamento");
    }

    public static boolean isAngel(NntzEntityDef d) {
        return d.group().equals("deusa");
    }

    /** Attacks players on sight (informational only: it no longer decides the spawn category). */
    public static boolean hostile(NntzEntityDef d) {
        for (String t : d.targets()) if (t.equals("player")) return true;
        return false;
    }

    /**
     * Every nntz mob uses the CREATURE category, like the addon's "animal" population control: demons are not monsters, so they
     * do not compete with zombies/skeletons, need no darkness, and do not despawn.
     */
    public static MobCategory category(NntzEntityDef d) {
        return MobCategory.CREATURE;
    }

    public static Tier tier(NntzEntityDef d) {
        if (d.health() < 500) return Tier.WEAK;
        if (d.health() < 2500) return Tier.MEDIUM;
        if (d.health() < 6000) return Tier.STRONG;
        return Tier.BOSS;
    }

    /** Damage reduction by tier: weak mobs take 25% less damage, medium and stronger mobs take 50% less. */
    public static final double WEAK_DAMAGE_REDUCTION = 0.25D;
    public static final double STRONG_DAMAGE_REDUCTION = 0.50D;

    /** Multiplier applied to every hit the mob takes (0.75 for weak mobs, 0.5 for the rest). */
    public static float damageTakenFactor(NntzEntityDef d) {
        return (float) (1.0D - (tier(d) == Tier.WEAK ? WEAK_DAMAGE_REDUCTION : STRONG_DAMAGE_REDUCTION));
    }

    /** The rule that applies to this mob in this biome (first match wins), or null if it does not spawn there. */
    public static Rule ruleFor(NntzEntityDef d, Holder<Biome> biome) {
        List<Rule> rules = RULES.get(d.name());
        if (rules == null) return null;
        for (Rule rule : rules) {
            if (rule.where().matches(biome)) return rule;
        }
        return null;
    }

    /** Weight to register in the biome's spawn list: the addon's weight as it is. */
    public static int weight(NntzEntityDef d, Rule rule) {
        // Overworld rules are boosted: vanilla animals have weights of 8-12 per species, so the addon's weights drown there.
        boolean boost = rule.where().overworld() && tier(d) == Tier.WEAK && !d.group().equals("deusa"); // angels / archangels get no boost // strong mobs keep the addon's own (low) weight
        return Math.max(1, boost ? rule.weight() * OVERWORLD_WEIGHT_BOOST : rule.weight());
    }

    // ---- dilution guard ---------------------------------------------------------------------------------------------

    private static final Map<Biome, Map<MobCategory, Double>> SHARES = new WeakHashMap<>();

    /** Fraction of the biome's spawn weight (in that category) that belongs to nntz mobs. */
    private static double nntzShare(Biome biome, MobCategory category) {
        synchronized (SHARES) {
            Map<MobCategory, Double> perCategory = SHARES.computeIfAbsent(biome, b -> new EnumMap<>(MobCategory.class));
            Double cached = perCategory.get(category);
            if (cached != null) return cached;
            double total = 0.0D, mine = 0.0D;
            for (MobSpawnSettings.SpawnerData data : biome.getMobSettings().getMobs(category).unwrap()) {
                int w = data.getWeight().asInt();
                total += w;
                ResourceLocation id = BuiltInRegistries.ENTITY_TYPE.getKey(data.type);
                if (id.getNamespace().equals(NntzMod.MODID)) mine += w;
            }
            double share = total <= 0.0D ? 0.0D : mine / total;
            perCategory.put(category, share);
            return share;
        }
    }

    /** 1.0 normally; below 1.0 when nntz mobs would take more than their allowed share of the biome's spawns. */
    private static double dilution(NntzEntityDef d, Rule rule, Biome biome) {
        double cap = rule.where() == Where.AETHER ? AETHER_SHARE_CAP
                : rule.where().overworld() ? OVERWORLD_SHARE_CAP : CREATURE_SHARE_CAP;
        double share = nntzShare(biome, category(d));
        return share > cap ? cap / share : 1.0D;
    }

    /** Per-attempt spawn chance (0..1) after tier, rule rarity, per-entity template, global density and dilution. */
    public static double chance(NntzEntityDef d, Rule rule, Biome biome) {
        double c = tier(d).chance * rule.rarity() * NntzConfig.template(d.name()).multiplier * NntzConfig.spawnDensity();
        c *= tierMult(rule, tier(d)) * mobMult(d);
        if (rule.where().overworld()) c *= NntzConfig.overworldDensity();
        c *= dilution(d, rule, biome);
        return Math.max(0.0D, Math.min(1.0D, c));
    }

    /** Same as {@link #chance} but without the biome-list dilution; used by {@link NntzDimensionSpawner}, which has its own cap. */
    public static double chanceNoDilution(NntzEntityDef d, Rule rule) {
        double c = tier(d).chance * rule.rarity() * NntzConfig.template(d.name()).multiplier * NntzConfig.spawnDensity();
        c *= tierMult(rule, tier(d)) * mobMult(d);
        if (rule.where().overworld()) c *= NntzConfig.overworldDensity();
        return Math.max(0.0D, Math.min(1.0D, c));
    }

    public static boolean canSpawn(NntzEntityDef d, EntityType<? extends Mob> type, ServerLevelAccessor level,
                                   MobSpawnType reason, BlockPos pos, RandomSource random) {
        if (reason == MobSpawnType.NATURAL || reason == MobSpawnType.CHUNK_GENERATION) {
            if (!NntzConfig.naturalSpawning()) return false;
            Holder<Biome> biome = level.getBiome(pos);
            Rule rule = ruleFor(d, biome);
            if (rule == null) return false;
            if (rule.hardOnly() && level.getDifficulty() != Difficulty.HARD) return false;
            if (rule.onGrass() && !level.getBlockState(pos.below()).is(Blocks.GRASS_BLOCK)) return false;
            if (random.nextDouble() >= chance(d, rule, biome.value())) return false;
        }
        return Mob.checkMobSpawnRules(type, level, reason, pos, random);
    }

    public static void registerPlacements(RegisterSpawnPlacementsEvent event) {
        for (NntzMod.Registered<NntzEntity> r : NntzMod.MOBS) {
            NntzEntityDef d = r.def();
            if (!spawnable(d)) continue;
            event.register(r.type().get(), SpawnPlacementTypes.ON_GROUND, Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                    (type, level, reason, pos, random) -> canSpawn(d, type, level, reason, pos, random),
                    RegisterSpawnPlacementsEvent.Operation.REPLACE);
        }
    }
}

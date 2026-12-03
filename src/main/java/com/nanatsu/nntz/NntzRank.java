package com.nanatsu.nntz;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * "Biblically accurate" rank of an nntz mob. Decides how much punishment it takes (see {@link NntzDivine}).
 * <ul>
 *   <li>{@link #NONE}     - a normal mob.</li>
 *   <li>{@link #LESSER}   - low demons / angels: a single hit has to do MORE than {@code biblical.lesser.minDamage} to hurt them.</li>
 *   <li>{@link #GREATER}  - invulnerable and {@code /kill}-proof. Only beings of a high enough rank can hurt them.</li>
 *   <li>{@link #SUPREME}  - archangels, commandments... cannot die or be removed from the world by anything except another
 *       SUPREME being, and they erase foreign (non-nntz) entities after a number of hits.</li>
 * </ul>
 * The rank of every mob is written to the config ({@code biblical.entities.<name>}); the defaults below are only what the config
 * is generated with. Edit the toml to move a mob up or down.
 */
public enum NntzRank {
    NONE, LESSER, GREATER, SUPREME;

    public boolean atLeast(NntzRank other) {
        return ordinal() >= other.ordinal();
    }

    // ------------------------------------------------------------------------------------------------ default ranks

    /** Below this max health a mob is never ranked (decorations, armor-stand rigs, tiny helpers). */
    private static final double MIN_HEALTH = 50.0D;
    /** Max health from which a demon / angel is {@link #GREATER}. */
    private static final double GREATER_HEALTH = 1500.0D;
    /**
     * SUPREME is not a health threshold: a being is SUPREME only if it is at least as strong as the reference of its clan, in BOTH
     * health and attack damage. Angels / archangels: Sariel. Demons / commandments: Zeldris. Weaker commandments and archangels
     * (Fraudrin, Galand, Drole, Estarossa... all with a lot of health but much less damage) stay GREATER, however much health they have.
     * The references are read from the entity definitions, so changing Sariel's or Zeldris' stats moves the line with them.
     * Beings without a melee attack (attack 0: Elizabeth, Furriel...) cannot match the reference's damage, so they must have MORE health
     * than the reference (Elizabeth, 7200 > 5000, is SUPREME; Furriel at exactly 5000 is not).
     */
    private static final String ANGEL_REFERENCE = "sariel";
    private static final String DEMON_REFERENCE = "zeldris";
    private static final double ANGEL_REF_HEALTH = 5000.0D, ANGEL_REF_ATTACK = 112.0D;   // fallback if the definition is missing
    private static final double DEMON_REF_HEALTH = 6000.0D, DEMON_REF_ATTACK = 115.0D;

    /**
     * Archangels that are SUPREME whatever the stat comparison says. Furriel's archangel (furriel_end) has no melee attack and exactly
     * Sariel's health, so it can never beat the reference; it still gets the archangel powers (instant erase, anchored, Holy Ark, Circle
     * of Light...) and keeps its own stats. Its family also comes from the plain Furriel (an angel), so the families cannot be trusted here.
     */
    private static final Set<String> FORCED_SUPREME = Set.of("furriel_end");

    private static final Set<String> IGNORED_GROUPS = Set.of("misc", "meliodas_ab", "zeldris_ab");
    private static final Set<String> IGNORED_FAMILIES = Set.of(
            "armor_stand", "stone", "portal", "npc", "clone", "dakonblackrose", "dakonblackrose1", "tnt", "inseto");

    private static final Map<String, NntzEntityDef> BY_NAME = new HashMap<>();

    static {
        for (NntzEntityDef d : NntzEntityDefs.ALL) BY_NAME.put(d.name(), d);
    }

    /** The "_nether" / "_end" copies only exist because Bedrock needs one entity per dimension: they follow the original. */
    private static NntzEntityDef base(NntzEntityDef d) {
        String n = d.name();
        for (String suffix : new String[]{"_nether", "_end"}) {
            if (n.endsWith(suffix)) {
                NntzEntityDef b = BY_NAME.get(n.substring(0, n.length() - suffix.length()));
                if (b != null) return b;
            }
        }
        return d;
    }

    private static boolean reaches(NntzEntityDef def, String reference, double fallbackHealth, double fallbackAttack) {
        NntzEntityDef ref = BY_NAME.get(reference);
        double needHealth = ref != null ? ref.health() : fallbackHealth;
        double needAttack = ref != null ? ref.attack() : fallbackAttack;
        if (def.attack() <= 0.0D) return def.health() > needHealth; // no melee attack: cannot match the reference's damage, so it has to beat its health
        return def.health() >= needHealth && def.attack() >= needAttack;
    }

    // ------------------------------------------------------------------------------------------------ forms (player transformations)

    /**
     * Same idea as for mobs: a form is SUPREME only if it is at least as strong as the reference of its clan in BOTH max health and
     * strength level. Angels: the "tornado" form (Sariel's clothes). Demons: the "rzeldris" form (Zeldris). Health alone never decides.
     */
    private static final String ANGEL_FORM_REFERENCE = "tornado";
    private static final String DEMON_FORM_REFERENCE = "rzeldris";
    private static final double FORM_REF_HEALTH = 90.0D;
    private static final int FORM_REF_STRENGTH = 8; // fallbacks if the reference form is missing

    /**
     * The commandment "power" forms (health -1, no effects of their own) cannot be compared by stats. Only Zeldris' commandment
     * (piedade = Piety) is SUPREME; the others (Fraudrin's pacifismo, Estarossa's pureza, Galand's verdade...) are GREATER.
     */
    private static final Set<String> SUPREME_COMMANDMENT_FORMS = Set.of("piedade");

    private static int strength(NntzFormDefs.Form f) {
        for (NntzFormDefs.Effect e : f.effects()) {
            if (e.id().equals("strength") || e.id().equals("minecraft:strength")) return e.amplifier();
        }
        return -1;
    }

    private static NntzFormDefs.Form formById(String id) {
        for (NntzFormDefs.Form f : NntzFormDefs.ALL) if (f.id().equals(id)) return f;
        return null;
    }

    /** Rank of a transformation (form): decides which beings a player in that form can hurt (see NntzDivine.rankOf). */
    public static NntzRank defaultFor(NntzFormDefs.Form form) {
        Set<String> fam = Set.of(form.families());
        boolean commandment = fam.contains("mandamento");
        boolean divine = commandment || fam.contains("arcanjo") || fam.contains("demonio") || fam.contains("caos");
        if (!divine) return NONE;
        if (form.health() < 0.0D) { // commandment power forms: no stats to compare
            return SUPREME_COMMANDMENT_FORMS.contains(form.id()) ? SUPREME : GREATER;
        }
        NntzFormDefs.Form ref = formById(fam.contains("arcanjo") ? ANGEL_FORM_REFERENCE : DEMON_FORM_REFERENCE);
        double needHealth = ref != null ? ref.health() : FORM_REF_HEALTH;
        int needStrength = ref != null ? strength(ref) : FORM_REF_STRENGTH;
        if (form.health() >= needHealth && strength(form) >= needStrength) return SUPREME;
        if (form.health() >= 80.0D) return GREATER;
        return LESSER;
    }

    /** Max health from which a being is a boss (only the {@code c:bosses} entity tag, NO boss bar; see data/c/tags/entity_type/bosses.json). */
    public static final double BOSS_HEALTH = 2500.0D;

    /** True for the stronger beings: a real mob (no props, summons or NPCs) with at least {@link #BOSS_HEALTH} health. */
    public static boolean isBoss(NntzEntityDef def) {
        if (def == null || def.kind() != NntzEntityDef.Kind.WALKER) return false;
        NntzEntityDef d = base(def);
        if (def.health() < BOSS_HEALTH || IGNORED_GROUPS.contains(d.group())) return false;
        for (String f : d.families()) if (IGNORED_FAMILIES.contains(f)) return false;
        return true;
    }

    /** Rank the config is generated with: derived from the Bedrock families and health. */
    public static NntzRank defaultFor(NntzEntityDef def) {
        if (def.kind() != NntzEntityDef.Kind.WALKER) return NONE;
        NntzEntityDef d = base(def);
        if (def.health() < MIN_HEALTH || IGNORED_GROUPS.contains(d.group())) return NONE;
        if (FORCED_SUPREME.contains(def.name())) return SUPREME;
        Set<String> fam = Set.of(d.families());
        for (String f : fam) if (IGNORED_FAMILIES.contains(f)) return NONE;

        boolean archangel = fam.contains("arcanjo");
        boolean commandment = fam.contains("mandamento");
        boolean angel = archangel || fam.contains("curado") || d.group().equals("deusa");
        // a "demonio" that is also on the players' side (pecado / pecados / player: the Sins, their spears...) is not an infernal being
        boolean ally = fam.contains("pecado") || fam.contains("pecados") || fam.contains("player");
        boolean demon = (fam.contains("demonio") && !ally) || commandment;
        if (!angel && !demon) return NONE;

        if ((archangel || commandment) && (demon
                ? reaches(def, DEMON_REFERENCE, DEMON_REF_HEALTH, DEMON_REF_ATTACK)
                : reaches(def, ANGEL_REFERENCE, ANGEL_REF_HEALTH, ANGEL_REF_ATTACK))) return SUPREME;
        if (def.health() >= GREATER_HEALTH) return GREATER;
        return LESSER;
    }
}

package com.nanatsu.nntz;

import java.util.List;

/**
 * The swords of the Bedrock addon (behavior_packs/items/espadas), ported to Java.
 * Numbers come straight from the addon: melee damage = "minecraft:damage", cooldown = the ender_pearl
 * cooldown of the "poder" event, projectile stats = the Bedrock projectile entity that event shoots.
 */
public final class NntzSwords {
    private NntzSwords() {}

    /** Uses of every sword that is damageable in the addon ("max_damage": 30). Raise it if 30 hits feels too fragile. */
    public static final int DURABILITY = 30;
    /** Seconds a summoned clone fights for its owner before it vanishes. */
    public static final int CLONE_LIFETIME_SECONDS = 30;

    /** NEBULA = Zeldris' Omnius Nebula: hold right-click to attract, release to throw (mode 0; mode 1 fires {@code shot}; the Up/Down keys switch). */
    public enum Ability { NONE, PROJECTILE, CLONES, NEBULA }

    /**
     * @param name       registry name, textures/models/lang key
     * @param damage     total melee damage (Bedrock "minecraft:damage")
     * @param durability 0 = unbreakable (Excalibur has no "damageable" component)
     * @param ability    what right-click does
     * @param cooldownSec seconds between uses
     * @param shot       projectile for PROJECTILE, or the clone entity name for CLONES (visual = entity name)
     * @param angles     horizontal angle (degrees) of every projectile / clone fired by one use
     */
    public record Def(String name, double damage, int durability, Ability ability, float cooldownSec,
                      NntzCombat.Proj shot, float[] angles) {
    }

    private static NntzCombat.Proj shot(String visual, float damage, float speed, float explosion, boolean fire) {
        return new NntzCombat.Proj(visual, damage, speed, 0.0f, explosion, fire);
    }

    private static final float[] ONE = {0f};

    public static final List<Def> ALL = List.of(
            // --- swords with a projectile power (Bedrock "poder" event -> shoot)
            new Def("alada", 9, DURABILITY, Ability.PROJECTILE, 15.5f, shot("arcadomado", 320f, 0.9f, 7f, false), ONE),
            new Def("espada_rei", 10, DURABILITY, Ability.PROJECTILE, 15.5f, shot("escuridaozel", 600f, 1.1f, 7f, true), ONE),
            new Def("gideon", 9, DURABILITY, Ability.PROJECTILE, 15f, shot("pedra", 100f, 0.9f, 7f, true), ONE),
            new Def("harritt", 9, DURABILITY, Ability.PROJECTILE, 10f, shot("flecha", 50f, 0.9f, 4f, false), ONE),
            // kay:sol2, the sun ball
            new Def("lamina_divina", 10, DURABILITY, Ability.PROJECTILE, 15f, shot("sol", 600f, 0.9f, 7f, true), ONE),
            new Def("rhitta", 9, DURABILITY, Ability.PROJECTILE, 15.5f, shot("sol", 600f, 0.9f, 7f, true), ONE),
            // two / three shots per use in the addon ("sequence")
            new Def("hellblaze", 1, DURABILITY, Ability.PROJECTILE, 15f, shot("hellblaze", 80f, 0.9f, 6f, true), new float[]{-4f, 4f}),
            new Def("raio", 1, DURABILITY, Ability.PROJECTILE, 10f, shot("raio", 30f, 0.9f, 6f, true), new float[]{-6f, 0f, 6f}),
            // --- clone swords: the addon "shoots" three kay:clone / kay:clone_s entities
            new Def("lostvayne", 9, DURABILITY, Ability.CLONES, 40f, shot("clone", 0f, 0f, 0f, false), new float[]{-30f, 0f, 30f}),
            new Def("lostvayne_assault", 10, DURABILITY, Ability.CLONES, 60f, shot("clone_s", 0f, 0f, 0f, false), new float[]{-30f, 0f, 30f}),
            // --- plain melee swords
            // kay:rebellion shoots kay:nnada, an entity that does not exist anywhere in the addon, so it does nothing there either.
            new Def("rebellion", 9, DURABILITY, Ability.NONE, 0f, null, ONE),
            new Def("courechouse", 8, DURABILITY, Ability.NONE, 0f, null, ONE),
            new Def("curta_mana", 9, DURABILITY, Ability.NEBULA, 25f, shot("escuridao3", 900f, 0.9f, 7f, true), ONE),
            new Def("excalibur", 11, 0, Ability.NONE, 0f, null, ONE)
    );
}

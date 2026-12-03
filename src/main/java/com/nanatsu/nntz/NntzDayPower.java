package com.nanatsu.nntz;

import java.util.Map;

/**
 * Day / night power of the sun-bound mobs. Base stats are the numbers in {@link NntzEntityDefs}; the multipliers
 * here apply on top while it is day or night, and a mob can also swap into another form at dawn / dusk.
 *
 * <pre>
 *   power ladder   Ryudoshel  &lt;  Escanor (day)  &lt;  Mael (day) = Meliodas assault = Elizabeth (angel)
 *   Mael at night  = Ryudoshel (7200 HP, 115 melee, 140 projectile)
 *   Escanor        = Escanor-noite at night, back to Escanor at dawn (stronger than Ryudoshel, weaker than Mael)
 * </pre>
 */
public final class NntzDayPower {
    private NntzDayPower() {}

    /**
     * @param attackMult     melee damage multiplier
     * @param projectileMult projectile damage multiplier
     * @param damageTaken    incoming damage multiplier (0.5 = takes half)
     */
    public record Boost(double attackMult, float projectileMult, float damageTaken) {}

    /**
     * @param day       multipliers during the day (null = none).
     * @param night     multipliers during the night (null = none)
     * @param nightForm entity name to turn into when night falls (null = stay)
     * @param dayForm   entity name to turn into when day breaks (null = stay)
     */
    public record Power(Boost day, Boost night, String nightForm, String dayForm) {}

    // Mael: base def = Ryudoshel's numbers (7200 HP, 70 melee). Sun shot is 200 in the pack, so 0.7 -> 140 like Ryudoshel's.
    /** Base melee of Mael (= Meliodas assault 2) and of Ryudoshel (= Zeldris): Mael at night is exactly Ryudoshel. */
    private static final double MAEL_MELEE = 190.0D;
    private static final double RYUDOSHEL_MELEE = 115.0D;
    private static final Power MAEL = new Power(
            new Boost(1.0, 1.5f, 1.0f),                                  // day: as strong as Meliodas assault (190 melee, 300 sun, normal damage taken)
            new Boost(RYUDOSHEL_MELEE / MAEL_MELEE, 0.7f, 1.0f),         // night: exactly Ryudoshel (115 melee)
            null, null);

    // Elizabeth (angel): always as strong as Mael by day: 190 melee (her def) and a 300 projectile (her 140 "arca" shot x 300/140).
    private static final Power ELIZABETH = new Power(
            new Boost(1.0, 300.0f / 140.0f, 1.0f),
            new Boost(1.0, 300.0f / 140.0f, 1.0f),
            null, null);

    // Escanor: 2300 HP, 60 melee, 200 sun. Day: 120 melee, 250 sun, takes 23% damage (~10000 effective HP).
    private static final Power ESCANOR = new Power(new Boost(2.0, 1.25f, 0.23f), null, "escanor_noite", null);
    private static final Power ESCANOR_NOITE = new Power(null, null, null, "escanor");

    public static final Map<String, Power> POWERS = Map.of(
            "mael", MAEL,
            "mael_end", MAEL,
            "elizabeth_anjo", ELIZABETH,
            "elizabeth_anjo_end", ELIZABETH,
            "escanor", ESCANOR,
            "escanor_noite", ESCANOR_NOITE);

    public static Power get(String name) {
        return POWERS.get(name);
    }
}

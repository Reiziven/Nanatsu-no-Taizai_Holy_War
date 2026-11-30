package com.nanatsu.nntz;

import java.util.Set;

/**
 * Entities that have "minecraft:can_fly" in the Bedrock behavior pack (NanatsuNoTBE).
 * Names are the registry names used by {@link NntzEntityDefs}. These mobs may take off and hover
 * when they want to, but they are not forced to stay in the air.
 */
public final class NntzFlyers {
    private NntzFlyers() {}

    public static final Set<String> NAMES = Set.of(
            "anjo", "anjo_end", "anjo_nether", "cinza", "cinza_m", "cinza_nether", "demonio_azul", "demonio_azul_nether", "elaine", "elaine_black", "elizabeth_anjo", "elizabeth_anjo_end", "fada", "furriel", "furriel_end", "gerheade", "gloxinia", "gloxinia_nether", "grayroad", "grayroad_nether", "harlequin", "helbram", "inseto", "king", "mael", "mael_end", "ryudoshel", "ryudoshel_end", "sariel", "sariel_end", "tarmiel", "tarmiel_end", "vermelho2", "vermelho2_nether");

    public static boolean canFly(NntzEntityDef def) {
        return NAMES.contains(def.name());
    }
}

package com.nanatsu.nntz;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Static description of one converted Bedrock entity. The table lives in the generated
 * {@link NntzEntityDefs}; everything else in the mod is driven from it.
 *
 * @param name       registry name (path) inside the mod namespace, e.g. "ban"
 * @param geo        geometry/animation file name under assets/nntz/geo|animations/entity
 * @param tex        texture file name under assets/nntz/textures/entity
 * @param kind       WALKER = living mob, EFFECT = timed visual/ability entity
 * @param headBone   bone that follows the look direction ("" = none)
 * @param group      original pack folder (humano, demonio, deusa, ...), only informational
 * @param health     Bedrock health. Java caps MAX_HEALTH at 1024, the rest is converted into damage reduction
 * @param attack     Bedrock melee damage
 * @param speed      movement speed (0 = stationary)
 * @param width      hitbox width before scale
 * @param height     hitbox height before scale
 * @param scale      model + hitbox scale
 * @param melee      uses the melee attack goal
 * @param families   Bedrock type_family values (faction tags)
 * @param targets    families this entity attacks on sight ("player" = real players)
 * @param layers     extra render layers (wings, armor, swords) as "geo|texture|flapBone=side;flapBone=side"
 * @param bedrockId  original identifier, e.g. "kay:ban"
 */
public record NntzEntityDef(String name, String geo, String tex, Kind kind, String headBone, String group,
                            double health, double attack, double speed, float width, float height, float scale,
                            boolean melee, String[] families, String[] targets, String[] layers, String bedrockId,
                            int eggPrimary, int eggSecondary) {
    public enum Kind { WALKER, EFFECT }

    /** One extra model drawn on top of the main one (wings, armor, sword...). */
    public record Layer(String geo, String tex, Map<String, Integer> flapBones) {
    }

    /** Parsed form of {@link #layers()}. */
    public List<Layer> parsedLayers() {
        List<Layer> out = new ArrayList<>();
        for (String raw : layers) {
            String[] p = raw.split("\\|", -1);
            Map<String, Integer> flap = new LinkedHashMap<>();
            if (p.length > 2 && !p[2].isEmpty()) {
                for (String entry : p[2].split(";")) {
                    String[] kv = entry.split("=");
                    flap.put(kv[0], Integer.parseInt(kv[1]));
                }
            }
            out.add(new Layer(p[0], p[1], flap));
        }
        return out;
    }

    public boolean hasFamily(String f) {
        for (String s : families) if (s.equals(f)) return true;
        return false;
    }
}

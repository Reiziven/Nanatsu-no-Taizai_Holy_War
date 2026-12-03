package com.nanatsu.nntz;

import net.minecraft.world.entity.player.Player;

import java.util.ArrayList;
import java.util.List;

/**
 * The beings that can become servants and who may bond with them. To add one, add a line to {@link #ALL}: {@code id} is what players
 * type in the commands, {@code entity} the registry name of the mob, {@code clanFamily} the family a transformation must have
 * (arcanjo, demonio, fada, gigante...) and {@code minFormRank} the lowest rank of that transformation (see the form ranks in nntz-common.toml).
 */
public final class NntzServantDefs {
    private NntzServantDefs() {}

    /** What a servant does for you while it is by your side (stronger with its bond level). */
    public enum Role {
        MERCY("Mercy", "heals you every second and washes away curses"),
        VIGOR("Vigor", "you deal more damage and work faster"),
        WARD("Ward", "you take less damage and gain absorption"),
        GALE("Gale", "you are swifter and the wind slows your falls");

        public final String title;
        public final String blurb;

        Role(String title, String blurb) {
            this.title = title;
            this.blurb = blurb;
        }
    }

    /** Look of the summoning (particles). */
    public enum Theme { HOLY, DEMON, FAIRY, GIANT }

    public record Def(String id, String entity, String name, String title, String clanFamily, NntzRank minFormRank, Role role, Theme theme) {}

    public static final List<Def> ALL = List.of(
            // archangels: any archangel form may bond with Furriel; the greater archangels ask for a greater form
            new Def("furriel", "furriel_end", "Furriel", "Furriel, Archangel of Mercy", "arcanjo", NntzRank.NONE, Role.MERCY, Theme.HOLY),
            new Def("sariel", "sariel", "Sariel", "Sariel, Archangel of the Wind", "arcanjo", NntzRank.GREATER, Role.GALE, Theme.HOLY),
            new Def("tarmiel", "tarmiel", "Tarmiel", "Tarmiel, Archangel of the Tides", "arcanjo", NntzRank.GREATER, Role.WARD, Theme.HOLY),
            new Def("ryudoshel", "ryudoshel", "Ryudoshel", "Ryudoshel, Archangel of Lightning", "arcanjo", NntzRank.GREATER, Role.VIGOR, Theme.HOLY),
            // demons
            new Def("bellion", "bellion", "Bellion", "Bellion, Demon Knight", "demonio", NntzRank.NONE, Role.VIGOR, Theme.DEMON),
            new Def("fraudrin", "fraudrin", "Fraudrin", "Fraudrin, the Pacifist", "demonio", NntzRank.NONE, Role.WARD, Theme.DEMON),
            // fairies
            new Def("oslow", "oslow", "Oslow", "Oslow, Fairy Scout", "fada", NntzRank.NONE, Role.GALE, Theme.FAIRY),
            new Def("elaine", "elaine", "Elaine", "Elaine, Fairy of the Spring", "fada", NntzRank.NONE, Role.MERCY, Theme.FAIRY),
            // giants
            new Def("golem", "golem", "Golem", "Moss Golem", "gigante", NntzRank.NONE, Role.WARD, Theme.GIANT),
            new Def("diane", "diane2", "Diane", "Diane, Giant Sentinel", "gigante", NntzRank.NONE, Role.VIGOR, Theme.GIANT)
    );

    public static Def byId(String id) {
        if (id == null) return null;
        for (Def d : ALL) if (d.id().equalsIgnoreCase(id)) return d;
        return null;
    }

    /** The definition whose mob is {@code entityName} (used by the taming oath), or null. */
    public static Def byEntity(String entityName) {
        for (Def d : ALL) if (d.entity().equals(entityName)) return d;
        return null;
    }

    public static String clanName(String family) {
        return switch (family) {
            case "arcanjo" -> "archangel";
            case "demonio" -> "demon";
            case "fada" -> "fairy";
            case "gigante" -> "giant";
            default -> family;
        };
    }

    /** Whether the transformation the player is in lets them bond with {@code d}. */
    public static boolean eligible(Player player, Def d) {
        return whyNot(player, d) == null;
    }

    /** null = eligible, otherwise what is missing. */
    public static String whyNot(Player player, Def d) {
        NntzFormDefs.Form form = NntzForms.current(player);
        if (form == null) return "Servants answer only to a being in a transformation (" + clanName(d.clanFamily()) + " clan for " + d.name() + ").";
        boolean clan = false;
        for (String f : form.families()) if (f.equals(d.clanFamily())) clan = true;
        if (!clan) return d.name() + " only bonds with the " + clanName(d.clanFamily()) + " clan.";
        if (!NntzConfig.formRank(form).atLeast(d.minFormRank())) {
            return d.name() + " asks for a " + d.minFormRank().name().toLowerCase(java.util.Locale.ROOT) + " transformation or higher.";
        }
        return null;
    }

    public static List<Def> eligibleFor(Player player) {
        List<Def> out = new ArrayList<>();
        for (Def d : ALL) if (eligible(player, d)) out.add(d);
        return out;
    }
}

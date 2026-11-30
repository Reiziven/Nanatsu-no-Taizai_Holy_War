package com.nanatsu.nntz;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

import java.util.HashMap;
import java.util.Map;

/**
 * Ambient aura of the strong beings: a few slow blinking sparkles around the body (and, for angels, a faint
 * rotating halo). Pure client side: called from {@link NntzEntity#aiStep()} only when the level is a client level,
 * and drawn with {@link NntzParticles#TWINKLE}.
 *
 * <p>Colours: hand tuned in {@link #STYLES} for the main characters; every other ranked being falls back to its
 * spawn egg colours, so nothing is left without a look. The amount scales with the rank (and the body size).
 */
public final class NntzAura {
    private NntzAura() {
    }

    // motion of one sparkle (read by NntzTwinkleParticle)
    public static final int RISE = 0;   // embers / motes going up, a bit faster
    public static final int DRIFT = 1;  // almost floating in place
    public static final int FALL = 2;   // slowly falling glitter
    public static final int STILL = 3;  // does not move (halo)

    // what is drawn above the head
    public static final int NO_HALO = 0;
    public static final int HALO = 1;    // small ring floating well above the head (angels)
    public static final int RING = 2;    // big plain ring around the (big) head, lower than the halo (the Divinity)

    /** a / b: the two RGB colours of the sparkles, mult: amount multiplier, halo: NO_HALO / HALO / RING, size: bigger sparkles and a wider cloud. */
    public record Style(int a, int b, float mult, int motion, int halo, float size) {
        public Style(int a, int b, float mult, int motion, int halo) {
            this(a, b, mult, motion, halo, 1.0f);
        }
    }

    private record Aura(Style style, float rate) {
    }

    private static final Aura NO_AURA = new Aura(null, 0f);

    /** Sparkles per tick for a human sized body, by rank. */
    private static final float RATE_STRONG = 0.07f;   // not ranked, but very strong (>= STRONG_HEALTH)
    private static final float RATE_LESSER = 0.12f;
    private static final float RATE_GREATER = 0.17f;
    private static final float RATE_SUPREME = 0.20f;
    private static final double STRONG_HEALTH = 2000.0D;

    private static final Map<String, Style> STYLES = new HashMap<>();
    private static final Map<String, Float> DEMON_MULT = new HashMap<>();
    private static final Map<String, Aura> RESOLVED = new HashMap<>();
    private static final Map<String, Aura> RESOLVED_FORMS = new HashMap<>();

    private static void put(String names, int a, int b, float mult, int motion, int halo) {
        put(names, a, b, mult, motion, halo, 1.0f);
    }

    private static void put(String names, int a, int b, float mult, int motion, int halo, float size) {
        Style s = new Style(a, b, mult, motion, halo, size);
        for (String n : names.split(",")) STYLES.put(n.trim(), s);
    }

    static {
        // ---- angels: white / pale tones, almost floating. Halo only for the plain angels, a big ring for the Divinity, nothing for archangels
        put("anjo", 0xFFFFFF, 0xFFF1B8, 1.0f, DRIFT, HALO);
        put("furriel,furriel_nowing", 0xBFE6FF, 0xFFFFFF, 1.0f, DRIFT, NO_HALO);       // light blue + white, no halo
        put("divindade", 0xFFFFFF, 0xFFE9A8, 1.3f, DRIFT, RING);
        put("elizabeth_anjo", 0xFFD9E8, 0xFFE7B0, 1.1f, FALL, NO_HALO);                  // soft pink, falling glitter
        put("mael", 0xFFE08A, 0xFFFFFF, 1.8f, DRIFT, NO_HALO, 1.6f);                // big golden cloud
        put("ryudoshel", 0xFFFFFF, 0xFFB27A, 1.0f, DRIFT, NO_HALO);
        put("sariel", 0x9FEDEF, 0xF4E8CF, 1.0f, DRIFT, NO_HALO);
        put("tarmiel", 0xFFD875, 0x4FE0CF, 1.0f, DRIFT, NO_HALO);
        // ---- strong humans (not ranked)
        put("escanor", 0xFFC24A, 0xFF8A3A, 2.4f, RISE, NO_HALO, 1.7f);              // big blazing cloud
        put("ban,ban3", 0xFF6A7A, 0xFFC0C8, 1.0f, DRIFT, NO_HALO);
        put("meliodas", 0x8F3FE8, 0x1A0526, 0.8f, RISE, NO_HALO);              // demon clan, but not tagged "demonio" in the pack

        // demons do NOT use per-character colours (skin colours looked wrong): see demonStyle().
        // Only the amount is tuned here, for the huge bodies / weak grunts.
        DEMON_MULT.put("drole", 0.7f);
        DEMON_MULT.put("albion", 0.6f);
        DEMON_MULT.put("albion2", 0.6f);
        DEMON_MULT.put("albionm", 0.6f);
        DEMON_MULT.put("cinza", 0.8f);
        DEMON_MULT.put("cinza_m", 0.8f);
        DEMON_MULT.put("dale", 0.8f);
        DEMON_MULT.put("dng", 0.8f);
    }

    // ---- the demonic aura: violet embers + near-black motes. Stronger rank = brighter violet.
    private static final int VIOLET_SUPREME = 0xA24DFF;
    private static final int VIOLET_GREATER = 0x8F3FE8;
    private static final int VIOLET_LESSER = 0x6E2BC0;
    private static final int BLACK_SUPREME = 0x14001F;
    private static final int BLACK_GREATER = 0x1A0526;
    private static final int BLACK_LESSER = 0x120018;
    /** Low level demons get the same kind of aura, only fainter. */
    private static final float LESSER_DEMON_FACTOR = 0.6f;

    private static Style demonStyle(NntzRank rank, String baseName) {
        float mult = DEMON_MULT.getOrDefault(baseName, 1.0f);
        return switch (rank) {
            case SUPREME -> new Style(VIOLET_SUPREME, BLACK_SUPREME, mult, RISE, NO_HALO);
            case GREATER -> new Style(VIOLET_GREATER, BLACK_GREATER, mult, RISE, NO_HALO);
            default -> new Style(VIOLET_LESSER, BLACK_LESSER, mult * LESSER_DEMON_FACTOR, RISE, NO_HALO);
        };
    }

    // ------------------------------------------------------------------------------------------------ resolve

    private static String baseName(String n) {
        if (n.endsWith("_nether")) return n.substring(0, n.length() - "_nether".length());
        if (n.endsWith("_end")) return n.substring(0, n.length() - "_end".length());
        return n;
    }

    private static boolean ignored(NntzEntityDef def) {
        if (def.kind() != NntzEntityDef.Kind.WALKER || def.health() < 50.0D) return true;
        String g = def.group();
        if (g.equals("misc") || g.equals("meliodas_ab") || g.equals("zeldris_ab")) return true;
        for (String f : def.families()) {
            switch (f) {
                case "armor_stand", "stone", "portal", "npc", "clone", "dakonblackrose", "dakonblackrose1", "tnt", "inseto" -> {
                    return true;
                }
                default -> {
                }
            }
        }
        return false;
    }

    private static Aura resolve(NntzEntityDef def) {
        Aura cached = RESOLVED.get(def.name());
        if (cached != null) return cached;
        Aura made = build(def);
        RESOLVED.put(def.name(), made);
        return made;
    }

    private static Aura build(NntzEntityDef def) {
        if (ignored(def)) return NO_AURA;
        // client side on purpose: the default (data driven) rank, not the server's toml
        NntzRank rank = NntzRank.defaultFor(def);
        float base = switch (rank) {
            case SUPREME -> RATE_SUPREME;
            case GREATER -> RATE_GREATER;
            case LESSER -> RATE_LESSER;
            default -> def.health() >= STRONG_HEALTH ? RATE_STRONG : 0f;
        };
        String bn = baseName(def.name());
        Style style;
        if (def.hasFamily("demonio") || def.hasFamily("mandamento")) {
            if (base <= 0f) return NO_AURA;
            style = demonStyle(rank, bn);
        } else {
            style = STYLES.get(bn);
            if (style == null) {
                if (base <= 0f) return NO_AURA;
                boolean angel = def.group().equals("deusa") || def.hasFamily("arcanjo") || def.hasFamily("curado");
                style = new Style(lighten(def.eggPrimary()), lighten(def.eggSecondary()), 1.0f, angel ? DRIFT : RISE, NO_HALO);
            } else if (base <= 0f) {
                base = RATE_STRONG; // hand tuned style on an unranked being: keep it, but faint
            }
        }
        return new Aura(style, base * style.mult());
    }

    /** Keeps the hue but brings dark egg colours up to a brightness that reads as light. */
    private static int lighten(int rgb) {
        float r = ((rgb >> 16) & 255) / 255f, g = ((rgb >> 8) & 255) / 255f, b = (rgb & 255) / 255f;
        float m = Math.max(r, Math.max(g, b));
        if (m < 0.02f) return 0xD0D0D0;
        r /= m;
        g /= m;
        b /= m;
        r = Mth.lerp(0.2f, r, 1f);
        g = Mth.lerp(0.2f, g, 1f);
        b = Mth.lerp(0.2f, b, 1f);
        return pack(r, g, b);
    }

    private static int pack(float r, float g, float b) {
        return (Mth.clamp((int) (r * 255f), 0, 255) << 16) | (Mth.clamp((int) (g * 255f), 0, 255) << 8) | Mth.clamp((int) (b * 255f), 0, 255);
    }

    private static int mixWhite(int rgb, float t) {
        float r = ((rgb >> 16) & 255) / 255f, g = ((rgb >> 8) & 255) / 255f, b = (rgb & 255) / 255f;
        return pack(Mth.lerp(t, r, 1f), Mth.lerp(t, g, 1f), Mth.lerp(t, b, 1f));
    }

    private static int pick(Style s, RandomSource rnd) {
        int c = rnd.nextFloat() < 0.55f ? s.a() : s.b();
        if (rnd.nextFloat() < 0.15f) {
            // the odd bright glint; for embers only on the violet ones (a black mote must not turn white)
            if (s.motion() != RISE) c = mixWhite(c, 0.65f);
            else if (c == s.a()) c = mixWhite(c, 0.35f);
        }
        return c;
    }

    // ------------------------------------------------------------------------------------------------ forms (transformed players)

    /** Amount of sparkles of a transformation with no rank (the ranked ones use the same table as the beings). */
    private static final float RATE_FORM_BASIC = 0.10f;

    private static boolean has(NntzFormDefs.Form form, String family) {
        for (String f : form.families()) if (f.equals(family)) return true;
        return false;
    }

    private static Aura resolveForm(NntzFormDefs.Form form) {
        Aura cached = RESOLVED_FORMS.get(form.id());
        if (cached != null) return cached;
        Aura made = buildForm(form);
        RESOLVED_FORMS.put(form.id(), made);
        return made;
    }

    /** A form that copies a being (sol = Mael, one = Escanor...) looks like it; the others get a look from their clan. */
    private static Aura buildForm(NntzFormDefs.Form form) {
        NntzEntityDef mob = NntzRegen.matchedMob(form);
        if (mob != null) {
            Aura copied = resolve(mob);
            if (copied != NO_AURA) return copied;
        }
        NntzRank rank = NntzRank.defaultFor(form);
        float base = switch (rank) {
            case SUPREME -> RATE_SUPREME;
            case GREATER -> RATE_GREATER;
            case LESSER -> RATE_LESSER;
            default -> RATE_FORM_BASIC;
        };
        Style style;
        if (has(form, "demonio") || has(form, "mandamento")) {
            style = demonStyle(rank == NntzRank.NONE ? NntzRank.LESSER : rank, form.id());
        } else if (has(form, "arcanjo")) {
            style = new Style(0xFFFFFF, 0xFFF1B8, 1.0f, DRIFT, NO_HALO);
        } else if (has(form, "fada")) {
            style = new Style(0xB8FFC8, 0xFFF3A0, 1.0f, FALL, NO_HALO);
        } else if (has(form, "vampiro")) {
            style = new Style(0xC81E2E, 0x2A0510, 1.0f, RISE, NO_HALO);
        } else if (has(form, "gigante")) {
            style = new Style(0xD9C7A0, 0x8C7B5A, 1.0f, DRIFT, NO_HALO);
        } else if (has(form, "caos")) {
            style = new Style(0xFF3DCB, 0x14001F, 1.0f, RISE, NO_HALO);
        } else if (has(form, "pecados")) {
            style = new Style(0xFF4A4A, 0x8A0F0F, 1.0f, RISE, NO_HALO);
        } else {
            style = new Style(0xFFFFFF, 0xFFE9A8, 1.0f, DRIFT, NO_HALO);
        }
        return new Aura(style, base * style.mult());
    }

    // ------------------------------------------------------------------------------------------------ tick

    /** Particle density for this client, 0 = no aura at all. The game already thins particles out on "Decreased" and drops them on "Minimal". */
    private static double density(LocalPlayer me) {
        if (me == null || !NntzClientConfig.AURA_ENABLED.get()) return 0.0D;
        if (Minecraft.getInstance().options.particles().get() == net.minecraft.client.ParticleStatus.MINIMAL) return 0.0D;
        return NntzClientConfig.AURA_DENSITY.get();
    }

    /** The game does not draw particles farther than 32 blocks anyway, so this is also the point where we stop spending time. */
    private static boolean near(Entity e, LocalPlayer me) {
        double d = NntzClientConfig.AURA_DISTANCE.get();
        return e.distanceToSqr(me) <= d * d;
    }

    /** Client side only. Cheap: cheap checks first (switch, distance to the local player), then one map lookup. */
    public static void tick(NntzEntity e) {
        Level level = e.level();
        if (!level.isClientSide || !e.isAlive() || e.isInvisible()) return;
        NntzEntityDef def = e.def();
        if (def == null) return;
        LocalPlayer me = Minecraft.getInstance().player;
        double density = density(me);
        if (density <= 0.0D || !near(e, me)) return;
        Aura aura = resolve(def);
        if (aura == NO_AURA) return;
        emit(e, aura, e.getBbWidth(), e.getBbHeight(), def.scale(), density, false, false);
    }

    /** Client side only: the aura of a transformed player (called for every player on the client, local and remote). */
    public static void tickForm(Player p, NntzFormDefs.Form form) {
        Level level = p.level();
        if (!level.isClientSide || !p.isAlive() || p.isInvisible() || p.isSpectator()) return;
        if (!NntzClientConfig.AURA_FORMS.get()) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer me = mc.player;
        double density = density(me);
        if (density <= 0.0D || !near(p, me)) return;
        Aura aura = resolveForm(form);
        if (aura == NO_AURA) return;
        float sc = (float) form.scale();
        boolean self = p == me && mc.options.getCameraType().isFirstPerson(); // keep the sparkles out of your own face
        emit(p, aura, 0.6f * sc, 1.8f * sc, sc, density, true, self);
    }

    private static void emit(Entity e, Aura aura, float w, float h, float sc, double density, boolean form, boolean self) {
        Level level = e.level();
        RandomSource rnd = level.random;
        Style st = aura.style();
        float look = Mth.clamp((float) Math.sqrt(h / 1.8f), 0.85f, 1.8f);            // bigger beings get slightly bigger sparkles
        float body = Mth.clamp((float) Math.sqrt(w * h / 1.1f), 0.7f, 1.8f);         // ...and a few more of them
        float big = look * st.size();

        // ---- sparkles around the body
        double chance = aura.rate() * body * density;
        int n = (int) chance;
        if (rnd.nextDouble() < chance - n) n++;
        for (int i = 0; i < Math.min(n, 6); i++) {
            double ang = rnd.nextDouble() * Math.PI * 2.0D;
            double rad = w * 0.5D + (self ? 0.4D : 0.12D) + rnd.nextDouble() * 0.42D * big;
            double y = switch (st.motion()) {
                case RISE -> e.getY() + rnd.nextDouble() * h * 0.75D;               // born low, drifts up past the body
                case FALL -> e.getY() + h * (0.5D + 0.6D * rnd.nextDouble());       // born high, sinks slowly
                default -> e.getY() + rnd.nextDouble() * h * 1.05D;
            };
            if (self) y = Math.min(y, e.getEyeY() - 0.4D);
            float size = 0.10f * (0.75f + 0.5f * rnd.nextFloat()) * big;
            level.addParticle(NntzParticles.TWINKLE.get(), e.getX() + Math.cos(ang) * rad, y, e.getZ() + Math.sin(ang) * rad,
                    pick(st, rnd), size, st.motion());
        }

        // ---- halo (plain angels) / ring (Divinity): two or three slow "comets" circling the head.
        // The models are taller than the hitbox: the head spans 1.5 - 2.0 * scale blocks (2.04 for the Divinity); a player's is 1.4 - 1.8.
        if (!self && st.halo() != NO_HALO && NntzClientConfig.AURA_HALO.get() && (e.tickCount & 1) == 0) {
            boolean ring = st.halo() == RING;
            int heads = ring ? 3 : 2;
            double r = (ring ? (form ? 0.5D : 0.62D) : 0.28D) * sc;
            double y = e.getY() + sc * (ring ? (form ? 1.62D : 1.88D) : (form ? 2.10D : 2.30D));
            double a = (e.tickCount >> 1) * (ring ? 0.12D : 0.16D);
            float size = (ring ? 0.085f : 0.05f) * look;
            for (int k = 0; k < heads; k++) {
                double ang = a + k * (Math.PI * 2.0D / heads);
                level.addParticle(NntzParticles.TWINKLE.get(), e.getX() + Math.cos(ang) * r, y, e.getZ() + Math.sin(ang) * r,
                        mixWhite(st.a(), 0.5f), size, STILL);
            }
        }
    }
}

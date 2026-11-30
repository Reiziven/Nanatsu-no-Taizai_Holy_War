package com.nanatsu.nntz;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;

/**
 * Threat awareness of the ranked ("biblically accurate") beings.
 * <p>
 * Another mod's entity can make itself untargetable (cancelling the target-change event, hiding from targeting conditions,
 * teams / allies, invisibility...) so that an nntz being never fights back while it is being hurt or erased. A ranked being
 * therefore notices it is under attack in three ways and then FORCES that entity as its target for a while
 * ({@link NntzEntity#getTarget()} returns it, bypassing every target filter), so it keeps fighting it and the normal erase rules
 * of {@link NntzDivine#onHit} apply:
 * <ul>
 *   <li>{@link Kind#HIT}: something tried to hurt it (even if the hit was refused by the rank rules);</li>
 *   <li>{@link Kind#TARGETED}: a foreign mob has it as its attack target (scanned every 10 ticks);</li>
 *   <li>{@link Kind#REMOVAL}: someone tried to remove / kill it behind the API (the culprit is guessed: the nearest living entity
 *       of another mod).</li>
 * </ul>
 * Needs the biblical master switch and {@code biblical.threat.enabled}.
 */
public final class NntzThreat {
    private NntzThreat() {}

    public enum Kind { HIT, TARGETED, REMOVAL }

    /** Whether this being reacts to threats at all (ranked, not a summoned clone, switches on). */
    public static boolean active(NntzEntity e) {
        return NntzDivine.enabled() && NntzConfig.threatEnabled() && e.rank() != NntzRank.NONE && !e.hasSummoner();
    }

    /** Who may be forced as a target: living, foreign to the nntz side, not a creative / spectator player. */
    public static boolean eligible(NntzEntity victim, LivingEntity culprit) {
        if (culprit == victim || !culprit.isAlive() || culprit.isRemoved()) return false;
        if (culprit instanceof NntzEntity || NntzDivine.isNntzSide(culprit)) return false;
        if (culprit instanceof Player p && (p.isCreative() || p.isSpectator())) return false;
        return culprit.level() == victim.level();
    }

    /** Called every 10 ticks by a ranked being: finds foreign mobs that have it as their attack target. */
    public static void scan(NntzEntity e) {
        if (!active(e) || e.level().isClientSide) return;
        double r = NntzConfig.threatRadius();
        AABB box = e.getBoundingBox().inflate(r);
        Mob nearest = null;
        double best = Double.MAX_VALUE;
        for (Mob m : e.level().getEntitiesOfClass(Mob.class, box, m -> m.getTarget() == e && eligible(e, m))) {
            double d = m.distanceToSqr(e);
            if (d < best) {
                best = d;
                nearest = m;
            }
        }
        if (nearest != null) e.noteThreat(nearest, Kind.TARGETED);
    }

    /** Best guess of who is trying to remove {@code e}: the nearest living entity that belongs to another mod (not vanilla, not nntz). */
    public static LivingEntity guessCulprit(NntzEntity e) {
        AABB box = e.getBoundingBox().inflate(Math.max(64.0D, NntzConfig.threatRadius()));
        LivingEntity nearest = null;
        double best = Double.MAX_VALUE;
        for (LivingEntity l : e.level().getEntitiesOfClass(LivingEntity.class, box, l -> eligible(e, l) && foreignMod(l))) {
            double d = l.distanceToSqr(e);
            if (d < best) {
                best = d;
                nearest = l;
            }
        }
        return nearest;
    }

    private static boolean foreignMod(Entity l) {
        String ns = BuiltInRegistries.ENTITY_TYPE.getKey(l.getType()).getNamespace();
        return !ns.equals("minecraft") && !ns.equals(NntzMod.MODID) && !(l instanceof Player);
    }
}

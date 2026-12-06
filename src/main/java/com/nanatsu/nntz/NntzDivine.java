package com.nanatsu.nntz;

import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * Rules of the "biblically accurate" ranks (see {@link NntzRank}). All of it is server-side logic: the client only ever
 * shows what the server decided.
 * <p>
 * The pieces that enforce it:
 * <ul>
 *   <li>{@link NntzEntity#hurt}, {@link NntzEntity#kill}, {@code setHealth}, {@code die}, {@code remove}: the mob protects itself
 *       against everything that goes through the normal game API (damage, /kill, discard, /data, despawn...).</li>
 *   <li>{@link com.nanatsu.nntz.mixin.EntityMixin}: cancels {@code Entity.setRemoved} for an anchored being, which also stops
 *       other mods that call it directly.</li>
 *   <li>{@link NntzGuardian}: if some code deletes an anchored being from the world's entity storage behind the game's back, it is
 *       put back; also carries out the erasures requested by {@link #onHit}.</li>
 *   <li>{@link NntzErase}: the strong discard used by SUPREME beings on foreign entities.</li>
 * </ul>
 */
public final class NntzDivine {
    private NntzDivine() {}

    /** Hits per foreign entity (weak keys: an entity that is gone takes its counter with it). Server thread only. */
    /** Damage taken by every ranked nntz mob (lesser, greater, supreme) and by every player: 25% less. Fixed in code. */
    public static final float DAMAGE_TAKEN = 0.80F;

    /** Damage taken by a player in a transformation: 50% less. */
    public static final float FORM_DAMAGE_TAKEN = 0.50F;

    private static boolean loggedBlock;
    private static final Map<Entity, int[]> HITS = new WeakHashMap<>();

    public static boolean enabled() {
        return NntzConfig.biblicalEnabled();
    }

    public static NntzRank rankOf(Entity entity) {
        if (entity instanceof NntzEntity n) return n.rank();
        // a player in a transformation fights with the rank of that form
        if (entity instanceof net.minecraft.world.entity.player.Player p && !p.level().isClientSide && enabled()) {
            NntzFormDefs.Form form = NntzForms.current(p);
            if (form != null) return NntzConfig.formRank(form);
        }
        return NntzRank.NONE;
    }

    // ------------------------------------------------------------------------------------------------ damage rules

    /**
     * Whether {@code source} may hurt {@code victim} for {@code amount}. Called at the very start of
     * {@link NntzEntity#hurt}; false = the hit is ignored completely (no damage, no knockback, no flash).
     */
    public static boolean allowHurt(NntzEntity victim, DamageSource source, float amount) {
        NntzRank rank = victim.rank();
        if (rank == NntzRank.NONE || !enabled()) return true;
        Entity attacker = source.getEntity();
        // a player in ANY transformation, of any rank, can hurt any nntz entity
        if (attacker instanceof net.minecraft.world.entity.player.Player p && NntzForms.current(p) != null) return true;
        NntzRank attackerRank = rankOf(attacker);
        boolean nntzSide = isNntzSide(attacker);
        return switch (rank) {
            case LESSER -> true; // the minimum-damage rule is checked later, on the FINAL damage: see lesserBlocks (LivingIncomingDamageEvent)
            case GREATER -> allowedBy(NntzConfig.greaterHurtBy(), attackerRank, nntzSide);
            case SUPREME -> allowedBy(NntzConfig.supremeHurtBy(), attackerRank, nntzSide);
            default -> true;
        };
    }

    /**
     * LESSER rule, checked on the FINAL damage after every other mod's multipliers (Curios items, enchant/attribute mods...) have run.
     * {@code finalAmount} is what the incoming-damage event holds at the lowest priority; hurt() already applied DAMAGE_TAKEN to it,
     * so the configured minimum is scaled the same way. True = the hit is too weak and must be ignored.
     */
    public static boolean lesserBlocks(NntzEntity victim, DamageSource source, float finalAmount) {
        if (!enabled() || victim.rank() != NntzRank.LESSER) return false;
        Entity attacker = source.getEntity();
        if (attacker instanceof net.minecraft.world.entity.player.Player p && NntzForms.current(p) != null) return false;
        if (isNntzSide(attacker)) return false;
        return finalAmount <= NntzConfig.lesserMinDamage() * DAMAGE_TAKEN;
    }

    /** GREATER rank and above (mobs and players in such a form) take no knockback at all, from any source. */
    public static boolean noKnockback(Entity e) {
        return e != null && !e.level().isClientSide && enabled() && rankOf(e).atLeast(NntzRank.GREATER);
    }

    /** An nntz mob, or a player in a transformation: the "nntz side" of a fight. */
    public static boolean isNntzSide(Entity e) {
        if (e instanceof NntzEntity) return true;
        return e instanceof net.minecraft.world.entity.player.Player p && !p.level().isClientSide && NntzForms.current(p) != null;
    }

    private static boolean allowedBy(NntzConfig.HurtPolicy policy, NntzRank attackerRank, boolean nntzSide) {
        return switch (policy) {
            case NOBODY -> false;
            case SUPREME_ONLY -> attackerRank == NntzRank.SUPREME;
            case GREATER_AND_ABOVE -> attackerRank.atLeast(NntzRank.GREATER);
            case ANY_NNTZ -> nntzSide;
        };
    }

    /** True for the ranks whose health may only go down through {@link #allowHurt} (GREATER and SUPREME, plus LESSER). */
    public static boolean guardsHealth(NntzEntity e) {
        return e.rank() != NntzRank.NONE && enabled();
    }

    /** True for the ranks chosen in {@code biblical.healthGuard.*}: raw health writes are refused / undone for them. */
    public static boolean tamperGuarded(NntzEntity e) {
        return enabled() && NntzConfig.healthGuardCovers(e.rank());
    }

    /** True if {@code /kill} must do nothing to this being. */
    public static boolean blocksKillCommand(NntzEntity e) {
        if (!enabled()) return false;
        return switch (e.rank()) {
            case GREATER, SUPREME -> true;
            case LESSER -> NntzConfig.lesserBlockKill();
            default -> false;
        };
    }

    // ------------------------------------------------------------------------------------------------ anchoring

    /**
     * Whether this being currently cannot be removed from the world. A being whose health reached 0 (only possible through an
     * allowed hit, i.e. another SUPREME one) is no longer anchored, so its death animation and removal run normally.
     */
    public static boolean isAnchored(NntzEntity e) {
        if (e.level().isClientSide || e.isInternalRemoval() || !enabled()) return false;
        if (!e.healthTrustedAlive()) return false;
        return switch (e.rank()) {
            case SUPREME -> NntzConfig.supremeAnchored();
            case GREATER -> NntzConfig.greaterAnchored();
            default -> false;
        };
    }

    /** Used by the {@code Entity.setRemoved} mixin. */
    public static boolean blocksRemoval(Entity entity) {
        boolean block = entity instanceof NntzEntity n && isAnchored(n);
        if (block) ((NntzEntity) entity).noteRemovalAttempt();
        if (block && !loggedBlock) {
            loggedBlock = true;
            NntzMod.LOGGER.info("[nntz] anchor mixin is active: a removal of {} was refused", entity.getType().getDescriptionId());
        }
        return block;
    }

    // ------------------------------------------------------------------------------------------------ erasing foreign entities

    /**
     * Called whenever {@code attacker} lands (or tries to land) a hit on {@code target}. After the configured number of hits on
     * the same foreign entity the target is erased (see {@link NntzErase}).
     */
    public static void onHit(Entity attacker, Entity target) {
        if (!(attacker instanceof NntzEntity a) || a.level().isClientSide || !enabled()) return;
        boolean mid = isMid(a);
        int needed = mid ? NntzConfig.midEraseHits() : NntzConfig.eraseHits(a.rank());
        if (needed < 0 || target == null) return;
        Entity victim = NntzErase.resolve(target);
        if (victim == null || NntzErase.isProtected(victim)) return;
        if (mid) { // mid-tier: plain discard() after N hits, no FORCE / ERASE, no escalation
            if (needed > 0) {
                int[] c = HITS.computeIfAbsent(victim, k -> new int[1]);
                if (++c[0] < needed) return;
                HITS.remove(victim);
            }
            NntzErase.request(victim, NntzConfig.EraseMode.DISCARD, a, false);
            return;
        }
        if (needed == 0) { // instant: no counting
            NntzErase.request(victim, NntzConfig.eraseMode(a.rank()), a);
            return;
        }
        int[] counter = HITS.computeIfAbsent(victim, k -> new int[1]);
        if (++counter[0] >= needed) {
            HITS.remove(victim);
            NntzErase.request(victim, NntzConfig.eraseMode(a.rank()), a);
        }
    }

    /** A mid-tier being (config {@code biblical.erase.midEntities}): erases with a plain discard after a number of hits. */
    private static boolean isMid(NntzEntity a) {
        return a.def() != null && NntzConfig.isMidEntity(a.def().name());
    }

    /** A transformed player hit (or tried to hit) {@code target}: same counting as {@link #onHit}, with the player's own setting. */
    public static void onPlayerHit(net.minecraft.world.entity.player.Player player, Entity target) {
        if (player.level().isClientSide || !enabled() || target == null) return;
        int needed = NntzConfig.formEraseHits();
        if (needed < 0) return;
        Entity victim = NntzErase.resolve(target);
        if (victim == null || NntzErase.isProtected(victim)) return;
        if (needed > 0) {
            int[] counter = HITS.computeIfAbsent(victim, k -> new int[1]);
            if (++counter[0] < needed) return;
            HITS.remove(victim);
        }
        NntzErase.request(victim, NntzConfig.eraseMode(), player);
    }

    /**
     * Called every few ticks by a ranked being with its current attack target: with {@code eraseAfterHits = 0} the target is erased
     * the moment it becomes the target, before it can do anything (the fight against mobs that erase on their first tick).
     */
    public static void onTarget(NntzEntity a, Entity target) {
        if (target == null || a.level().isClientSide || !enabled() || isMid(a) || NntzConfig.eraseHits(a.rank()) != 0) return;
        Entity victim = NntzErase.resolve(target);
        if (victim == null || victim.isRemoved() || NntzErase.isProtected(victim)) return;
        NntzErase.request(victim, NntzConfig.eraseMode(a.rank()), a);
    }

    /** Hits {@code target} has taken from ranked beings so far (for debugging). */
    public static int hitsOn(Entity target) {
        int[] c = HITS.get(target);
        return c == null ? 0 : c[0];
    }
}
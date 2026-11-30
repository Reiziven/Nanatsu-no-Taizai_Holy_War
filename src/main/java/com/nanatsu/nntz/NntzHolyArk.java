package com.nanatsu.nntz;

import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.function.Predicate;

/**
 * "Holy Ark" (goddess clan, form rank GREATER and above): the holy twin of the Dark Sphere. A huge sphere of sacred light is drawn
 * around the caster and stays for {@link #DURATION_TICKS} (a huge sphere model drawn by the client, see NntzDarkSphereRenderer, with the holy_ark texture). Every {@link #PULSE_TICKS} it hurts every enemy of the caster inside it, so it is damage over time
 * and the only way out is to leave the sphere. No block damage; nobody who is not the caster's enemy is touched.
 */
@EventBusSubscriber(modid = NntzMod.MODID)
public final class NntzHolyArk {
    private NntzHolyArk() {}

    /** Radius of the sphere, in blocks. */
    public static final double RADIUS = 18.0;
    /** How long the sphere stays (10s). */
    public static final int DURATION_TICKS = 10 * 20;
    /** Ticks between two damage pulses. */
    public static final int PULSE_TICKS = 10;
    /** Damage of every pulse to every enemy inside (20 pulses: 1350 in total if you stay in all of it). */
    public static final float PULSE_DAMAGE = 67.5f;
    /** Seconds between two casts. */
    public static final int COOLDOWN_SECONDS = 40;

    private static final DustParticleOptions GOLD = new DustParticleOptions(new Vector3f(1.0f, 0.78f, 0.25f), 3.0f);

    private static final class Active {
        final ServerLevel level;
        final LivingEntity caster;
        final Vec3 center;
        final float damage;
        final Predicate<LivingEntity> filter;
        int age;
        NntzEffectEntity visual; // the big holy sphere, drawn by the client (no particles)

        Active(ServerLevel level, LivingEntity caster, Vec3 center, float damage, Predicate<LivingEntity> filter) {
            this.level = level;
            this.caster = caster;
            this.center = center;
            this.damage = damage;
            this.filter = filter;
        }
    }

    /** Spheres that are still up. Server thread only. */
    private static final List<Active> ACTIVE = new ArrayList<>();

    /** Opens a sphere of holy light at {@code center} that hurts what {@code filter} accepts, {@code damage} per pulse. */
    public static void cast(ServerLevel level, LivingEntity caster, Vec3 center, float damage, Predicate<LivingEntity> filter) {
        Active sphere = new Active(level, caster, center, damage, filter);
        EntityType<NntzEffectEntity> type = NntzMod.effectType("holy_ark");
        if (type != null) {
            NntzEffectEntity visual = type.create(level);
            if (visual != null) {
                visual.setPos(center.x, center.y, center.z);
                level.addFreshEntity(visual);
                sphere.visual = visual;
            }
        }
        ACTIVE.add(sphere);
        level.playSound(null, center.x, center.y, center.z, SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 3.0f, 0.8f);
    }

    /** A player in a goddess-clan form (GREATER and above) opens the sphere around themselves; it hurts what the player may hurt. */
    public static void castByPlayer(ServerPlayer owner) {
        cast(owner.serverLevel(), owner, owner.position(), PULSE_DAMAGE, e -> NntzNebula.canTarget(owner, e));
    }

    /** True when a player in {@code form} has the Holy Ark: goddess clan (hybrids are not) and form rank GREATER or above (rank editable in the config). */
    public static boolean hasArk(NntzFormDefs.Form form) {
        return form != null && NntzClan.clanOf(form) == NntzClan.Clan.HOLY && NntzConfig.formRank(form).atLeast(NntzRank.GREATER);
    }

    // ------------------------------------------------------------------ mobs (archangels)
    private static final String MOB_NEXT_KEY = "nntz_holy_ark_next";

    /**
     * Called every server tick by the mob itself: every archangel (family "arcanjo") of rank GREATER or above opens the Holy Ark
     * when its target is close, against whatever it is hostile to. Ranks come from the config, like the players' rule.
     */
    public static void tickMob(NntzEntity mob) {
        if (mob.level().isClientSide || !(mob.level() instanceof ServerLevel level) || !mob.isAlive() || mob.def() == null) return;
        LivingEntity target = mob.getTarget();
        long now = level.getGameTime();
        if (target == null || !target.isAlive() || now < mob.getPersistentData().getLong(MOB_NEXT_KEY)) return;
        if (!mob.def().hasFamily("arcanjo") || !NntzConfig.rank(mob.def()).atLeast(NntzRank.GREATER)) return;
        if (mob.distanceToSqr(target) > 14.0 * 14.0 || mob.getRandom().nextInt(40) != 0) return;
        mob.getPersistentData().putLong(MOB_NEXT_KEY, now + COOLDOWN_SECONDS * 20L);
        float damage = (float) (PULSE_DAMAGE * NntzConfig.mult(mob.def().name(), NntzConfig.Stat.DAMAGE));
        cast(level, mob, mob.position(), damage, e -> NntzLightCircle.isTargetOf(mob, e));
    }

    // ------------------------------------------------------------------ drawing and damage
    private static void pulse(Active s) {
        ServerLevel level = s.level;
        Vec3 c = s.center;
        AABB box = new AABB(c.x - RADIUS, c.y - RADIUS, c.z - RADIUS, c.x + RADIUS, c.y + RADIUS, c.z + RADIUS);
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, box, e -> e != s.caster && e.isAlive() && s.filter.test(e))) {
            double dx = e.getX() - c.x, dy = e.getY() + e.getBbHeight() * 0.5 - c.y, dz = e.getZ() - c.z;
            if (dx * dx + dy * dy + dz * dz > RADIUS * RADIUS) continue;
            e.invulnerableTime = 0;
            e.hurt(level.damageSources().indirectMagic(s.caster, s.caster), s.damage);
            level.sendParticles(GOLD, e.getX(), e.getY() + e.getBbHeight() * 0.5, e.getZ(), 12, 0.4, 0.6, 0.4, 0.05);
            level.sendParticles(ParticleTypes.END_ROD, e.getX(), e.getY() + e.getBbHeight() * 0.5, e.getZ(), 6, 0.3, 0.6, 0.3, 0.08);
        }
        level.playSound(null, c.x, c.y, c.z, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 2.5f, 0.6f);
    }

    private static void tickAll() {
        if (ACTIVE.isEmpty()) return;
        for (Iterator<Active> it = ACTIVE.iterator(); it.hasNext(); ) {
            Active s = it.next();
            if (s.caster.isRemoved() || !s.caster.isAlive() || s.caster.level() != s.level || s.age >= DURATION_TICKS) {
                if (s.age >= DURATION_TICKS) s.level.playSound(null, s.center.x, s.center.y, s.center.z, SoundEvents.BEACON_DEACTIVATE, SoundSource.PLAYERS, 3.0f, 1.2f);
                if (s.visual != null) s.visual.discard();
                it.remove();
                continue;
            }
            s.age++;
            if (s.age % PULSE_TICKS == 0) pulse(s);
        }
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        tickAll();
    }
}

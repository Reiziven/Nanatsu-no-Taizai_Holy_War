package com.nanatsu.nntz;

import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import org.joml.Vector3f;

import java.util.Set;

/**
 * "Wind Shield" (Sariel): a swirling shield of wind wraps the caster for {@link #DURATION_TICKS}. While it is up every hit the
 * caster would take (except /kill and the void) is redirected to the shield instead: the shield has its own health, a fraction of
 * the caster's max health ({@link #SHIELD_HEALTH_FRACTION}), and the caster takes nothing. When the shield runs out it breaks and only
 * the damage it could not absorb goes through. Works for the mobs in {@link #SHIELD_MOBS} and for players in a form that copies one of them.
 */
@EventBusSubscriber(modid = NntzMod.MODID)
public final class NntzWindShield {
    private NntzWindShield() {}

    /** How long the shield lasts (10s). */
    public static final int DURATION_TICKS = 10 * 20;
    /** Health of the shield, as a fraction of the caster's max health. */
    public static final float SHIELD_HEALTH_FRACTION = 0.5f;
    /** Seconds between two casts. */
    public static final int COOLDOWN_SECONDS = 25;

    private static final Set<String> SHIELD_MOBS = Set.of("sariel", "sariel_end");

    private static final String UNTIL_KEY = "nntz_wind_shield_until";
    private static final String HEALTH_KEY = "nntz_wind_shield_hp";
    private static final String MOB_NEXT_KEY = "nntz_wind_shield_next";

    private static final DustParticleOptions MINT = new DustParticleOptions(new Vector3f(0.6f, 1.0f, 0.85f), 0.9f);
    private static final DustParticleOptions WHITE = new DustParticleOptions(new Vector3f(0.95f, 1.0f, 1.0f), 0.8f);

    /** True when the mob with this definition name can cast the shield (a form copying it gets the ability too). */
    public static boolean hasShield(String mobName) {
        return SHIELD_MOBS.contains(mobName);
    }

    public static boolean active(LivingEntity e) {
        return e.level().getGameTime() <= e.getPersistentData().getLong(UNTIL_KEY) && e.getPersistentData().getFloat(HEALTH_KEY) > 0.0f;
    }

    /** Raises the shield around {@code owner} (server side). */
    public static void activate(LivingEntity owner) {
        owner.getPersistentData().putLong(UNTIL_KEY, owner.level().getGameTime() + DURATION_TICKS);
        owner.getPersistentData().putFloat(HEALTH_KEY, Math.max(1.0f, owner.getMaxHealth() * SHIELD_HEALTH_FRACTION));
        if (owner.level() instanceof ServerLevel level) {
            level.playSound(null, owner.getX(), owner.getY(), owner.getZ(), SoundEvents.ENDER_DRAGON_FLAP, SoundSource.PLAYERS, 1.2f, 1.3f);
            level.sendParticles(ParticleTypes.CLOUD, owner.getX(), owner.getY() + 1.0, owner.getZ(), 30, 0.8, 0.9, 0.8, 0.12);
        }
    }

    private static void breakShield(LivingEntity owner) {
        owner.getPersistentData().putLong(UNTIL_KEY, 0L);
        owner.getPersistentData().putFloat(HEALTH_KEY, 0.0f);
        if (owner.level() instanceof ServerLevel level) {
            level.sendParticles(ParticleTypes.CLOUD, owner.getX(), owner.getY() + 1.0, owner.getZ(), 60, 1.0, 1.0, 1.0, 0.25);
            level.playSound(null, owner.getX(), owner.getY(), owner.getZ(), SoundEvents.GLASS_BREAK, SoundSource.PLAYERS, 1.0f, 1.6f);
        }
    }

    // ------------------------------------------------------------------ mob (Sariel)
    /** Called every server tick by the mob itself: Sariel raises the shield when an enemy is close or she has just been hurt. */
    public static void tickMob(NntzEntity mob) {
        if (mob.level().isClientSide || !(mob.level() instanceof ServerLevel level) || !mob.isAlive() || mob.def() == null || !hasShield(mob.def().name())) return;
        if (active(mob)) {
            draw(level, mob);
            return;
        }
        LivingEntity target = mob.getTarget();
        long now = level.getGameTime();
        if (target == null || !target.isAlive() || now < mob.getPersistentData().getLong(MOB_NEXT_KEY)) return;
        boolean hurt = mob.hurtTime > 0;
        if (!hurt && (mob.distanceToSqr(target) > 16.0 * 16.0 || mob.getRandom().nextInt(60) != 0)) return;
        mob.getPersistentData().putLong(MOB_NEXT_KEY, now + COOLDOWN_SECONDS * 20L);
        activate(mob);
    }

    // ------------------------------------------------------------------ drawing
    private static final double GOLDEN_ANGLE = 2.399963229728653;

    /** The shield is a sphere of wind: an evenly spread shell of particles that slowly turns, with three streams racing around it. */
    private static void draw(ServerLevel level, LivingEntity e) {
        double h = e.getBbHeight();
        double r = Math.max(1.3, h * 0.5 + 0.45);
        double cx = e.getX(), cy = e.getY() + h * 0.5, cz = e.getZ();
        double spin = e.tickCount * 0.12;
        int n = 36;
        for (int i = 0; i < n; i++) { // the shell, points on a golden-angle spiral so the whole sphere is covered
            double y = 1.0 - 2.0 * (i + 0.5) / n;
            double ring = Math.sqrt(Math.max(0.0, 1.0 - y * y));
            double a = i * GOLDEN_ANGLE + spin;
            level.sendParticles(i % 3 == 0 ? WHITE : MINT, cx + Math.cos(a) * ring * r, cy + y * r, cz + Math.sin(a) * ring * r, 1, 0, 0, 0, 0);
        }
        for (int k = 0; k < 3; k++) { // streams of wind circling the sphere at different heights, in opposite directions
            double lat = (k - 1) * 0.55;
            double rr = r * Math.sqrt(1.0 - lat * lat);
            double dir = k % 2 == 0 ? 1.0 : -1.0;
            for (int j = 0; j < 8; j++) {
                double a = dir * spin * 2.5 + j * (2.0 * Math.PI / 8.0);
                level.sendParticles(WHITE, cx + Math.cos(a) * rr, cy + lat * r, cz + Math.sin(a) * rr, 1, 0, 0, 0, 0);
            }
        }
        if (e.tickCount % 3 == 0) { // puffs of cloud blowing along the surface
            for (int k = 0; k < 2; k++) {
                double a = level.random.nextDouble() * Math.PI * 2.0;
                double y = level.random.nextDouble() * 2.0 - 1.0;
                double ring = Math.sqrt(1.0 - y * y);
                level.sendParticles(ParticleTypes.CLOUD, cx + Math.cos(a) * ring * r, cy + y * r, cz + Math.sin(a) * ring * r, 0, -Math.sin(a) * 0.12, 0, Math.cos(a) * 0.12, 1.0);
            }
        }
    }

    @SubscribeEvent
    public static void onTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (event.player instanceof ServerPlayer p && active(p) && p.level() instanceof ServerLevel level) draw(level, p);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onDamage(LivingHurtEvent event) {
        LivingEntity owner = event.getEntity();
        if (owner.level().isClientSide || !active(owner)) return;
        if (event.getSource().is(DamageTypeTags.BYPASSES_INVULNERABILITY)) return; // /kill, void
        float left = absorb(owner, event.getAmount());
        if (left <= 0.0f) event.setCanceled(true);
        else event.setAmount(left);
    }

    /** Redirects the damage to the shield. Returns the damage that is left to take (0 = the shield took it all). */
    private static float absorb(LivingEntity owner, float amount) {
        float hp = owner.getPersistentData().getFloat(HEALTH_KEY);
        if (owner.level() instanceof ServerLevel level) {
            level.sendParticles(ParticleTypes.CLOUD, owner.getX(), owner.getY() + owner.getBbHeight() * 0.5, owner.getZ(), 12, 0.5, 0.6, 0.5, 0.1);
            level.playSound(null, owner.getX(), owner.getY(), owner.getZ(), SoundEvents.PLAYER_ATTACK_KNOCKBACK, SoundSource.PLAYERS, 0.9f, 1.6f);
        }
        if (amount < hp) {
            owner.getPersistentData().putFloat(HEALTH_KEY, hp - amount);
            return 0.0f;
        }
        breakShield(owner);
        return amount - hp;
    }
}

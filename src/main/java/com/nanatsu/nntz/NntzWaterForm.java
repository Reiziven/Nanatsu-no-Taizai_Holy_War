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
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import org.joml.Vector3f;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.world.entity.Entity;

/**
 * "Water Form" (Tarmiel, and a player in a form that copies it: Oceano): the body turns to water for {@link #DURATION_TICKS}.
 * Every hit passes straight through it: all damage is avoided (except /kill and the void), fire is put out, and each hit
 * only makes the water ripple. The body is drawn as water: a dense veil of blue particles filling the silhouette, streams
 * pouring off the arms, a ripple running up the torso, and the legs melting into a splashing pool at the feet.
 * Cooldown {@link #COOLDOWN_SECONDS} seconds. Tarmiel uses it by herself when she is being hit.
 */
@EventBusSubscriber(modid = NntzMod.MODID)
public final class NntzWaterForm {
    private NntzWaterForm() {}

    /** How long the body stays water (8s). */
    public static final int DURATION_TICKS = 8 * 20;
    /** Seconds between two casts. */
    public static final int COOLDOWN_SECONDS = 30;

    private static final Set<String> MOBS = Set.of("tarmiel", "tarmiel_end");
    private static final String UNTIL_KEY = "nntz_water_form_until";
    private static final String MOB_NEXT_KEY = "nntz_water_form_next";

    private static final DustParticleOptions BLUE = new DustParticleOptions(new Vector3f(0.2f, 0.55f, 1.0f), 1.2f);
    private static final DustParticleOptions AQUA = new DustParticleOptions(new Vector3f(0.45f, 0.95f, 0.95f), 1.0f);
    private static final DustParticleOptions DEEP = new DustParticleOptions(new Vector3f(0.1f, 0.3f, 0.8f), 1.4f);

    /** Client side: entity id -> game time at which its water body ends. */
    private static final Map<Integer, Long> CLIENT_UNTIL = new ConcurrentHashMap<>();

    /** Client side: called by the network handler (until <= 0 = the water body ended). */
    public static void clientSet(int entityId, long until) {
        if (until <= 0L) CLIENT_UNTIL.remove(entityId);
        else CLIENT_UNTIL.put(entityId, until);
    }

    /** Client side: true while this entity is drawn as a body of water. */
    public static boolean clientActive(Entity e) {
        Long until = CLIENT_UNTIL.get(e.getId());
        if (until == null) return false;
        if (e.level().getGameTime() > until) {
            CLIENT_UNTIL.remove(e.getId());
            return false;
        }
        return true;
    }

    public static boolean hasForm(String mobName) {
        return MOBS.contains(mobName);
    }

    public static boolean active(LivingEntity e) {
        return e.level().getGameTime() <= e.getPersistentData().getLong(UNTIL_KEY);
    }

    /** The body turns to water (server side). */
    public static void activate(LivingEntity owner) {
        long until = owner.level().getGameTime() + DURATION_TICKS;
        owner.getPersistentData().putLong(UNTIL_KEY, until);
        owner.clearFire();
        if (!owner.level().isClientSide) NntzFormSync.broadcastWater(owner, until); // clients draw the body as water
        if (owner.level() instanceof ServerLevel level) {
            level.playSound(null, owner.getX(), owner.getY(), owner.getZ(), SoundEvents.PLAYER_SPLASH_HIGH_SPEED, SoundSource.PLAYERS, 1.3f, 0.7f);
            level.sendParticles(ParticleTypes.SPLASH, owner.getX(), owner.getY() + 1.0, owner.getZ(), 80, 0.6, 0.9, 0.6, 0.3);
        }
    }

    /** Ends the form early (used when the form is removed). */
    public static void end(LivingEntity owner) {
        owner.getPersistentData().putLong(UNTIL_KEY, 0L);
        if (!owner.level().isClientSide) NntzFormSync.broadcastWater(owner, 0L);
    }

    private static void tickLiving(LivingEntity e) {
        if (!(e.level() instanceof ServerLevel level) || !active(e)) return;
        e.clearFire();
        draw(level, e);
        long left = e.getPersistentData().getLong(UNTIL_KEY) - level.getGameTime();
        if (left == 0) { // melts back into flesh
            level.sendParticles(ParticleTypes.SPLASH, e.getX(), e.getY() + e.getBbHeight() * 0.5, e.getZ(), 60, 0.5, 0.8, 0.5, 0.2);
            level.playSound(null, e.getX(), e.getY(), e.getZ(), SoundEvents.GENERIC_SPLASH, SoundSource.PLAYERS, 1.0f, 1.2f);
        }
    }

    // ------------------------------------------------------------------ mob (Tarmiel)
    /** Called every server tick by the mob itself: Tarmiel turns to water when she is hit. */
    public static void tickMob(NntzEntity mob) {
        if (mob.level().isClientSide || !mob.isAlive() || mob.def() == null || !hasForm(mob.def().name())) return;
        if (active(mob)) {
            tickLiving(mob);
            return;
        }
        long now = mob.level().getGameTime();
        if (mob.getTarget() == null || now < mob.getPersistentData().getLong(MOB_NEXT_KEY)) return;
        if (mob.hurtTime > 0 && mob.getRandom().nextInt(3) == 0) {
            mob.getPersistentData().putLong(MOB_NEXT_KEY, now + COOLDOWN_SECONDS * 20L);
            activate(mob);
        }
    }

    // ------------------------------------------------------------------ player (Oceano)
    @SubscribeEvent
    public static void onTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (event.player instanceof ServerPlayer p && active(p)) {
            if (NntzForms.current(p) == null) end(p); else tickLiving(p);
        }
    }

    /** Every hit passes through the water body (except /kill and the void). */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onDamage(LivingAttackEvent event) {
        LivingEntity owner = event.getEntity();
        if (owner.level().isClientSide || !active(owner)) return;
        if (event.getSource().is(DamageTypeTags.BYPASSES_INVULNERABILITY)) return;
        event.setCanceled(true);
        ripple(owner);
    }

    private static void ripple(LivingEntity owner) {
        if (owner.level() instanceof ServerLevel level) {
            level.sendParticles(ParticleTypes.SPLASH, owner.getX(), owner.getY() + owner.getBbHeight() * 0.55, owner.getZ(), 25, 0.35, 0.5, 0.35, 0.25);
            level.sendParticles(ParticleTypes.BUBBLE_POP, owner.getX(), owner.getY() + owner.getBbHeight() * 0.55, owner.getZ(), 8, 0.4, 0.5, 0.4, 0.02);
            level.playSound(null, owner.getX(), owner.getY(), owner.getZ(), SoundEvents.PLAYER_SPLASH, SoundSource.PLAYERS, 0.7f, 1.5f);
        }
    }

    /**
     * Draws the water body. Everything follows the body's real yaw, so arms stay at the sides when it turns.
     * Torso: a dense veil of dust spread through the silhouette; a bright ripple ring climbs it. Arms: streams that pour
     * downward. Legs: the lower third thickens and melts into a pool of splashes at the feet.
     */
    private static void draw(ServerLevel level, LivingEntity e) {
        double h = e.getBbHeight();
        double w = Math.max(0.5, e.getBbWidth());
        double x = e.getX(), y = e.getY(), z = e.getZ();
        double yaw = Math.toRadians(e.yBodyRot);
        double sx = -Math.cos(yaw), sz = -Math.sin(yaw); // unit vector pointing to the entity's side (arm direction)
        int t = e.tickCount;
        var rnd = level.random;

        for (int i = 0; i < 5; i++) { // the veil: torso and head, a little wider than the body, the wobble gives the "liquid" look
            double a = rnd.nextDouble() * Math.PI * 2.0;
            double rr = w * 0.55 * Math.sqrt(rnd.nextDouble());
            double yy = h * (0.3 + 0.7 * rnd.nextDouble());
            level.sendParticles(i % 3 == 0 ? AQUA : BLUE, x + Math.cos(a) * rr, y + yy, z + Math.sin(a) * rr, 1, 0, 0, 0, 0);
        }
        for (int i = 0; i < 4; i++) { // the legs: thicker, deeper blue, liquid thickening towards the floor
            double a = rnd.nextDouble() * Math.PI * 2.0;
            double yy = h * 0.32 * rnd.nextDouble();
            double rr = w * (0.45 + 0.35 * (1.0 - yy / (h * 0.32))) * Math.sqrt(rnd.nextDouble());
            level.sendParticles(DEEP, x + Math.cos(a) * rr, y + yy, z + Math.sin(a) * rr, 1, 0, 0, 0, 0);
        }
        double ring = (t * 0.07) % 1.0; // a bright ripple climbing the body
        double ry = y + ring * h;
        double rw = w * (0.6 + 0.2 * Math.sin(ring * Math.PI));
        for (int i = 0; i < 10; i++) {
            double a = i * Math.PI * 0.2 + t * 0.4;
            level.sendParticles(AQUA, x + Math.cos(a) * rw, ry, z + Math.sin(a) * rw, 1, 0, 0, 0, 0);
        }
        for (int side = -1; side <= 1; side += 2) { // arms: streams of water pouring down the sides
            double ax = x + sx * side * (w * 0.5 + 0.12), az = z + sz * side * (w * 0.5 + 0.12);
            double top = y + h * 0.78;
            for (int k = 0; k < 4; k++) {
                double yy = top - rnd.nextDouble() * h * 0.38;
                level.sendParticles(BLUE, ax + (rnd.nextDouble() - 0.5) * 0.12, yy, az + (rnd.nextDouble() - 0.5) * 0.12, 1, 0, 0, 0, 0);
            }
            if (t % 2 == 0) level.sendParticles(ParticleTypes.FALLING_WATER, ax, top - h * 0.3, az, 1, 0.05, 0.02, 0.05, 0.0);
            if (t % 3 == 0) level.sendParticles(ParticleTypes.DRIPPING_WATER, ax, top - h * 0.38, az, 1, 0.03, 0.0, 0.03, 0.0);
        }
        if (t % 2 == 0) { // the pool at the feet
            for (int i = 0; i < 4; i++) {
                double a = rnd.nextDouble() * Math.PI * 2.0;
                level.sendParticles(ParticleTypes.SPLASH, x + Math.cos(a) * w * 0.7, y + 0.05, z + Math.sin(a) * w * 0.7, 1, 0.05, 0.0, 0.05, 0.0);
            }
        }
        if (t % 4 == 0) level.sendParticles(ParticleTypes.BUBBLE, x, y + h * 0.5, z, 2, w * 0.4, h * 0.35, w * 0.4, 0.02);
        if (t % 20 == 0) level.playSound(null, x, y, z, SoundEvents.BUBBLE_COLUMN_UPWARDS_AMBIENT, SoundSource.PLAYERS, 0.5f, 1.0f);
    }
}

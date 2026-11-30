package com.nanatsu.nntz;

import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import org.joml.Vector3f;

import java.util.Set;

/**
 * "Water Regeneration" (Tarmiel, and a player in a form that copies it: Oceano): a swirl of water wraps the body for
 * {@link #DURATION_TICKS} and heals {@link #HEAL_TOTAL} (500) health in {@link #PULSES} equal pulses (no potion effect, so milk
 * cannot remove it). Cooldown {@link #COOLDOWN_SECONDS} seconds. Tarmiel casts it by herself when she is badly hurt in a fight.
 */
@EventBusSubscriber(modid = NntzMod.MODID)
public final class NntzWaterRegen {
    private NntzWaterRegen() {}

    /** Health restored by one cast. */
    public static final float HEAL_TOTAL = 500.0f;
    /** Seconds between two casts. */
    public static final int COOLDOWN_SECONDS = 20;
    /** How long the water swirls around the body (2s); the healing is spread over it. */
    public static final int DURATION_TICKS = 40;
    private static final int PULSE_INTERVAL = 5;
    private static final int PULSES = DURATION_TICKS / PULSE_INTERVAL;

    private static final Set<String> MOBS = Set.of("tarmiel", "tarmiel_end");
    private static final String UNTIL_KEY = "nntz_water_regen_until";
    private static final String MOB_NEXT_KEY = "nntz_water_regen_next";

    private static final DustParticleOptions BLUE = new DustParticleOptions(new Vector3f(0.25f, 0.6f, 1.0f), 1.0f);
    private static final DustParticleOptions AQUA = new DustParticleOptions(new Vector3f(0.4f, 0.95f, 0.9f), 0.9f);
    private static final double GOLDEN_ANGLE = 2.399963229728653;

    /** True when the mob with this definition name has the ability (a form copying it gets it too). */
    public static boolean hasRegen(String mobName) {
        return MOBS.contains(mobName);
    }

    public static boolean active(LivingEntity e) {
        return e.level().getGameTime() <= e.getPersistentData().getLong(UNTIL_KEY);
    }

    /** The water wraps {@code owner} and starts healing (server side). */
    public static void activate(LivingEntity owner) {
        owner.getPersistentData().putLong(UNTIL_KEY, owner.level().getGameTime() + DURATION_TICKS);
        if (owner.level() instanceof ServerLevel level) {
            level.playSound(null, owner.getX(), owner.getY(), owner.getZ(), SoundEvents.PLAYER_SPLASH_HIGH_SPEED, SoundSource.PLAYERS, 1.2f, 0.9f);
            level.playSound(null, owner.getX(), owner.getY(), owner.getZ(), SoundEvents.BUBBLE_COLUMN_UPWARDS_AMBIENT, SoundSource.PLAYERS, 1.0f, 1.0f);
            level.sendParticles(ParticleTypes.SPLASH, owner.getX(), owner.getY() + 1.0, owner.getZ(), 50, 0.7, 0.9, 0.7, 0.2);
        }
    }

    /** Runs every tick for an entity with the ability: heals in pulses and draws the water while it is up. */
    private static void tickLiving(LivingEntity e) {
        if (!(e.level() instanceof ServerLevel level) || !active(e)) return;
        long left = e.getPersistentData().getLong(UNTIL_KEY) - level.getGameTime();
        draw(level, e);
        long elapsed = DURATION_TICKS - left;
        if (e.isAlive() && elapsed > 0 && elapsed % PULSE_INTERVAL == 0) {
            e.heal(HEAL_TOTAL / PULSES);
            level.sendParticles(ParticleTypes.HAPPY_VILLAGER, e.getX(), e.getY() + e.getBbHeight() * 0.5, e.getZ(), 3, 0.4, 0.6, 0.4, 0.0);
        }
    }

    // ------------------------------------------------------------------ mob (Tarmiel)
    /** Called every server tick by the mob itself: Tarmiel heals herself when a fight has cost her a lot of health. */
    public static void tickMob(NntzEntity mob) {
        if (mob.level().isClientSide || !mob.isAlive() || mob.def() == null || !hasRegen(mob.def().name())) return;
        if (active(mob)) {
            tickLiving(mob);
            return;
        }
        long now = mob.level().getGameTime();
        if (mob.getTarget() == null || now < mob.getPersistentData().getLong(MOB_NEXT_KEY)) return;
        float missing = mob.getMaxHealth() - mob.getHealth();
        if (missing < HEAL_TOTAL && mob.getHealth() > mob.getMaxHealth() * 0.5f) return; // wait until the heal is worth it
        if (missing <= 0.0f) return;
        mob.getPersistentData().putLong(MOB_NEXT_KEY, now + COOLDOWN_SECONDS * 20L);
        activate(mob);
    }

    // ------------------------------------------------------------------ player (Oceano)
    @SubscribeEvent
    public static void onTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (event.player instanceof ServerPlayer p && NntzForms.current(p) != null) tickLiving(p);
    }

    /** A spiral of water droplets rising around the body, two bubble rings and a veil of dust. */
    private static void draw(ServerLevel level, LivingEntity e) {
        double h = e.getBbHeight();
        double r = Math.max(0.9, e.getBbWidth() * 0.9 + 0.3);
        double spin = e.tickCount * 0.35;
        for (int i = 0; i < 4; i++) { // helices climbing the body
            for (int j = 0; j < 6; j++) {
                double a = spin + i * Math.PI * 0.5 + j * 0.5;
                double y = ((e.tickCount * 0.06 + j / 6.0 + i * 0.25) % 1.0) * h;
                level.sendParticles(j % 2 == 0 ? BLUE : AQUA, e.getX() + Math.cos(a) * r, e.getY() + y, e.getZ() + Math.sin(a) * r, 1, 0, 0, 0, 0);
            }
        }
        if (e.tickCount % 2 == 0) {
            for (int i = 0; i < 10; i++) {
                double a = i * GOLDEN_ANGLE + spin;
                double y = (i / 10.0) * h;
                level.sendParticles(ParticleTypes.FALLING_WATER, e.getX() + Math.cos(a) * r * 0.8, e.getY() + y, e.getZ() + Math.sin(a) * r * 0.8, 1, 0.05, 0.05, 0.05, 0.0);
            }
            for (int k = 0; k < 2; k++) {
                double a = level.random.nextDouble() * Math.PI * 2.0;
                level.sendParticles(ParticleTypes.BUBBLE, e.getX() + Math.cos(a) * r, e.getY() + level.random.nextDouble() * h, e.getZ() + Math.sin(a) * r, 0, 0, 0.3, 0, 1.0);
            }
        }
    }
}

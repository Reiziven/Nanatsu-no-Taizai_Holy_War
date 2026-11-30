package com.nanatsu.nntz;

import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import java.util.Set;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import org.joml.Vector3f;

/**
 * Meliodas' "Full Counter" (Lostvayne): right-click opens a very short window. If something hits the
 * wielder during it, the hit is cancelled and the attacker takes the damage back, multiplied.
 * Click too early and the window is gone, too late and you just take the hit: timing matters.
 */
@EventBusSubscriber(modid = NntzMod.MODID)
public final class NntzCounter {
    private NntzCounter() {}

    /** How long the counter stance lasts after the click, in ticks (1 second). */
    public static final int WINDOW_TICKS = 20;
    /** Cooldown after opening the stance, in ticks (14s). Hit or miss. */
    public static final int COOLDOWN_TICKS = 14 * 20;
    /** The attacker receives the blocked damage times this. */
    public static final float REFLECT_MULTIPLIER = 2.0f;

    private static final String KEY = "nntz_counter_until";
    private static final DustParticleOptions GOLD = new DustParticleOptions(new Vector3f(1.0f, 0.72f, 0.15f), 1.4f);

    /** Opens the counter window for {@code player} (server side). */
    public static void activate(ServerPlayer player) {
        player.getPersistentData().putLong(KEY, player.level().getGameTime() + WINDOW_TICKS);
        ServerLevel level = player.serverLevel();
        level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.ENDER_DRAGON_FLAP, SoundSource.PLAYERS, 1.0f, 1.6f);
        level.sendParticles(ParticleTypes.END_ROD, player.getX(), player.getY() + 1.0, player.getZ(), 12, 0.6, 0.8, 0.6, 0.05);
    }

    // ------------------------------------------------------------------ mobs
    /** Mobs that use the Full Counter: Meliodas, Meliodas 2, both Assault forms, Estarossa (Rebellion) and Mael. */
    private static final Set<String> COUNTER_MOBS = Set.of("meliodas", "meliodas2", "meliodas_assault", "meliodas_assault2", "meliodas_assault_nether", "estarossa", "mael", "mael_end");
    /** Cooldown of the mob's stance in ticks (14s), counted from the moment it opens. */
    public static final int MOB_COOLDOWN_TICKS = 14 * 20;

    private static int mobCooldown(NntzEntity mob) {
        return MOB_COOLDOWN_TICKS;
    }
    private static final String MOB_NEXT_KEY = "nntz_counter_next";

    /** True when the mob with this definition name uses the Full Counter (a form copying it gets the ability too). */
    public static boolean hasCounter(String mobName) {
        return COUNTER_MOBS.contains(mobName);
    }

    public static boolean isCounterMob(LivingEntity e) {
        return e instanceof NntzEntity m && m.def() != null && COUNTER_MOBS.contains(m.def().name());
    }

    /** Called every server tick by the mob itself: opens the stance when a target is close, and draws the aura while it is up. */
    public static void tickMob(NntzEntity mob) {
        if (mob.level().isClientSide || !(mob.level() instanceof ServerLevel level) || !isCounterMob(mob) || !mob.isAlive()) return;
        long now = level.getGameTime();
        if (active(mob)) {
            double a = mob.tickCount * 0.6;
            for (int i = 0; i < 2; i++) {
                double ang = a + i * Math.PI;
                level.sendParticles(GOLD, mob.getX() + Math.cos(ang) * 0.9, mob.getY() + 0.2 + (mob.tickCount % 10) * 0.16, mob.getZ() + Math.sin(ang) * 0.9, 1, 0, 0, 0, 0);
            }
            return;
        }
        LivingEntity target = mob.getTarget();
        if (target == null || !target.isAlive() || now < mob.getPersistentData().getLong(MOB_NEXT_KEY)) return;
        if (mob.distanceToSqr(target) > 7.0 * 7.0 || mob.getRandom().nextInt(20) != 0) return;
        mob.getPersistentData().putLong(MOB_NEXT_KEY, now + mobCooldown(mob));
        mob.getPersistentData().putLong(KEY, now + WINDOW_TICKS);
        level.playSound(null, mob.getX(), mob.getY(), mob.getZ(), SoundEvents.ENDER_DRAGON_FLAP, SoundSource.HOSTILE, 1.0f, 1.6f);
        level.sendParticles(ParticleTypes.END_ROD, mob.getX(), mob.getY() + 1.0, mob.getZ(), 12, 0.6, 0.8, 0.6, 0.05);
    }

    private static boolean active(LivingEntity e) {
        return e.level().getGameTime() <= e.getPersistentData().getLong(KEY);
    }

    @SubscribeEvent
    public static void onTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (!(event.player instanceof ServerPlayer p) || !active(p)) return;
        ServerLevel level = p.serverLevel();
        double a = p.tickCount * 0.6;
        for (int i = 0; i < 2; i++) {
            double ang = a + i * Math.PI;
            level.sendParticles(GOLD, p.getX() + Math.cos(ang) * 0.9, p.getY() + 0.2 + (p.tickCount % 10) * 0.16, p.getZ() + Math.sin(ang) * 0.9, 1, 0, 0, 0, 0);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onDamage(LivingHurtEvent event) {
        LivingEntity player = event.getEntity();
        if (!(player instanceof ServerPlayer || isCounterMob(player)) || !active(player)) return;
        if (!(player.level() instanceof ServerLevel level)) return;
        DamageSource source = event.getSource();
        if (source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) return; // /kill, void
        Entity attacker = source.getEntity();
        if (!(attacker instanceof LivingEntity victim) || attacker == player) return; // only counters attacks, not fall/fire/etc.

        float amount = event.getAmount();
        event.setCanceled(true);
        player.getPersistentData().putLong(KEY, 0L); // one counter per click

        victim.invulnerableTime = 0;
        victim.hurt(player instanceof Player p ? level.damageSources().playerAttack(p) : level.damageSources().mobAttack(player), amount * REFLECT_MULTIPLIER);

        level.sendParticles(ParticleTypes.FLASH, player.getX(), player.getY() + 1.0, player.getZ(), 1, 0, 0, 0, 0);
        level.sendParticles(ParticleTypes.CRIT, victim.getX(), victim.getY() + victim.getBbHeight() * 0.5, victim.getZ(), 25, 0.5, 0.6, 0.5, 0.4);
        level.sendParticles(GOLD, victim.getX(), victim.getY() + victim.getBbHeight() * 0.5, victim.getZ(), 20, 0.5, 0.6, 0.5, 0);
        level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.ANVIL_LAND, SoundSource.PLAYERS, 0.8f, 1.5f);
        level.playSound(null, victim.getX(), victim.getY(), victim.getZ(), SoundEvents.PLAYER_ATTACK_CRIT, SoundSource.PLAYERS, 1.0f, 0.8f);
    }
}

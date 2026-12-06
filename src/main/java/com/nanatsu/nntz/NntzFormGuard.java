package com.nanatsu.nntz;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingKnockBackEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Players in an nntz transformation: cannot be hurt or die by anything except nntz mobs, and erase foreign entities after the
 * configured number of hits ({@code biblical.forms}). Players are not our own class, so this is done with events at the highest priority.
 */
@EventBusSubscriber(modid = NntzMod.MODID)
public final class NntzFormGuard {
    private NntzFormGuard() {}

    private static final Map<UUID, Vec3> SAFE = new HashMap<>();

    private static boolean protectedForm(Player p) {
        return !p.level().isClientSide && NntzConfig.biblicalEnabled() && NntzConfig.formProtect() && NntzForms.current(p) != null;
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onIncomingDamage(LivingIncomingDamageEvent event) {
        if (event.getEntity() instanceof Player p && protectedForm(p) && !(event.getSource().getEntity() instanceof NntzEntity)) {
            event.setCanceled(true);
        }
    }

    /** GREATER and above forms can be hit but never pushed: no knockback from any source. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onKnockBack(LivingKnockBackEvent event) {
        if (NntzDivine.noKnockback(event.getEntity())) event.setCanceled(true);
    }

    /** LESSER beings: the "must do more than minDamage" rule, judged on the final damage after other mods' multipliers (runs last). */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void lesserMinDamage(LivingIncomingDamageEvent event) {
        if (event.getEntity() instanceof NntzEntity n && !n.level().isClientSide
                && NntzDivine.lesserBlocks(n, event.getSource(), event.getAmount())) {
            event.setCanceled(true);
        }
    }

    /** Every player takes less damage (transformed players are also protected above). Part of the biblical master switch. */
    @SubscribeEvent
    public static void reduceDamage(LivingIncomingDamageEvent event) {
        if (event.getEntity() instanceof Player p && !p.level().isClientSide && NntzDivine.enabled()) {
            event.setAmount(event.getAmount() * (NntzForms.current(p) != null ? NntzDivine.FORM_DAMAGE_TAKEN : NntzDivine.DAMAGE_TAKEN));
        }
    }

    /** Covers code that calls die() directly. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof Player p && protectedForm(p) && !(event.getSource().getEntity() instanceof NntzEntity)) {
            event.setCanceled(true);
            if (p.getHealth() <= 0.0F) p.setHealth(Math.max(1.0F, p.getMaxHealth()));
        }
    }

    @SubscribeEvent
    public static void onAttack(AttackEntityEvent event) {
        Player p = event.getEntity();
        if (!p.level().isClientSide && NntzForms.current(p) != null) NntzDivine.onPlayerHit(p, event.getTarget());
    }

    /** Health can't be set to 0 by other means, and the void can't keep a protected player. */
    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        Player p = event.getEntity();
        if (!(p instanceof ServerPlayer) || !protectedForm(p)) return;
        if (p.getHealth() <= 0.0F && p.isAlive()) p.setHealth(p.getMaxHealth());
        if (p.tickCount % 10 != 0) return;
        if (p.onGround() && p.getY() > p.level().getMinBuildHeight() + 1) {
            SAFE.put(p.getUUID(), p.position());
        } else if (p.getY() < p.level().getMinBuildHeight() - 16) {
            Vec3 to = SAFE.getOrDefault(p.getUUID(), Vec3.atBottomCenterOf(p.level().getSharedSpawnPos()));
            p.teleportTo(to.x, to.y, to.z);
            p.fallDistance = 0.0F;
        }
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        SAFE.clear();
    }
}
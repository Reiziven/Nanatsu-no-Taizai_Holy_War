package com.nanatsu.nntz;

import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.UUID;

/**
 * Who is on whose side. A player, their servants, their guardian angel and their sword clones are all "one side": none of them can
 * ever hurt another (no friendly fire), whatever the attack is (melee, projectile, area spell...). Also decides what a bonded
 * servant is allowed to pick as its target.
 */
@Mod.EventBusSubscriber(modid = NntzMod.MODID)
public final class NntzAllies {
    private NntzAllies() {}

    /** The player an entity answers to: the player itself, or the owner of a servant / guardian / clone. Null for everybody else. */
    public static UUID ownerOf(Entity e) {
        if (e instanceof Player p) return p.getUUID();
        if (e instanceof NntzEntity n) return n.summonerId();
        return null;
    }

    /** Same side (two different entities that answer to the same player, the player included). */
    public static boolean isAlly(Entity a, Entity b) {
        if (a == null || b == null || a == b) return false;
        UUID oa = ownerOf(a);
        return oa != null && oa.equals(ownerOf(b));
    }

    /** Every damage that goes through the game's API is refused between allies. Highest priority so nothing else sees the hit. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onAttack(LivingAttackEvent event) {
        if (event.getEntity().level().isClientSide || !NntzBondConfig.FRIENDLY_FIRE_PROTECTION.get()) return;
        DamageSource source = event.getSource();
        Entity attacker = source.getEntity();
        if (attacker != null && isAlly(attacker, event.getEntity())) event.setCanceled(true);
    }

    /**
     * Whether a BONDED servant (or guardian) may fight {@code target}. Sword clones (not bonded) keep their old behavior.
     * Never: allies, players, the owner's tamed animals, anything while passive. Only: hostile mobs and nntz beings, and whatever
     * is really fighting the owner or the servant (so a villager the owner swung at by accident is left alone).
     */
    public static boolean mayServantTarget(NntzEntity servant, LivingEntity target) {
        if (target == null || !NntzServants.isBond(servant)) return true;
        if (target == servant || isAlly(servant, target) || target instanceof Player) return false;
        if ("passive".equals(NntzServants.modeOf(servant))) return false;
        UUID ownerId = servant.summonerId();
        if (target instanceof TamableAnimal pet && ownerId != null && ownerId.equals(pet.getOwnerUUID())) return false;
        if (target instanceof Enemy || target instanceof NntzEntity) return true;
        Player owner = ownerId == null ? null : servant.level().getPlayerByUUID(ownerId);
        if (owner != null && owner.getLastHurtByMob() == target) return true;
        return target instanceof Mob m && (m.getTarget() == servant || (owner != null && m.getTarget() == owner));
    }
}

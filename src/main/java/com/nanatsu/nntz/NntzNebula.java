package com.nanatsu.nntz;

import net.minecraft.core.particles.DustColorTransitionOptions;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * Zeldris' "Omnius Nebula": while the sword is held down a purple/black nebula swirls around the
 * wielder and drags every valid target in range (all directions) to the front of the wielder. Releasing the button throws all of them
 * forward and hurts them. Only the captured targets take damage: there is no explosion, no area
 * damage, no block damage, and the wielder, their clones, pets, armor stands and creative/spectator
 * players are never touched.
 *
 * All numbers are here, change them to taste.
 */
public final class NntzNebula {
    private NntzNebula() {}

    /** Longest the nebula can be charged, in ticks (damage and size scale up to this). */
    public static final int MAX_CHARGE_TICKS = 120;
    /** Releasing before this many ticks cancels the power (no damage, no cooldown). */
    public static final int MIN_CHARGE_TICKS = 15;
    /** Targets are gathered this far in front of the wielder (blocks). */
    public static final double HOLD_DISTANCE = 2.8;
    /** Every target inside this radius around the WIELDER (all directions) gets pulled in (blocks). */
    public static final double PULL_RADIUS = 17.0;
    /** Damage dealt to every captured target on release: lerp(MIN, MAX, charge). */
    public static final float MIN_DAMAGE = 200.0f;
    public static final float MAX_DAMAGE = 800.0f;
    /** Speed (blocks/tick) targets are thrown at, and a little upward lift. */
    public static final double THROW_SPEED = 2.4;
    public static final double THROW_LIFT = 0.25;
    /** Cooldown after a successful throw, in ticks (45s). */
    public static final int COOLDOWN_TICKS = 45 * 20;
    /** Cooldown after releasing with nobody captured, in ticks (3s). */
    public static final int EMPTY_COOLDOWN_TICKS = 3 * 20;

    private static final Vector3f PURPLE = new Vector3f(0.58f, 0.12f, 0.92f);
    private static final Vector3f DEEP_PURPLE = new Vector3f(0.30f, 0.0f, 0.52f);
    private static final Vector3f BLACK = new Vector3f(0.03f, 0.0f, 0.06f);

    private static final DustParticleOptions PURPLE_DUST = new DustParticleOptions(PURPLE, 1.3f);
    private static final DustParticleOptions BLACK_DUST = new DustParticleOptions(BLACK, 1.6f);
    private static final DustColorTransitionOptions SWIRL_DUST = new DustColorTransitionOptions(PURPLE, BLACK, 1.2f);
    private static final DustColorTransitionOptions SWIRL_DUST_DARK = new DustColorTransitionOptions(DEEP_PURPLE, BLACK, 1.5f);

    /** Who the nebula may grab and hurt. A mob uses its faction rules, a player hurts everything but their own side. */
    public static boolean canTarget(LivingEntity owner, LivingEntity e) {
        if (e == owner || !e.isAlive() || e.isSpectator() || e instanceof ArmorStand) return false;
        if (e instanceof Player p && (p.isCreative() || p.isSpectator())) return false;
        if (owner instanceof NntzEntity mob) return mob.canProjectileHit(e);
        if (e instanceof NntzEntity n && n.isSummonedBy(owner)) return false;
        return !(e instanceof TamableAnimal t && t.isOwnedBy(owner));
    }

    /** Middle of the wielder's body: the nebula is centered here. */
    public static Vec3 center(LivingEntity owner) {
        return owner.position().add(0, owner.getBbHeight() * 0.5, 0);
    }

    /** Where targets are dragged to: just in front of the wielder, so they gather where the throw will go. */
    public static Vec3 holdPoint(LivingEntity owner) {
        Vec3 look = owner.getLookAngle();
        Vec3 flat = new Vec3(look.x, 0, look.z);
        flat = flat.lengthSqr() < 1.0e-4 ? new Vec3(0, 0, 1) : flat.normalize();
        return center(owner).add(flat.scale(HOLD_DISTANCE));
    }

    private static List<LivingEntity> targets(LivingEntity owner, Vec3 center, double radius) {
        List<LivingEntity> out = new ArrayList<>();
        AABB box = new AABB(center, center).inflate(radius);
        for (LivingEntity e : owner.level().getEntitiesOfClass(LivingEntity.class, box, le -> canTarget(owner, le))) {
            if (e.position().distanceTo(center) <= radius) out.add(e);
        }
        return out;
    }

    private static double progress(int chargeTicks) {
        return Mth.clamp(chargeTicks / (double) MAX_CHARGE_TICKS, 0.0, 1.0);
    }

    // ---------------------------------------------------------------- while holding: grow and attract
    /** Call every tick (server side) while the button is held. */
    public static void tick(ServerLevel level, LivingEntity owner, int chargeTicks) {
        Vec3 center = center(owner);
        Vec3 hold = holdPoint(owner);
        double prog = progress(chargeTicks);

        if (chargeTicks == 1) {
            level.playSound(null, center.x, center.y, center.z, SoundEvents.END_PORTAL_SPAWN, SoundSource.PLAYERS, 0.5f, 1.6f);
        }
        if (chargeTicks % 20 == 0) {
            level.playSound(null, center.x, center.y, center.z, SoundEvents.PORTAL_AMBIENT, SoundSource.PLAYERS, 0.7f, 0.6f);
        }

        // pull everything around the wielder toward the hold point; stronger the longer it is held
        double strength = 0.55 + 0.65 * prog;
        int shown = 0;
        for (LivingEntity e : targets(owner, center, PULL_RADIUS)) {
            Vec3 mid = e.position().add(0, e.getBbHeight() * 0.5, 0);
            Vec3 to = hold.subtract(mid);
            double dist = to.length();
            if (dist > 0.05) {
                double speed = Math.min(dist * 0.26, 0.72) * strength;
                Vec3 vel = to.scale(1.0 / dist).scale(speed);
                e.setDeltaMovement(e.getDeltaMovement().scale(0.35).add(vel));
                e.hurtMarked = true; // sync the new motion to clients (players included)
            }
            e.fallDistance = 0.0f;
            if (shown++ < 16) {
                level.sendParticles(PURPLE_DUST, mid.x, mid.y, mid.z, 2, e.getBbWidth() * 0.3, e.getBbHeight() * 0.3, e.getBbWidth() * 0.3, 0);
                // a thread of dark dust from the target toward the wielder
                Vec3 p = mid.add(center.subtract(mid).scale(level.random.nextDouble()));
                level.sendParticles(BLACK_DUST, p.x, p.y, p.z, 1, 0.05, 0.05, 0.05, 0);
            }
        }

        spawnNebula(level, owner, chargeTicks, prog);
    }

    /** Purple/black vortex that orbits AROUND the wielder: stacked spinning rings plus a ring on the ground. */
    private static void spawnNebula(ServerLevel level, LivingEntity owner, int chargeTicks, double prog) {
        double size = 1.6 + 2.2 * prog;
        double t = chargeTicks * 0.25;
        double x = owner.getX(), z = owner.getZ();
        for (int k = 0; k < 4; k++) {
            double y = owner.getY() + 0.15 + k * 0.6;
            double r = size * (0.65 + 0.3 * k);
            for (int arm = 0; arm < 3; arm++) {
                double a = t * (1.5 - k * 0.25) + arm * (2.0 * Math.PI / 3.0) + k * 0.8;
                level.sendParticles(k % 2 == 0 ? SWIRL_DUST : SWIRL_DUST_DARK,
                        x + Math.cos(a) * r, y + Math.sin(t + arm) * 0.15, z + Math.sin(a) * r, 1, 0.03, 0.03, 0.03, 0);
            }
        }
        // dark mist rising around the body and portal sparks
        level.sendParticles(BLACK_DUST, x, owner.getY() + 1.0, z, 4, size * 0.45, 0.8, size * 0.45, 0);
        level.sendParticles(ParticleTypes.PORTAL, x, owner.getY() + 1.0, z, 8, size * 0.7, 0.9, size * 0.7, 0.3);
        level.sendParticles(ParticleTypes.WITCH, x, owner.getY() + 1.0, z, 1, size * 0.6, 0.8, size * 0.6, 0);
        // wide ring on the ground showing the reach
        double ringR = size * 1.8;
        for (int i = 0; i < 3; i++) {
            double a = -t * 0.6 + i * (2.0 * Math.PI / 3.0);
            level.sendParticles(BLACK_DUST, x + Math.cos(a) * ringR, owner.getY() + 0.1, z + Math.sin(a) * ringR, 1, 0.1, 0.02, 0.1, 0);
        }
    }

    // ---------------------------------------------------------------- on release: throw
    /**
     * Throws every captured target along the wielder's look direction and hurts them.
     * @return how many targets were thrown
     */
    public static int release(ServerLevel level, LivingEntity owner, int chargeTicks) {
        return release(level, owner, chargeTicks, owner.getLookAngle(), 1.0f);
    }

    /** Same, throwing along {@code look} and multiplying the damage by {@code damageScale} (mobs use this). */
    public static int release(ServerLevel level, LivingEntity owner, int chargeTicks, Vec3 look, float damageScale) {
        Vec3 center = center(owner);
        double prog = progress(chargeTicks);
        float damage = (float) Mth.lerp(prog, MIN_DAMAGE, MAX_DAMAGE) * damageScale;

        int thrown = 0;
        for (LivingEntity e : targets(owner, center, PULL_RADIUS + 2.0)) {
            Vec3 mid = e.position().add(0, e.getBbHeight() * 0.5, 0);
            e.invulnerableTime = 0; // so a recent hit does not swallow the nebula's damage
            e.hurt(level.damageSources().indirectMagic(owner, owner), damage);
            if (e.isAlive()) {
                e.setDeltaMovement(look.scale(THROW_SPEED).add(0, THROW_LIFT, 0));
                e.hurtMarked = true;
                e.fallDistance = 0.0f;
            }
            level.sendParticles(PURPLE_DUST, mid.x, mid.y, mid.z, 14, e.getBbWidth() * 0.5, e.getBbHeight() * 0.4, e.getBbWidth() * 0.5, 0);
            level.sendParticles(ParticleTypes.PORTAL, mid.x, mid.y, mid.z, 12, 0.4, 0.5, 0.4, 0.6);
            thrown++;
        }

        // expanding purple/black rings around the wielder, then a streak in the throw direction
        for (int ring = 1; ring <= 4; ring++) {
            double r = ring * 1.3;
            for (int i = 0; i < 20; i++) {
                double a = i * (2.0 * Math.PI / 20.0);
                level.sendParticles(ring % 2 == 0 ? PURPLE_DUST : BLACK_DUST,
                        owner.getX() + Math.cos(a) * r, owner.getY() + 0.3 + ring * 0.2, owner.getZ() + Math.sin(a) * r, 1, 0.05, 0.05, 0.05, 0);
            }
        }
        for (int i = 2; i < 26; i++) {
            Vec3 p = center.add(look.scale(i * 0.7));
            level.sendParticles(i % 2 == 0 ? PURPLE_DUST : BLACK_DUST, p.x, p.y, p.z, 2, 0.2, 0.2, 0.2, 0);
        }
        level.playSound(null, center.x, center.y, center.z, SoundEvents.ENDER_DRAGON_SHOOT, SoundSource.PLAYERS, 1.0f, 0.7f);
        level.playSound(null, center.x, center.y, center.z, SoundEvents.WARDEN_SONIC_BOOM, SoundSource.PLAYERS, 0.6f, 1.4f);
        return thrown;
    }
}

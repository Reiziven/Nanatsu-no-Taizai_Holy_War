package com.nanatsu.nntz;

import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * "Circle of Light" (Holy Arc style): a huge sphere of light is drawn around the target point, closes in for
 * {@link #CHARGE_TICKS}, then flashes and hurts the caster's targets inside it. When a player casts it (Alada / Rhitta),
 * everything inside that is not a player or an nntz mob is also erased ({@link NntzErase}). Move out of the sphere before it goes off.
 * No block damage; nobody else in the sphere is hurt.
 */
@EventBusSubscriber(modid = NntzMod.MODID)
public final class NntzLightCircle {
    private NntzLightCircle() {}

    /** Damage dealt to every enemy inside the circle. */
    public static final float DAMAGE = 800.0f;
    /** Radius of the sphere, in blocks. */
    public static final double RADIUS = 24.0;
    /** Ticks between the circle appearing and the flash (2.5s: enough time to run out of it). */
    public static final int CHARGE_TICKS = 50;
    /** Seconds between two casts (1 minute). */
    public static final int COOLDOWN_SECONDS = 60;

    private static final DustParticleOptions GOLD = new DustParticleOptions(new Vector3f(1.0f, 0.85f, 0.35f), 1.6f);
    private static final DustParticleOptions WHITE = new DustParticleOptions(new Vector3f(1.0f, 1.0f, 0.9f), 1.8f);

    /** Archangels (family "arcanjo") and the supreme deity (divindade is one) can cast it. */
    public static boolean canCast(NntzEntityDef def) {
        String n = def.name();
        if (n.startsWith("anjo")) return false; // plain angels do not have it (Furriel's archangel, furriel_end, does: it has the family)
        return def.kind() == NntzEntityDef.Kind.WALKER && def.hasFamily("arcanjo");
    }

    /** Point {@code i} of {@code n} evenly spread over a sphere of radius {@code r} around {@code c}, rotated by {@code spin}. */
    private static Vec3 spherePoint(Vec3 c, double r, int i, int n, double spin) {
        double y = 1.0 - 2.0 * (i + 0.5) / n;
        double ring = Math.sqrt(Math.max(0.0, 1.0 - y * y));
        double a = i * 2.399963229728653 + spin; // golden angle
        return new Vec3(c.x + Math.cos(a) * ring * r, c.y + y * r, c.z + Math.sin(a) * ring * r);
    }

    /** Draws the sphere while it charges (server side, every tick). */
    public static void tick(ServerLevel level, Vec3 center, int charge) {
        double prog = Math.min(1.0, charge / (double) CHARGE_TICKS);
        double spin = charge * 0.06;
        // outer shell, always full size so the danger zone is clear
        int shell = 110;
        for (int i = 0; i < shell; i++) {
            Vec3 p = spherePoint(center, RADIUS, i, shell, spin);
            level.sendParticles(i % 3 == 0 ? WHITE : GOLD, p.x, p.y, p.z, 1, 0, 0, 0, 0);
        }
        // inner shell closing in
        double inner = RADIUS * (1.0 - prog);
        int innerPts = 60;
        for (int i = 0; i < innerPts; i++) {
            Vec3 p = spherePoint(center, inner, i, innerPts, -spin * 1.5);
            level.sendParticles(WHITE, p.x, p.y, p.z, 1, 0, 0, 0, 0);
        }
        // equator ring on the ground + rotating rune ring
        int points = 72;
        double y = center.y + 0.1;
        for (int i = 0; i < points; i++) {
            double a = spin + i * (2.0 * Math.PI / points);
            level.sendParticles(GOLD, center.x + Math.cos(a) * RADIUS, y, center.z + Math.sin(a) * RADIUS, 1, 0, 0, 0, 0);
        }
        for (int i = 0; i < 36; i++) {
            double a = -spin * 1.5 + i * (2.0 * Math.PI / 36.0);
            level.sendParticles(WHITE, center.x + Math.cos(a) * inner, y, center.z + Math.sin(a) * inner, 1, 0, 0, 0, 0);
        }
        // light streaming inside the sphere
        int rays = 6 + (int) (prog * 24);
        for (int i = 0; i < rays; i++) {
            Vec3 d = new Vec3(level.random.nextGaussian(), level.random.nextGaussian(), level.random.nextGaussian());
            if (d.lengthSqr() < 1.0e-4) continue;
            d = d.normalize().scale(RADIUS * Math.cbrt(level.random.nextDouble()));
            level.sendParticles(ParticleTypes.END_ROD, center.x + d.x, center.y + d.y, center.z + d.z, 1, 0, 0.02, 0, 0.02);
        }
        if (charge == 1) {
            level.playSound(null, center.x, center.y, center.z, SoundEvents.BEACON_ACTIVATE, SoundSource.HOSTILE, 4.0f, 1.2f);
        }
        if (charge % 10 == 0) {
            level.playSound(null, center.x, center.y, center.z, SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.HOSTILE, 3.0f, 0.5f + (float) prog);
        }
    }

    /** Only the caster's own target, or an enemy that is itself fighting the caster. Nobody else in the circle is touched. */
    public static boolean isTargetOf(NntzEntity caster, LivingEntity e) {
        if (e == caster || !e.isAlive()) return false;
        if (e == caster.getTarget()) return caster.canProjectileHit(e);
        return e instanceof net.minecraft.world.entity.Mob m && m.getTarget() == caster && caster.canProjectileHit(e);
    }

    /**
     * The flash: hurts the caster's targets inside the sphere.
     * @return how many were hit
     */
    public static int strike(ServerLevel level, LivingEntity caster, Vec3 center, float damage, java.util.function.Predicate<LivingEntity> filter) {
        return strike(level, caster, center, damage, filter, false);
    }

    /**
     * The flash: hurts the caster's targets inside the sphere and, with {@code erase}, also erases whatever can be erased
     * (anything that is not a player or an nntz mob, see {@link NntzErase}).
     * @return how many were hit
     */
    public static int strike(ServerLevel level, LivingEntity caster, Vec3 center, float damage, java.util.function.Predicate<LivingEntity> filter, boolean erase) {
        int hit = 0;
        AABB box = new AABB(center.x - RADIUS, center.y - RADIUS, center.z - RADIUS, center.x + RADIUS, center.y + RADIUS, center.z + RADIUS);
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, box, filter)) {
            double dx = e.getX() - center.x, dy = e.getY() + e.getBbHeight() * 0.5 - center.y, dz = e.getZ() - center.z;
            if (dx * dx + dy * dy + dz * dz > RADIUS * RADIUS) continue;
            level.sendParticles(ParticleTypes.END_ROD, e.getX(), e.getY() + e.getBbHeight() * 0.5, e.getZ(), 20, 0.4, 0.6, 0.4, 0.2);
            e.invulnerableTime = 0;
            e.hurt(level.damageSources().indirectMagic(caster, caster), damage);
            NntzDivine.onHit(caster, e);
            if (erase) {
                net.minecraft.world.entity.Entity victim = NntzErase.resolve(e);
                if (victim != null && !NntzErase.isProtected(victim)) NntzErase.request(victim, NntzConfig.eraseMode(caster instanceof NntzEntity ne ? ne.rank() : NntzRank.NONE), caster);
            }
            hit++;
        }
        // burst of light over the whole sphere
        int burst = 420;
        for (int i = 0; i < burst; i++) {
            Vec3 p = spherePoint(center, RADIUS, i, burst, 0.0);
            Vec3 out = p.subtract(center).normalize().scale(0.35);
            level.sendParticles(ParticleTypes.END_ROD, p.x, p.y, p.z, 0, out.x, out.y, out.z, 1.0);
            if (i % 2 == 0) level.sendParticles(i % 4 == 0 ? WHITE : GOLD, p.x, p.y, p.z, 1, 0.1, 0.1, 0.1, 0);
        }
        level.sendParticles(ParticleTypes.FLASH, center.x, center.y + 1.0, center.z, 1, 0, 0, 0, 0);
        level.sendParticles(ParticleTypes.END_ROD, center.x, center.y + 0.5, center.z, 120, RADIUS * 0.4, RADIUS * 0.4, RADIUS * 0.4, 0.35);
        level.playSound(null, center.x, center.y, center.z, SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.HOSTILE, 6.0f, 1.4f);
        level.playSound(null, center.x, center.y, center.z, SoundEvents.BEACON_POWER_SELECT, SoundSource.HOSTILE, 4.0f, 1.0f);
        return hit;
    }

    // ---------------------------------------------------------------- cast by a player (Espada Alada)
    private static final class Pending {
        final ServerLevel level;
        final ServerPlayer owner;
        final Vec3 center;
        int charge;

        Pending(ServerLevel level, ServerPlayer owner, Vec3 center) {
            this.level = level;
            this.owner = owner;
            this.center = center;
        }
    }

    /** Circles drawn by players that have not gone off yet. Server thread only. */
    private static final List<Pending> PENDING = new ArrayList<>();

    /** A player draws the sphere at {@code center}; it goes off {@link #CHARGE_TICKS} later and hurts what the player may hurt. */
    public static void castByPlayer(ServerPlayer owner, Vec3 center) {
        PENDING.add(new Pending(owner.serverLevel(), owner, center));
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (PENDING.isEmpty()) return;
        for (Iterator<Pending> it = PENDING.iterator(); it.hasNext(); ) {
            Pending p = it.next();
            if (p.owner.isRemoved() || !p.owner.isAlive() || p.owner.level() != p.level) {
                it.remove();
                continue;
            }
            p.charge++;
            if (p.charge < CHARGE_TICKS) {
                tick(p.level, p.center, p.charge);
            } else {
                strike(p.level, p.owner, p.center, DAMAGE, e -> NntzNebula.canTarget(p.owner, e), true);
                it.remove();
            }
        }
    }
}
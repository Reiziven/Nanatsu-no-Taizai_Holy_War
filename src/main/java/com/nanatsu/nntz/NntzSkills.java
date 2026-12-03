package com.nanatsu.nntz;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Three "shape" skills, drawn by the client as real models (see NntzShapeRenderer) just like the Dark Sphere; the server only runs the
 * timers and the damage. Nothing here breaks blocks, and only the caster's enemies are touched.
 * <ul>
 *   <li><b>Black Hole</b> - a dark core with an accretion disc that drags every enemy toward it, hurts them over time and explodes at the end.
 *       Mobs: primordial demon, Merascylla. Players: demon-clan forms of rank GREATER+.</li>
 *   <li><b>Sword Rain</b> - a sigil on the ground and dozens of spectral swords that fall one after another inside it.
 *       Mobs: Meliodas' Demon King (rei). Players: the rei form.</li>
 *   <li><b>Hellblaze</b> (Meliodas) - black flames sweep out and stay as a dome: every enemy inside is held in place (no damage, pure utility).
 *       Mobs: Meliodas assault / assault 2 (15s). Players: the assault and assault2 forms, a held ability (Alt + left click) that keeps burning while held.</li>
 *   <li><b>Judgment Pillar</b> - a warning ring, then a huge column of holy light strikes the spot.
 *       Mobs: Sariel, Mael, Elizabeth, divindade. Players: goddess-clan forms of rank GREATER+.</li>
 * </ul>
 * Who gets what: {@link #MOB_CASTERS} (registry names without the _nether / _end suffix) and {@link #hasSkill}.
 */
@EventBusSubscriber(modid = NntzMod.MODID)
public final class NntzSkills {
    private NntzSkills() {}

    public enum Type {
        BLACK_HOLE("black_hole", 45, 16.0, 18.0),
        SWORD_RAIN("sword_rain", 50, 24.0, 22.0),
        JUDGMENT_PILLAR("judgment_pillar", 40, 28.0, 26.0),
        HELLBLAZE_WAVE("hellblaze_wave", 40, 0.0, 14.0);

        public final String entity;
        public final int cooldownSeconds;
        /** How far a player can aim it, in blocks. */
        final double aimRange;
        /** How close a mob's target has to be before the mob uses it. */
        final double mobRange;

        Type(String entity, int cooldownSeconds, double aimRange, double mobRange) {
            this.entity = entity;
            this.cooldownSeconds = cooldownSeconds;
            this.aimRange = aimRange;
            this.mobRange = mobRange;
        }
    }

    // ---------------------------------------------------------------- Black Hole
    public static final int BH_DURATION = 120;
    public static final double BH_PULL_RADIUS = 16.0;
    public static final float BH_CORE = 2.5f;
    /** Damage to everything inside the pull radius, every {@link #BH_PULSE_TICKS}. */
    static final float BH_PULSE_DAMAGE = 30.0f;
    static final int BH_PULSE_TICKS = 10;
    static final double BH_BLAST_RADIUS = 9.0;
    static final float BH_BLAST_DAMAGE = 450.0f;

    // ---------------------------------------------------------------- Sword Rain
    public static final int SR_COUNT = 34;
    public static final int SR_INTERVAL = 3;
    public static final int SR_FALL = 10;
    public static final int SR_STAY = 25;
    public static final int SR_TOTAL = SR_COUNT * SR_INTERVAL + SR_FALL + SR_STAY;
    public static final double SR_RADIUS = 12.0;
    public static final float SR_HEIGHT = 22.0f;
    static final double SR_IMPACT_RADIUS = 3.5;
    static final float SR_DAMAGE = 140.0f;

    // ---------------------------------------------------------------- Judgment Pillar
    public static final int JP_WARN = 30;
    public static final int JP_STRIKE = 24;
    public static final int JP_TOTAL = JP_WARN + JP_STRIKE;
    public static final float JP_RADIUS = 5.0f;
    public static final float JP_HEIGHT = 64.0f;
    static final float JP_STRIKE_DAMAGE = 350.0f;
    static final float JP_PULSE_DAMAGE = 70.0f;
    static final int JP_PULSE_TICKS = 6;

    // ---------------------------------------------------------------- Hellblaze (Meliodas)
    /** Total time it can burn: 15s (a player can let go earlier). */
    public static final int HW_DURATION = 300;
    /** Ticks the black flames take to sweep out to their full radius. */
    public static final int HW_EXPAND = 30;
    public static final float HW_START = 2.0f;
    public static final float HW_END = 16.0f;

    /** Which mobs use which skill. Names are registry names without the "_nether" / "_end" suffix. */
    public static final Map<Type, Set<String>> MOB_CASTERS = new EnumMap<>(Type.class);

    static {
        MOB_CASTERS.put(Type.BLACK_HOLE, Set.of("demonio_primordial", "merascylla"));
        MOB_CASTERS.put(Type.SWORD_RAIN, Set.of("rei"));
        MOB_CASTERS.put(Type.HELLBLAZE_WAVE, Set.of("meliodas_assault", "meliodas_assault2"));
        MOB_CASTERS.put(Type.JUDGMENT_PILLAR, Set.of("sariel", "mael", "elizabeth_anjo", "divindade", "ryudoshel", "tarmiel", "furriel_end"));
    }

    /** True when a player in {@code form} has {@code type}: demon clan = Black Hole, hybrids = Sword Rain, goddess clan = Judgment Pillar; always GREATER rank or above. */
    public static boolean hasSkill(Type type, NntzFormDefs.Form form) {
        if (form == null || !NntzConfig.formRank(form).atLeast(NntzRank.GREATER)) return false;
        NntzClan.Clan clan = NntzClan.clanOf(form);
        return switch (type) {
            case BLACK_HOLE -> clan == NntzClan.Clan.DEMON;
            case SWORD_RAIN -> form.id().equals("rei"); // Meliodas' Demon King form only
            case HELLBLAZE_WAVE -> form.id().equals("assault") || form.id().equals("assault2");
            case JUDGMENT_PILLAR -> clan == NntzClan.Clan.HOLY;
        };
    }

    // ---------------------------------------------------------------- shared with the client: where sword i of a rain lands
    /** {x, z, yawDegrees} of sword {@code i}, relative to the center. Server (impact) and client (model) both use it, seeded by the visual entity's id. */
    public static double[] swordOffset(int seed, int i) {
        long h = (seed * 0x9E3779B97F4A7C15L) ^ (i * 0xC2B2AE3D27D4EB4FL);
        h ^= h >>> 33;
        h *= 0xff51afd7ed558ccdL;
        h ^= h >>> 33;
        h *= 0xc4ceb9fe1a85ec53L;
        h ^= h >>> 33;
        double ang = ((h & 0xFFFFL) / 65536.0) * Math.PI * 2.0;
        double rad = SR_RADIUS * Math.sqrt(((h >>> 16) & 0xFFFFL) / 65536.0);
        double yaw = ((h >>> 32) & 0xFFFFL) / 65536.0 * 360.0;
        return new double[]{Math.cos(ang) * rad, Math.sin(ang) * rad, yaw};
    }

    // ---------------------------------------------------------------- running skills
    private static final class Active {
        final Type type;
        final ServerLevel level;
        final LivingEntity caster;
        final Vec3 center;
        final float mult;
        final Predicate<LivingEntity> filter;
        int age;
        int seed;
        final Map<Integer, Vec3> locked = new HashMap<>(); // Hellblaze: where each trapped entity was caught
        boolean held;   // a player holds it (Alt + left click)
        boolean ending; // the player let go
        NntzEffectEntity visual;

        Active(Type type, ServerLevel level, LivingEntity caster, Vec3 center, float mult, Predicate<LivingEntity> filter) {
            this.type = type;
            this.level = level;
            this.caster = caster;
            this.center = center;
            this.mult = mult;
            this.filter = filter;
        }
    }

    /** Skills that are still running. Server thread only. */
    private static final List<Active> ACTIVE = new ArrayList<>();

    private static int total(Type type) {
        return switch (type) {
            case BLACK_HOLE -> BH_DURATION;
            case SWORD_RAIN -> SR_TOTAL;
            case JUDGMENT_PILLAR -> JP_TOTAL;
            case HELLBLAZE_WAVE -> HW_DURATION;
        };
    }

    /** Starts {@code type} at {@code center}; it hurts what {@code filter} accepts, damage x {@code mult}. */
    public static void start(Type type, ServerLevel level, LivingEntity caster, Vec3 center, float mult, Predicate<LivingEntity> filter) {
        Active s = new Active(type, level, caster, center, mult, filter);
        EntityType<NntzEffectEntity> et = NntzMod.effectType(type.entity);
        if (et != null) {
            NntzEffectEntity visual = et.create(level);
            if (visual != null) {
                visual.setPos(center.x, center.y, center.z);
                level.addFreshEntity(visual);
                s.visual = visual;
                s.seed = visual.getId();
            }
        }
        ACTIVE.add(s);
        switch (type) {
            case BLACK_HOLE -> level.playSound(null, center.x, center.y, center.z, SoundEvents.WITHER_SPAWN, SoundSource.HOSTILE, 3.0f, 0.5f);
            case SWORD_RAIN -> level.playSound(null, center.x, center.y, center.z, SoundEvents.BEACON_ACTIVATE, SoundSource.HOSTILE, 3.0f, 1.4f);
            case JUDGMENT_PILLAR -> level.playSound(null, center.x, center.y, center.z, SoundEvents.BEACON_POWER_SELECT, SoundSource.HOSTILE, 3.0f, 0.7f);
            case HELLBLAZE_WAVE -> level.playSound(null, center.x, center.y, center.z, SoundEvents.BLAZE_SHOOT, SoundSource.HOSTILE, 4.0f, 0.5f);
        }
    }

    /** A player uses {@code type} where they are looking (hurts what the player may hurt). */
    public static void castByPlayer(Type type, ServerPlayer owner) {
        ServerLevel level = owner.serverLevel();
        if (type == Type.HELLBLAZE_WAVE) { // centered on the caster, no aiming; lasts while the player holds it
            for (Active other : ACTIVE) if (other.caster == owner && other.type == type) return;
            start(type, level, owner, owner.position(), 1.0f, e -> NntzNebula.canTarget(owner, e));
            ACTIVE.get(ACTIVE.size() - 1).held = true;
            return;
        }
        Vec3 eye = owner.getEyePosition();
        Vec3 end = eye.add(owner.getLookAngle().scale(type.aimRange));
        HitResult hit = level.clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, owner));
        Vec3 p = hit.getLocation();
        Vec3 center;
        if (type == Type.BLACK_HOLE) {
            center = hit.getType() == HitResult.Type.BLOCK ? p.add(0, 2.5, 0) : p;
        } else {
            // the sigil / pillar stands on the ground: drop the aimed point down to the floor
            center = level.clip(new ClipContext(p, p.add(0, -40, 0), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, owner)).getLocation();
        }
        start(type, level, owner, center, 1.0f, e -> NntzNebula.canTarget(owner, e));
    }

    // ---------------------------------------------------------------- mobs
    private static String baseName(String n) {
        if (n.endsWith("_nether")) return n.substring(0, n.length() - 7);
        if (n.endsWith("_end")) return n.substring(0, n.length() - 4);
        return n;
    }

    /** Called every server tick by the mob itself: when its target is close it opens one of its skills. */
    public static void tickMob(NntzEntity mob) {
        if (mob.level().isClientSide || !(mob.level() instanceof ServerLevel level) || !mob.isAlive() || mob.def() == null) return;
        String base = baseName(mob.def().name());
        LivingEntity target = null;
        for (Type type : Type.values()) {
            if (!MOB_CASTERS.get(type).contains(base) && !MOB_CASTERS.get(type).contains(mob.def().name())) continue;
            if (target == null) {
                target = mob.getTarget();
                if (target == null || !target.isAlive()) return;
            }
            String key = "nntz_skill_next_" + type.entity;
            long now = level.getGameTime();
            if (now < mob.getPersistentData().getLong(key)) continue;
            if (mob.distanceToSqr(target) > type.mobRange * type.mobRange || mob.getRandom().nextInt(40) != 0) continue;
            mob.getPersistentData().putLong(key, now + type.cooldownSeconds * 20L);
            float mult = (float) NntzConfig.mult(mob.def().name(), NntzConfig.Stat.DAMAGE);
            Vec3 center = type == Type.BLACK_HOLE
                    ? target.position().add(0, target.getBbHeight() * 0.5 + 1.0, 0)
                    : type == Type.HELLBLAZE_WAVE ? mob.position() : target.position();
            start(type, level, mob, center, mult, e -> NntzLightCircle.isTargetOf(mob, e));
            return; // one skill per tick
        }
    }

    // ---------------------------------------------------------------- damage helpers
    private static void hurt(Active s, LivingEntity e, float damage) {
        e.invulnerableTime = 0;
        e.hurt(s.level.damageSources().indirectMagic(s.caster, s.caster), damage * s.mult);
    }

    private static List<LivingEntity> targets(Active s, AABB box) {
        return s.level.getEntitiesOfClass(LivingEntity.class, box, e -> e != s.caster && e.isAlive() && s.filter.test(e));
    }

    private static Vec3 mid(LivingEntity e) {
        return new Vec3(e.getX(), e.getY() + e.getBbHeight() * 0.5, e.getZ());
    }

    private static double flat(LivingEntity e, double x, double z) {
        double dx = e.getX() - x, dz = e.getZ() - z;
        return Math.sqrt(dx * dx + dz * dz);
    }

    // ---------------------------------------------------------------- Black Hole
    private static void tickBlackHole(Active s) {
        Vec3 c = s.center;
        double r = BH_PULL_RADIUS;
        if (s.age < BH_DURATION) {
            for (LivingEntity e : targets(s, new AABB(c.x - r, c.y - r, c.z - r, c.x + r, c.y + r, c.z + r))) {
                Vec3 d = c.subtract(mid(e));
                double dist = d.length();
                if (dist > r || dist < 0.6) continue;
                double pull = 0.10 + 0.30 * (1.0 - dist / r);
                Vec3 v = e.getDeltaMovement().add(d.scale(pull / dist));
                double sp = v.length();
                if (sp > 1.4) v = v.scale(1.4 / sp);
                e.setDeltaMovement(v);
                e.hurtMarked = true; // makes the server send the new motion to players
                e.fallDistance = 0.0f;
                if (s.age % BH_PULSE_TICKS == 0) hurt(s, e, BH_PULSE_DAMAGE);
            }
            if (s.age % 20 == 0) s.level.playSound(null, c.x, c.y, c.z, SoundEvents.WARDEN_HEARTBEAT, SoundSource.HOSTILE, 3.0f, 0.6f);
        } else {
            double b = BH_BLAST_RADIUS;
            for (LivingEntity e : targets(s, new AABB(c.x - b, c.y - b, c.z - b, c.x + b, c.y + b, c.z + b))) {
                Vec3 d = mid(e).subtract(c);
                double dist = d.length();
                if (dist > b) continue;
                hurt(s, e, BH_BLAST_DAMAGE);
                Vec3 away = dist < 0.01 ? new Vec3(0, 1, 0) : d.scale(1.0 / dist);
                e.setDeltaMovement(away.scale(1.6).add(0, 0.6, 0));
                e.hurtMarked = true;
            }
            s.level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, c.x, c.y, c.z, 1, 0, 0, 0, 0);
            s.level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, c.x, c.y, c.z, 80, 2.5, 2.5, 2.5, 0.25);
            s.level.playSound(null, c.x, c.y, c.z, SoundEvents.DRAGON_FIREBALL_EXPLODE, SoundSource.HOSTILE, 4.0f, 0.6f);
        }
    }

    // ---------------------------------------------------------------- Sword Rain
    private static void tickSwordRain(Active s) {
        int rel = s.age - SR_FALL;
        if (rel < 0 || rel % SR_INTERVAL != 0) return;
        int i = rel / SR_INTERVAL;
        if (i >= SR_COUNT) return;
        double[] o = swordOffset(s.seed, i);
        double px = s.center.x + o[0], pz = s.center.z + o[1], py = s.center.y;
        double r = SR_IMPACT_RADIUS;
        for (LivingEntity e : targets(s, new AABB(px - r, py - 2.0, pz - r, px + r, py + 6.0, pz + r))) {
            if (flat(e, px, pz) <= r) hurt(s, e, SR_DAMAGE);
        }
        s.level.sendParticles(ParticleTypes.CRIT, px, py + 0.3, pz, 12, 0.5, 0.3, 0.5, 0.25);
        s.level.playSound(null, px, py, pz, SoundEvents.TRIDENT_HIT_GROUND, SoundSource.HOSTILE, 1.6f, 0.8f + (i % 5) * 0.08f);
    }

    // ---------------------------------------------------------------- Judgment Pillar
    private static void pillarHit(Active s, float damage) {
        Vec3 c = s.center;
        double r = JP_RADIUS;
        for (LivingEntity e : targets(s, new AABB(c.x - r, c.y - 3.0, c.z - r, c.x + r, c.y + JP_HEIGHT, c.z + r))) {
            if (flat(e, c.x, c.z) <= r) hurt(s, e, damage);
        }
    }

    private static void tickPillar(Active s) {
        Vec3 c = s.center;
        if (s.age == JP_WARN) {
            pillarHit(s, JP_STRIKE_DAMAGE);
            s.level.sendParticles(ParticleTypes.END_ROD, c.x, c.y + 1.0, c.z, 50, 2.5, 3.0, 2.5, 0.2);
            s.level.playSound(null, c.x, c.y, c.z, SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.HOSTILE, 5.0f, 1.2f);
        } else if (s.age > JP_WARN && (s.age - JP_WARN) % JP_PULSE_TICKS == 0) {
            pillarHit(s, JP_PULSE_DAMAGE);
        }
    }

    // ---------------------------------------------------------------- Hellblaze (Meliodas)
    /** The black flames sweep out to {@link #HW_END}, then stay: every enemy inside is held in place until it ends. Pure utility: it deals no damage. */
    private static void tickHellblaze(Active s) {
        Vec3 c = s.center;
        double r = s.age >= HW_EXPAND ? HW_END : HW_START + (HW_END - HW_START) * (s.age / (double) HW_EXPAND);
        double reach = HW_END + 2.0;
        List<LivingEntity> inside = targets(s, new AABB(c.x - reach, c.y - 3.0, c.z - reach, c.x + reach, c.y + 8.0, c.z + reach));
        java.util.Set<Integer> ids = new java.util.HashSet<>();
        for (LivingEntity e : inside) {
            if (flat(e, c.x, c.z) > r) continue; // outside the flames (or not reached yet by the sweep)
            ids.add(e.getId());
            Vec3 lock = s.locked.computeIfAbsent(e.getId(), k -> e.position());
            double dx = e.getX() - lock.x, dz = e.getZ() - lock.z;
            if (dx * dx + dz * dz > 1.44) e.teleportTo(lock.x, e.getY(), lock.z); // stuck in the power: dragged back to where it was caught
            Vec3 v = e.getDeltaMovement();
            e.setDeltaMovement(0.0, Math.min(v.y, 0.0), 0.0);
            e.hurtMarked = true;
            // stuck in the power: cannot walk (slowness), cannot jump (jump boost at 128 is negative), mobs stop pathfinding
            e.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 6, 9, false, false, false));
            e.addEffect(new MobEffectInstance(MobEffects.JUMP, 6, 128, false, false, false));
            if (e instanceof Mob m) m.getNavigation().stop();
            if (s.age % 10 == 0) s.level.sendParticles(ParticleTypes.FLAME, e.getX(), e.getY() + e.getBbHeight() * 0.5, e.getZ(), 6, 0.4, 0.6, 0.4, 0.04);
        }
        s.locked.keySet().retainAll(ids); // whoever left (or died) is free again
        if (s.age % 20 == 0) s.level.playSound(null, c.x, c.y, c.z, SoundEvents.BLAZE_BURN, SoundSource.HOSTILE, 3.0f, 0.6f);
    }

    /** Releases a held Hellblaze (Alt + left click let go, ability changed...). */
    public static void stopHeld(ServerPlayer player) {
        for (Active s : ACTIVE) if (s.caster == player && s.held) s.ending = true;
    }

    private static boolean stillHeld(Active s) {
        return s.caster instanceof ServerPlayer sp && hasSkill(Type.HELLBLAZE_WAVE, NntzForms.current(sp));
    }

    private static void finish(Active s) {
        if (s.visual != null) s.visual.discard();
        if (s.held && s.caster instanceof ServerPlayer sp) NntzFormAbilities.applyCooldown(sp, NntzFormAbilities.Ability.HELLBLAZE_WAVE, s.type.cooldownSeconds * 20); // the cooldown starts when it ends
    }

    // ---------------------------------------------------------------- loop
    private static void tickAll() {
        if (ACTIVE.isEmpty()) return;
        for (Iterator<Active> it = ACTIVE.iterator(); it.hasNext(); ) {
            Active s = it.next();
            if (s.caster.isRemoved() || !s.caster.isAlive() || s.caster.level() != s.level || s.ending || (s.held && !stillHeld(s))) {
                finish(s);
                it.remove();
                continue;
            }
            s.age++;
            switch (s.type) {
                case BLACK_HOLE -> tickBlackHole(s);
                case SWORD_RAIN -> tickSwordRain(s);
                case JUDGMENT_PILLAR -> tickPillar(s);
                case HELLBLAZE_WAVE -> tickHellblaze(s);
            }
            if (s.age >= total(s.type)) {
                finish(s);
                it.remove();
            }
        }
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        tickAll();
    }
}

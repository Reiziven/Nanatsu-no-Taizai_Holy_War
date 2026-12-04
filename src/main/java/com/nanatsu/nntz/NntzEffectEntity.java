package com.nanatsu.nntz;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.AnimationState;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

import java.util.List;

/**
 * Visual/ability entities from the "poderes" folder (sun, lightning, darkness, ...).
 * Normally they only play their looping animation and disappear after a few seconds.
 * When a mob fires one ({@link #launch}) it also flies forward and damages what it hits,
 * using the numbers of the Bedrock projectile entity (damage, speed, explosion size).
 */
public class NntzEffectEntity extends Entity implements NntzGeo {
    public static final int LIFETIME_TICKS = 200;
    public static final int PROJECTILE_LIFETIME_TICKS = 100;
    /** Multiplies every projectile's Bedrock impact damage. Lower it (e.g. 0.25) if shots hurt players too much. */
    public static final float PROJECTILE_DAMAGE_SCALE = 1.0f;

    /** Radius of a Holy Barrier sphere (0 = an ordinary effect). The barrier owns the entity's lifetime: see {@link NntzHolyBarrier}. */
    private static final EntityDataAccessor<Float> BARRIER_RADIUS = SynchedEntityData.defineId(NntzEffectEntity.class, EntityDataSerializers.FLOAT);

    /** Size multiplier of a Dark / Holy Portal gate (config portal.sizeMultiplier), sent to the clients that draw it. */
    private static final EntityDataAccessor<Float> PORTAL_SCALE = SynchedEntityData.defineId(NntzEffectEntity.class, EntityDataSerializers.FLOAT);

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    private final NntzEntityDef def;

    // projectile mode (only set when fired by a mob)
    private LivingEntity owner;
    private NntzCombat.Proj proj;

    public NntzEffectEntity(EntityType<? extends NntzEffectEntity> type, Level level, NntzEntityDef def) {
        super(type, level);
        this.def = def;
        this.noPhysics = true;
    }

    @Override
    public NntzEntityDef def() {
        return def;
    }

    /** Radius of the Holy Barrier this entity draws, or 0 when it is a normal effect. */
    public float barrierRadius() {
        return entityData.get(BARRIER_RADIUS);
    }

    public float portalScale() {
        return entityData.get(PORTAL_SCALE);
    }

    public void setPortalScale(float scale) {
        entityData.set(PORTAL_SCALE, scale);
    }

    public void setBarrierRadius(float radius) {
        entityData.set(BARRIER_RADIUS, radius);
    }

    /** A barrier's sphere is rebuilt by the barrier itself, so it is never written to the world save. */
    @Override
    public boolean shouldBeSaved() {
        return barrierRadius() <= 0.0f && super.shouldBeSaved();
    }

    /** Turns this effect into a projectile fired by {@code shooter} (a mob or a player). Call before adding it to the level. */
    public void launch(LivingEntity shooter, Vec3 velocity, NntzCombat.Proj stats) {
        this.owner = shooter;
        this.proj = stats;
        setDeltaMovement(velocity);
        setYRot((float) (Mth.atan2(velocity.x, velocity.z) * (180.0 / Math.PI)));
        setXRot((float) (Mth.atan2(velocity.y, velocity.horizontalDistance()) * (180.0 / Math.PI)));
    }

    @Override
    public void tick() {
        super.tick();
        if (proj == null) {
            if (barrierRadius() > 0.0f) return; // a Holy Barrier sphere stays until the barrier discards it
            if (!level().isClientSide && tickCount > (def.name().equals("hellblaze_wave") ? 400 : LIFETIME_TICKS)) discard();
            return;
        }
        Vec3 from = position();
        Vec3 motion = getDeltaMovement();
        if (proj.gravity() > 0) {
            motion = motion.add(0, -0.02 * Math.min(proj.gravity(), 3.0f), 0);
            setDeltaMovement(motion);
        }
        Vec3 to = from.add(motion);
        if (!level().isClientSide) {
            if (tickCount > PROJECTILE_LIFETIME_TICKS || owner == null || !owner.isAlive()) {
                discard();
                return;
            }
            BlockHitResult block = level().clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this));
            Vec3 end = block.getType() == HitResult.Type.MISS ? to : block.getLocation();
            LivingEntity hit = null;
            double best = Double.MAX_VALUE;
            AABB area = getBoundingBox().expandTowards(motion).inflate(0.6);
            for (Entity e : level().getEntities(this, area)) {
                if (!(e instanceof LivingEntity le) || !canHit(le)) continue;
                var clip = le.getBoundingBox().inflate(0.35).clip(from, end);
                if (clip.isPresent()) {
                    double d = from.distanceToSqr(clip.get());
                    if (d < best) {
                        best = d;
                        hit = le;
                    }
                }
            }
            if (hit != null) {
                impact(hit, hit.position().add(0, hit.getBbHeight() * 0.5, 0));
                return;
            }
            if (block.getType() != HitResult.Type.MISS) {
                impact(null, block.getLocation());
                return;
            }
        }
        setPos(to.x, to.y, to.z);
    }

    /** Mobs use their faction rules; a player's shot hurts everything alive except the player, their summoned clones and armor stands. */
    private boolean canHit(LivingEntity other) {
        if (owner instanceof NntzEntity mob) return mob.canProjectileHit(other);
        if (other == owner || !other.isAlive() || other instanceof ArmorStand) return false;
        if (other instanceof Player p && (p.isCreative() || p.isSpectator())) return false;
        return !(other instanceof NntzEntity n && n.isSummonedBy(owner));
    }

    private void impact(LivingEntity direct, Vec3 where) {
        float damage = proj.damage() * PROJECTILE_DAMAGE_SCALE;
        if (direct != null) {
            direct.hurt(level().damageSources().indirectMagic(this, owner), damage);
            NntzDivine.onHit(owner, direct);
            if (proj.fire()) direct.setRemainingFireTicks(80);
        }
        float radius = Mth.clamp(proj.explosion() * 0.5f, 0.0f, 4.0f);
        if (radius > 0.5f && level() instanceof ServerLevel server) {
            List<Entity> near = level().getEntities(this, new AABB(where, where).inflate(radius));
            for (Entity e : near) {
                if (e == direct || !(e instanceof LivingEntity le) || !canHit(le)) continue;
                le.hurt(level().damageSources().indirectMagic(this, owner), damage * 0.5f);
                NntzDivine.onHit(owner, le);
                if (proj.fire()) le.setRemainingFireTicks(60);
            }
            server.sendParticles(ParticleTypes.EXPLOSION, where.x, where.y, where.z, 1, 0, 0, 0, 0);
            level().playSound(null, where.x, where.y, where.z, SoundEvents.GENERIC_EXPLODE, SoundSource.HOSTILE, 1.0f, 1.2f);
        }
        discard();
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(BARRIER_RADIUS, 0.0f);
        builder.define(PORTAL_SCALE, 1.0f);
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        RawAnimation idle = RawAnimation.begin().thenLoop("animation." + def.geo() + ".idle");
        controllers.add(new AnimationController<NntzEffectEntity>(this, "idle", 0,
                (AnimationState<NntzEffectEntity> state) -> state.setAndContinue(idle)));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }
}

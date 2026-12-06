package com.nanatsu.nntz;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.control.FlyingMoveControl;
import net.minecraft.world.entity.ai.control.MoveControl;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.ai.navigation.FlyingPathNavigation;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import software.bernie.geckolib.core.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.core.animation.AnimatableManager;
import software.bernie.geckolib.core.animation.AnimationController;
import software.bernie.geckolib.core.animation.AnimationState;
import software.bernie.geckolib.core.animation.RawAnimation;
import software.bernie.geckolib.core.object.PlayState;
import software.bernie.geckolib.util.GeckoLibUtil;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * One class for every converted mob. Looks (model, texture, animations), stats and the faction
 * tags come from the {@link NntzEntityDef} it was created with.
 */
public class NntzEntity extends PathfinderMob implements NntzGeo {
    public static final double MAX_JAVA_HEALTH = 1024.0;
    /** Melee reach of every mob, in blocks, measured between the two hitboxes (vanilla mobs only reach about 1). */
    public static final double MELEE_REACH = 3.0;
    private static final ResourceLocation DAY_POWER_ID = new ResourceLocation(NntzMod.MODID, "day_power");

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    private final NntzEntityDef def;
    private final Set<String> targetFamilies;
    private float hurtScale;
    private final NntzCombat.Ranged ranged;
    private final int regenLevel;
    private int shootCooldown = 40;
    private final NntzDayPower.Power power;
    private NntzDayPower.Boost activeBoost;
    private boolean hurtScaleInherited;

    // ---- biblical ranks (see NntzRank / NntzDivine)
    /** > 0 while a hit that is allowed to hurt this being is being applied (the only time its health may go down). */
    private int damageWindow;

    /** LivingEntity's synched health slot (the only static EntityDataAccessor<Float> declared there). */
    private static final net.minecraft.network.syncher.EntityDataAccessor<Float> HEALTH_SLOT = findHealthSlot();

    @SuppressWarnings("unchecked")
    private static net.minecraft.network.syncher.EntityDataAccessor<Float> findHealthSlot() {
        try {
            for (java.lang.reflect.Field f : net.minecraft.world.entity.LivingEntity.class.getDeclaredFields()) {
                if (!java.lang.reflect.Modifier.isStatic(f.getModifiers()) || f.getType() != net.minecraft.network.syncher.EntityDataAccessor.class) continue;
                if (f.getGenericType() instanceof java.lang.reflect.ParameterizedType pt
                        && pt.getActualTypeArguments().length == 1 && pt.getActualTypeArguments()[0] == Float.class) {
                    f.setAccessible(true);
                    return (net.minecraft.network.syncher.EntityDataAccessor<Float>) f.get(null);
                }
            }
        } catch (Throwable t) {
            NntzMod.LOGGER.warn("[nntz] reflection: cannot read the health slot ({}); raw health writes are only undone on the next tick", t.toString());
        }
        return null;
    }

    /**
     * Called by the SynchedEntityData mixin before ANY write into this being's synched data (this is what "true damage" mods use:
     * they find the Float that equals the health and write it directly, skipping setHealth / hurt). True = refuse the write.
     * Only health going DOWN outside an allowed hit is refused; healing and allowed hits go through.
     */
    public boolean nntz$blocksSyncedWrite(net.minecraft.network.syncher.EntityDataAccessor<?> accessor, Object value) {
        if (def == null || damageWindow != 0 || HEALTH_SLOT == null || !(value instanceof Float f)) return false;
        if (level().isClientSide || !HEALTH_SLOT.equals(accessor) || !NntzDivine.tamperGuarded(this) || !healthTrustedAlive()) return false;
        if (Float.isFinite(f) && f >= getHealth()) return false;
        noteRemovalAttempt();
        return true;
    }
    /** Last health this being legitimately had (changed only by allowed hits, setHealth calls and healing); -1 = not known yet. */
    private float trustedHealth = -1.0F;
    /** Set when the mod itself removes this mob on purpose (summon expired, changed form): the anchor lets it go. */
    private boolean internalRemoval;

    // ---- optional: summoned by a player's sword (clones). Fights for the owner and vanishes after a while.
    private UUID summoner;
    private int lifespan = -1;

    // ---- optional: this being is somebody's guardian angel (see NntzGuardianAngel). It is a summoner-style ally that does NOT trail
    // its owner around like a pet: it only follows while the player has asked it to stay (guardianFollow).
    private boolean guardianAngel;
    private boolean guardianFollow;

    public boolean isGuardianAngel() {
        return guardianAngel;
    }

    /** Marks this being as a guardian angel; {@code follow} = it stays at the owner's side (summoned by the player). */
    public void setGuardianAngel(boolean follow) {
        this.guardianAngel = true;
        this.guardianFollow = follow;
    }

    public void setGuardianFollow(boolean follow) {
        this.guardianFollow = follow;
    }

    public UUID summonerUuid() {
        return summoner;
    }

    // ---- optional flight (only for entities listed in NntzFlyers)
    private final boolean canFly;
    private boolean flying;
    private int flightTicks;
    private PathNavigation groundNav;
    private MoveControl groundMove;
    private PathNavigation airNav;
    private MoveControl airMove;

    public NntzEntity(EntityType<? extends NntzEntity> type, Level level, NntzEntityDef def) {
        super(type, level);
        this.def = def;
        this.targetFamilies = new HashSet<>(Arrays.asList(def.targets()));
        // The Bedrock pack has bosses with 5000-6600 HP. NntzHealthCap lifts vanilla's 1024 cap so they get their
        // real health; only if that failed do we fall back to scaling incoming damage.
        this.hurtScale = def.health() > maxHealthCap() ? (float) (maxHealthCap() / def.health()) : 1.0f;
        this.ranged = NntzCombat.RANGED.get(def.name());
        this.regenLevel = NntzRegen.level(def.name());
        this.power = NntzDayPower.get(def.name());
        // Goals must be added here, not in registerGoals(): Mob's constructor calls registerGoals()
        // before 'def' is assigned, which would throw a NullPointerException and stop the entity from spawning.
        this.canFly = NntzFlyers.canFly(def);
        if (canFly) {
            this.groundNav = this.navigation;
            this.groundMove = this.moveControl;
            this.airNav = new FlyingPathNavigation(this, level);
            this.airMove = new FlyingMoveControl(this, 20, true);
        }
        initGoals();
        this.canBlink = canBlink(def);
        applyConfigMultipliers();
    }

    // ------------------------------------------------------------------ teleport (strong mobs: Arthur and above)
    private static final java.util.Set<String> NO_BLINK_FAMILIES =
            java.util.Set.of("armor_stand", "stone", "portal", "npc", "clone", "dakonblackrose", "dakonblackrose1", "tnt");

    private final boolean canBlink;
    private int blinkCooldown = 0;
    private int lastBlinkTick = -1000;

    private static boolean canBlink(NntzEntityDef def) {
        if (def.kind() != NntzEntityDef.Kind.WALKER || def.speed() <= 0.0D || def.group().equals("misc")) return false;
        for (String f : def.families()) if (NO_BLINK_FAMILIES.contains(f)) return false;
        return def.health() >= NntzConfig.teleportMinHealth();
    }

    private static final double BLINK_FAR_SQ = 12.0D * 12.0D;
    /** Ticks without being able to hit the target (while hurt, stuck or cut off) before the mob forces its way to it. */
    private static final int ANTI_CHEESE_TICKS = 40;
    /** Last tick this mob really hit / shot something. */
    private int lastActionTick = 0;
    private int cutOffTicks = 0;
    private int unreachableChecks = 0;
    private int stuckChecks = 0;
    private net.minecraft.world.phys.Vec3 stuckPos = net.minecraft.world.phys.Vec3.ZERO;

    /** True when the mob can hurt the target right now: in melee reach with a clear line, or something to shoot it with. */
    private boolean canHitNow(LivingEntity t) {
        if (!hasLineOfSight(t)) return false;
        if (ranged != null) return true;
        return hitboxGap(getBoundingBox(), t.getBoundingBox()) <= MELEE_REACH;
    }

    /**
     * Teleports ONLY to reach the target (no random blinks, none just because it was hit), but it never lets itself be cheesed:
     *  - the target is far away (more than 12 blocks) and the mob cannot shoot it,
     *  - the mob has been unable to hit the target for 2 seconds although it is being hurt / has no path / is not moving
     *    (a player on a pillar, in a hole, hitting through a wall or a 1-block gap, a mob boxed in obsidian...),
     *  - the target is walled in so that no free spot with a clear line to it exists: the mob then breaks the blocks in the way.
     */
    private void blinkTick() {
        if (!canBlink || level().isClientSide || !isAlive() || isNoAi() || !NntzConfig.teleportEnabled()) return;
        if (blinkCooldown > 0) blinkCooldown--;
        LivingEntity target = getTarget();
        if (target == null || !target.isAlive()) {
            cutOffTicks = unreachableChecks = stuckChecks = 0;
            return;
        }
        double d2 = distanceToSqr(target);
        if (d2 > 64.0D * 64.0D) return;
        boolean canHit = canHitNow(target);
        if (canHit) {
            cutOffTicks = unreachableChecks = stuckChecks = 0;
            stuckPos = position();
            return;
        }
        cutOffTicks++;

        // far away: close the gap
        if (blinkCooldown <= 0 && d2 > BLINK_FAR_SQ && !(ranged != null && getSensing().hasLineOfSight(target))) {
            blinkNear(target);
            return;
        }
        if (tickCount % 20 != 0) return;
        var path = getNavigation().createPath(target, 1);
        if (path == null || !path.canReach()) unreachableChecks++;
        else unreachableChecks = 0;
        if (position().distanceToSqr(stuckPos) < 1.0D) stuckChecks++;
        else stuckChecks = 0;
        stuckPos = position();
        // hurt by something it cannot hit back (the classic cheese: hitting from a spot the mob cannot use)
        boolean beingHit = getLastHurtByMob() != null && tickCount - getLastHurtByMobTimestamp() < 100 && tickCount - lastActionTick > ANTI_CHEESE_TICKS;
        boolean cheesed = cutOffTicks >= ANTI_CHEESE_TICKS && (beingHit || unreachableChecks >= 2 || stuckChecks >= 2);
        if (cheesed && blinkCooldown <= 0) {
            cutOffTicks = unreachableChecks = stuckChecks = 0;
            blinkNear(target);
        }
    }

    /** Anti-cheese last resort: removes the blocks between the mob and a walled-in target (no drops, bedrock-like blocks stay). */
    private void breakOutTowards(LivingEntity target) {
        if (!(level() instanceof net.minecraft.server.level.ServerLevel server)) return;
        net.minecraft.world.phys.Vec3 from = getEyePosition();
        net.minecraft.world.phys.Vec3 to = target.getEyePosition();
        double len = from.distanceTo(to);
        if (len < 0.1D) return;
        net.minecraft.world.phys.Vec3 step = to.subtract(from).scale(0.5D / len);
        net.minecraft.world.phys.Vec3 cur = from;
        int broken = 0;
        for (double d = 0; d < len && broken < 6; d += 0.5D) {
            cur = cur.add(step);
            net.minecraft.core.BlockPos bp = net.minecraft.core.BlockPos.containing(cur);
            var state = server.getBlockState(bp);
            if (state.isAir() || state.getDestroySpeed(server, bp) < 0.0F) continue; // air / bedrock-like
            if (server.destroyBlock(bp, false)) broken++;
        }
        if (broken > 0) {
            server.playSound(null, getX(), getY(), getZ(), net.minecraft.sounds.SoundEvents.GENERIC_EXPLODE,
                    net.minecraft.sounds.SoundSource.HOSTILE, 0.6F, 1.2F);
        }
        blinkCooldown = NntzConfig.teleportCooldown();
    }

    private boolean clearLine(double x, double y, double z, LivingEntity target) {
        net.minecraft.world.phys.Vec3 eye = new net.minecraft.world.phys.Vec3(x, y + getEyeHeight(), z);
        var ctx = new net.minecraft.world.level.ClipContext(eye, target.getEyePosition(),
                net.minecraft.world.level.ClipContext.Block.COLLIDER, net.minecraft.world.level.ClipContext.Fluid.NONE, this);
        return level().clip(ctx).getType() == net.minecraft.world.phys.HitResult.Type.MISS;
    }

    /** Teleport 1.5 - 2.6 blocks from the target, on solid ground (anywhere for flying mobs), and face it. */
    private void blinkNear(LivingEntity target) {
        if (!(level() instanceof net.minecraft.server.level.ServerLevel server)) return;
        for (int i = 0; i < 40; i++) {
            double angle = random.nextDouble() * Math.PI * 2.0D;
            double radius = 1.5D + random.nextDouble() * 1.1D + target.getBbWidth() * 0.5D;
            double x = target.getX() + Math.cos(angle) * radius;
            double z = target.getZ() + Math.sin(angle) * radius;
            for (int dy = 2; dy >= -3; dy--) {
                double y = Math.floor(target.getY()) + dy;
                if (!canStandAt(x, y, z) || !clearLine(x, y, z, target)) continue;
                double ox = getX(), oy = getY(), oz = getZ();
                server.sendParticles(net.minecraft.core.particles.ParticleTypes.PORTAL, ox, oy + getBbHeight() * 0.5D, oz,
                        30, getBbWidth() * 0.5D, getBbHeight() * 0.5D, getBbWidth() * 0.5D, 0.2D);
                server.playSound(null, ox, oy, oz, net.minecraft.sounds.SoundEvents.ENDERMAN_TELEPORT,
                        net.minecraft.sounds.SoundSource.HOSTILE, 1.0F, 1.0F);
                getNavigation().stop();
                setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
                moveTo(x, y, z, getYRot(), getXRot());
                fallDistance = 0;
                getLookControl().setLookAt(target, 60.0F, 60.0F);
                lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, target.getEyePosition());
                server.sendParticles(net.minecraft.core.particles.ParticleTypes.PORTAL, x, y + getBbHeight() * 0.5D, z,
                        30, getBbWidth() * 0.5D, getBbHeight() * 0.5D, getBbWidth() * 0.5D, 0.2D);
                server.playSound(null, x, y, z, net.minecraft.sounds.SoundEvents.ENDERMAN_TELEPORT,
                        net.minecraft.sounds.SoundSource.HOSTILE, 1.0F, 1.0F);
                int base = NntzConfig.teleportCooldown();
                blinkCooldown = base + random.nextInt(Math.max(1, base / 2));
                lastBlinkTick = tickCount;
                lastActionTick = tickCount;
                return;
            }
        }
        // no free spot with a clear line to the target (it is walled in): dig towards it
        breakOutTowards(target);
    }

    private boolean canStandAt(double x, double y, double z) {
        net.minecraft.world.phys.AABB box = getBoundingBox().move(x - getX(), y - getY(), z - getZ());
        if (!level().noCollision(this, box) || level().containsAnyLiquid(box)) return false;
        if (canFly) return true;
        net.minecraft.core.BlockPos below = net.minecraft.core.BlockPos.containing(x, y - 0.01D, z);
        return level().getBlockState(below).isFaceSturdy(level(), below, net.minecraft.core.Direction.UP)
                && !level().getBlockState(below).is(net.minecraft.world.level.block.Blocks.MAGMA_BLOCK);
    }

    private static final ResourceLocation CFG_SPEED_ID = new ResourceLocation(NntzMod.MODID, "config_speed");
    private static final ResourceLocation CFG_DAMAGE_ID = new ResourceLocation(NntzMod.MODID, "config_damage");

    /** Speed and melee damage multipliers from the config (transient, re-applied every time the mob is created or loaded). */
    private void applyConfigMultipliers() {
        applyMult(Attributes.MOVEMENT_SPEED, CFG_SPEED_ID, NntzConfig.mult(def.name(), NntzConfig.Stat.SPEED));
        applyMult(Attributes.FLYING_SPEED, CFG_SPEED_ID, NntzConfig.mult(def.name(), NntzConfig.Stat.SPEED));
        applyMult(Attributes.ATTACK_DAMAGE, CFG_DAMAGE_ID, rankDamageMult() * NntzConfig.mult(def.name(), NntzConfig.Stat.DAMAGE));
    }

    private void applyMult(net.minecraft.world.entity.ai.attributes.Attribute attribute,
                           ResourceLocation id, double mult) {
        var inst = getAttribute(attribute);
        if (inst == null) return;
        UUID modId = modifierUuid(id);
        inst.removeModifier(modId);
        if (mult != 1.0D) inst.addTransientModifier(new AttributeModifier(modId, id.toString(), mult - 1.0D, AttributeModifier.Operation.MULTIPLY_TOTAL));
    }

    /** 1.20.1 identifies attribute modifiers by UUID, so derive a stable one from the modifier's namespaced id. */
    private static UUID modifierUuid(ResourceLocation id) {
        return UUID.nameUUIDFromBytes(id.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    /** Highest max health an entity can have: the lifted cap, or vanilla's 1024 if lifting failed. */
    public static double maxHealthCap() {
        return NntzHealthCap.isLifted() ? NntzHealthCap.NEW_MAX : MAX_JAVA_HEALTH;
    }

    /** Every nntz entity (melee and projectiles) deals this many times its original damage. */
    public static final double GLOBAL_DAMAGE_MULT = 1.5D;
    /** Greater and supreme beings deal this many times their original damage instead. */
    public static final double HIGH_RANK_DAMAGE_MULT = 2.0D;

    public static double damageMultFor(NntzEntityDef d) {
        return NntzConfig.rank(d).atLeast(NntzRank.GREATER) ? HIGH_RANK_DAMAGE_MULT : GLOBAL_DAMAGE_MULT;
    }

    private double rankDamageMult() {
        return damageMultFor(def);
    }

    public static AttributeSupplier.Builder createAttributes(NntzEntityDef def) {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, Math.min(def.health(), maxHealthCap()))
                .add(Attributes.MOVEMENT_SPEED, def.speed())
                .add(Attributes.ATTACK_DAMAGE, meleeDamage(def))
                .add(Attributes.FLYING_SPEED, Math.max(0.25, def.speed() * 1.5))
                .add(Attributes.FOLLOW_RANGE, NntzCombat.RANGED.containsKey(def.name()) ? 64.0 : 40.0);
    }

    /**
     * Physical attack damage: the Bedrock value when the pack has one. Ranged-only mobs (archangels and
     * other projectile casters) have none in the pack, so they get half of their projectile's impact damage.
     */
    public static double meleeDamage(NntzEntityDef def) {
        if (def.attack() > 0) return def.attack();
        NntzCombat.Ranged r = NntzCombat.RANGED.get(def.name());
        if (r != null) {
            NntzCombat.Proj p = NntzCombat.PROJECTILES.get(r.projectile());
            return Math.max(6.0, (p != null ? p.damage() : 10.0f) * 0.5);
        }
        return 0.0;
    }

    @Override
    public NntzEntityDef def() {
        return def;
    }

    // ------------------------------------------------------------------ AI
    @Override
    protected void registerGoals() {
        // intentionally empty, see initGoals()
    }

    private void initGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        if (meleeDamage(def) > 0 && def.speed() > 0) {
            goalSelector.addGoal(2, new ReachMeleeGoal(1.1));
        }
        if (ranged != null && NntzCombat.PROJECTILES.containsKey(ranged.projectile())) {
            goalSelector.addGoal(1, new ShootGoal());
        }
        if (NntzLightCircle.canCast(def)) {
            goalSelector.addGoal(1, new LightCircleGoal()); // archangels and the supreme deity cast the Circle of Light
        }
        if (def.name().equals("zeldris") || def.name().equals("zeldris_nether")) {
            goalSelector.addGoal(1, new NebulaGoal()); // Zeldris casts the Omnius Nebula
        }
        if (def.speed() > 0) {
            goalSelector.addGoal(5, new WaterAvoidingRandomStrollGoal(this, 0.8) {
                @Override
                public boolean canUse() {
                    return !flying && super.canUse();
                }
            });
            if (canFly) goalSelector.addGoal(5, new FlyWanderGoal());
            goalSelector.addGoal(6, new LookAtPlayerGoal(this, Player.class, 8.0f));
            goalSelector.addGoal(7, new RandomLookAroundGoal(this));
        }
        // summoned clones behave like tamed pets: follow the owner, defend them, attack what they attack
        goalSelector.addGoal(4, new FollowSummonerGoal());
        targetSelector.addGoal(0, new SummonerTargetGoal(true));
        targetSelector.addGoal(1, new SummonerTargetGoal(false));
        targetSelector.addGoal(1, new HurtByTargetGoal(this));
        if ((meleeDamage(def) > 0 || ranged != null) && targetFamilies.size() > 0) {
            targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, LivingEntity.class, 10, true, false, other -> summoner == null && isEnemyOf(other)));
        }
    }

    /** Faction test replacing Bedrock's nearest_attackable_target family filters. */
    /** Whether this mob's projectiles may hurt {@code other}: its current target or any enemy faction. */
    boolean canProjectileHit(LivingEntity other) {
        if (other == this || !other.isAlive()) return false;
        if (other instanceof Player p && (p.isCreative() || p.isSpectator())) return false;
        if (summoner != null) return other == getTarget(); // a tamed clone only hurts what it is fighting
        return other == getTarget() || isEnemyOf(other);
    }

    /** Makes this mob a temporary ally of {@code owner}: never targets them, attacks monsters instead. */
    public void setSummoner(LivingEntity owner, int lifespanTicks) {
        this.summoner = owner.getUUID();
        this.lifespan = lifespanTicks;
        applySummonerFactions();
    }

    /** A tamed clone never targets its owner, other players or fellow clones of the same owner. */
    @Override
    public void setTarget(LivingEntity target) {
        if (summoner != null && target != null
                && (target instanceof Player || target.getUUID().equals(summoner)
                || (target instanceof NntzEntity o && summoner.equals(o.summoner)))) {
            return;
        }
        super.setTarget(target);
    }

    /** Tamed clone: runs after its owner when they get away, and teleports to them when far. */
    private class FollowSummonerGoal extends Goal {
        private Player owner;

        FollowSummonerGoal() {
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            if (summoner == null || getTarget() != null || def.speed() <= 0) return false;
            if (guardianAngel && !guardianFollow) return false; // a guardian does not trail you around
            owner = level().getPlayerByUUID(summoner);
            return owner != null && owner.isAlive() && distanceToSqr(owner) > 5.0 * 5.0;
        }

        @Override
        public boolean canContinueToUse() {
            return summoner != null && getTarget() == null && owner != null && owner.isAlive()
                    && !(guardianAngel && !guardianFollow) && distanceToSqr(owner) > 2.5 * 2.5;
        }

        @Override
        public void tick() {
            getLookControl().setLookAt(owner, 10.0f, 30.0f);
            if (distanceToSqr(owner) > 24.0 * 24.0) {
                moveTo(owner.getX() + (random.nextDouble() - 0.5) * 3.0, owner.getY(), owner.getZ() + (random.nextDouble() - 0.5) * 3.0, getYRot(), getXRot());
                getNavigation().stop();
                return;
            }
            if (tickCount % 10 == 0 || getNavigation().isDone()) getNavigation().moveTo(owner, 1.2);
        }

        @Override
        public void stop() {
            getNavigation().stop();
        }
    }

    /** Tamed clone: attacks whoever hurt its owner (defend) or whatever its owner just hit. */
    private class SummonerTargetGoal extends net.minecraft.world.entity.ai.goal.target.TargetGoal {
        private final boolean defend;
        private LivingEntity wanted;
        private int stamp;
        private int seen;

        SummonerTargetGoal(boolean defend) {
            super(NntzEntity.this, false);
            this.defend = defend;
            setFlags(EnumSet.of(Flag.TARGET));
        }

        @Override
        public boolean canUse() {
            if (summoner == null) return false;
            Player owner = level().getPlayerByUUID(summoner);
            if (owner == null) return false;
            LivingEntity t = defend ? owner.getLastHurtByMob() : owner.getLastHurtMob();
            stamp = defend ? owner.getLastHurtByMobTimestamp() : owner.getLastHurtMobTimestamp();
            if (t == null || stamp == seen || !t.isAlive() || t == NntzEntity.this) return false;
            if (t instanceof Player || (t instanceof NntzEntity o && summoner.equals(o.summoner))) return false;
            wanted = t;
            return true;
        }

        @Override
        public void start() {
            seen = stamp;
            NntzEntity.this.setTarget(wanted);
            super.start();
        }
    }

    public boolean isSummonedBy(Entity entity) {
        return summoner != null && entity != null && summoner.equals(entity.getUUID());
    }

    private void applySummonerFactions() {
        targetFamilies.removeAll(List.of("player", "pecado", "pecados"));
        targetFamilies.add("monster");
        targetFamilies.add("demonio");
    }

    private boolean isEnemyOf(LivingEntity other) {
        if (other == this || !other.isAlive()) return false;
        if (summoner != null && (other instanceof Player || other.getUUID().equals(summoner)
                || (other instanceof NntzEntity o && summoner.equals(o.summoner)))) {
            return false;
        }
        if (other instanceof Player p) {
            if (p.isCreative() || p.isSpectator()) return false;
            NntzFormDefs.Form form = NntzForms.current(p);
            if (form == null) return targetFamilies.contains("player");
            // transformed player: judged by the form's Bedrock type_family (which replaces "player")
            for (String f : form.families()) {
                if (def.hasFamily(f)) return false; // same faction
            }
            for (String f : form.families()) {
                if (targetFamilies.contains(f)) return true;
            }
            return false;
        }
        if (other instanceof NntzEntity o) {
            for (String f : o.def.families()) {
                if (def.hasFamily(f)) return false; // same faction
            }
            for (String f : o.def.families()) {
                if (targetFamilies.contains(f)) return true;
            }
            return false;
        }
        return other instanceof Enemy && targetFamilies.contains("monster");
    }

    // --------------------------------------------------------------- misc
    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (summoner != null) tag.putUUID("NntzSummoner", summoner);
        if (lifespan > 0) tag.putInt("NntzLifespan", lifespan);
        if (guardianAngel) tag.putBoolean("NntzGuardianAngel", true);
        if (hurtScaleInherited) tag.putFloat("NntzHurtScale", hurtScale);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        // A freshly created mob (chunk load, form change) may set its saved health. A /data merge on a running mob may not: that
        // would be a way around the invulnerability.
        boolean fresh = tickCount == 0;
        if (fresh) damageWindow++;
        try {
            readNntzData(tag);
        } finally {
            if (fresh) damageWindow--;
        }
    }

    private void readNntzData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.hasUUID("NntzSummoner")) {
            summoner = tag.getUUID("NntzSummoner");
            applySummonerFactions();
        }
        if (tag.contains("NntzLifespan")) lifespan = tag.getInt("NntzLifespan");
        if (tag.getBoolean("NntzGuardianAngel")) guardianAngel = true; // an angel loaded from disk is an orphan: NntzGuardianAngel.validate sends her home
        if (tag.contains("NntzHurtScale")) {
            hurtScale = tag.getFloat("NntzHurtScale");
            hurtScaleInherited = true;
        }
        migrateCappedHealth();
    }

    /**
     * Mobs saved before the cap was lifted have max health 1024 stored in their NBT (which overrides the new
     * default) plus a damage scale. Give them their real max health, keeping the same health percentage.
     */
    private void migrateCappedHealth() {
        if (maxHealthCap() <= MAX_JAVA_HEALTH) return;
        var max = getAttribute(Attributes.MAX_HEALTH);
        if (max == null || max.getBaseValue() != MAX_JAVA_HEALTH || def.health() <= MAX_JAVA_HEALTH) return;
        float fraction = getHealth() / (float) MAX_JAVA_HEALTH;
        max.setBaseValue(def.health());
        hurtScale = 1.0f;
        hurtScaleInherited = false;
        setHealth(fraction * (float) def.health());
    }

    @Override
    protected void actuallyHurt(DamageSource source, float amount) {
        super.actuallyHurt(source, amount * hurtScale * NntzSpawns.damageTakenFactor(def) / (float) Math.max(0.01D, NntzConfig.mult(def.name(), NntzConfig.Stat.HEALTH)) * (activeBoost != null ? activeBoost.damageTaken() : 1.0f) * (channelingNebula ? NEBULA_DAMAGE_TAKEN : 1.0f));
    }

    @Override
    public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        if (NntzDivine.isAnchored(this)) return false;
        // Naturally spawned mobs despawn like vanilla ones (otherwise they would fill the mob cap forever);
        // eggs, commands, spawners and name-tagged mobs stay.
        return getPersistentData().getBoolean("nntz_natural");
    }

    @Override
    public net.minecraft.world.entity.SpawnGroupData finalizeSpawn(net.minecraft.world.level.ServerLevelAccessor level,
            net.minecraft.world.DifficultyInstance difficulty, net.minecraft.world.entity.MobSpawnType reason,
            net.minecraft.world.entity.SpawnGroupData groupData, net.minecraft.nbt.CompoundTag dataTag) {
        if (reason == net.minecraft.world.entity.MobSpawnType.NATURAL
                || reason == net.minecraft.world.entity.MobSpawnType.CHUNK_GENERATION) {
            getPersistentData().putBoolean("nntz_natural", true);
        }
        return super.finalizeSpawn(level, difficulty, reason, groupData, dataTag);
    }

    @Override
    public boolean doHurtTarget(Entity target) {
        if (!level().isClientSide) triggerAnim("attack", "attack");
        boolean hit = super.doHurtTarget(target);
        if (hit) lastActionTick = tickCount;
        if (!level().isClientSide) NntzDivine.onHit(this, target);
        return hit;
    }

    // ------------------------------------------------------------------ threat awareness (see NntzThreat)
    private LivingEntity threatEntity;
    private long threatUntil;
    private long lastRemovalScan = -100L;

    public boolean hasSummoner() {
        return summoner != null;
    }

    /** The entity this being currently knows is attacking / trying to erase it (forced as its target), or null. */
    public LivingEntity threat() {
        LivingEntity t = threatEntity;
        if (t == null) return null;
        if (!t.isAlive() || t.isRemoved() || t.level() != level() || level().getGameTime() >= threatUntil) {
            threatEntity = null;
            return null;
        }
        return t;
    }

    /** Something attacked / targeted / tried to remove this being: remember who, and fight it from now on. */
    public void noteThreat(Entity culprit, NntzThreat.Kind kind) {
        if (def == null || level().isClientSide || !(culprit instanceof LivingEntity le)) return;
        if (!NntzThreat.active(this) || !NntzThreat.eligible(this, le)) return;
        threatEntity = le;
        threatUntil = level().getGameTime() + NntzConfig.threatMemoryTicks();
    }

    /** A removal / kill / health write was refused by the anchor: guess the culprit (throttled, a scan is not free). */
    public void noteRemovalAttempt() {
        if (def == null || level().isClientSide || !NntzThreat.active(this)) return;
        long now = level().getGameTime();
        if (now - lastRemovalScan < 5L) return;
        lastRemovalScan = now;
        noteThreat(NntzThreat.guessCulprit(this), NntzThreat.Kind.REMOVAL);
    }

    /** A forced target wins over whatever the target goals (and the other mod's filters) decided. */
    @Override
    public LivingEntity getTarget() {
        if (def != null && !level().isClientSide) {
            LivingEntity t = threat();
            if (t != null) return t;
        }
        return super.getTarget();
    }

    @Override
    public boolean canAttack(LivingEntity target) {
        return (def != null && target == threatEntity) || super.canAttack(target);
    }

    @Override
    public boolean isAlliedTo(Entity other) {
        return (def == null || other != threatEntity) && super.isAlliedTo(other);
    }

    // ------------------------------------------------------------------ ambient aura (client only)
    @Override
    public void aiStep() {
        super.aiStep();
        if (level().isClientSide) NntzAura.tick(this); // slow blinking sparkles around the strong beings, see NntzAura
    }

    // ------------------------------------------------------------------ boss tag
    /** The stronger beings are tagged as bosses in code (see {@link NntzRank#isBoss}); no boss bar is shown. */
    public boolean isBoss() {
        return def != null && NntzRank.isBoss(def);
    }

    // ------------------------------------------------------------------ biblical ranks
    /** Rank of this mob from the config ({@code biblical.entities}). */
    public NntzRank rank() {
        return def == null ? NntzRank.NONE : NntzConfig.rank(def); // def is null while the super constructors run
    }

    public boolean isInternalRemoval() {
        return internalRemoval;
    }

    /** Removes this mob on purpose, even if it is anchored. */
    public void removeInternally() {
        internalRemoval = true;
        discard();
    }

    @Override
    public void knockback(double strength, double x, double z) {
        if (def != null && NntzDivine.noKnockback(this)) return; // GREATER and above: hit but never pushed
        super.knockback(strength, x, z);
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (def != null && !level().isClientSide) noteThreat(source.getEntity(), NntzThreat.Kind.HIT); // even if the hit is refused below
        if (def != null && !level().isClientSide && !NntzDivine.allowHurt(this, source, amount)) return false;
        if (def != null && !level().isClientSide && rank() != NntzRank.NONE && NntzDivine.enabled()) amount *= NntzDivine.DAMAGE_TAKEN;
        damageWindow++;
        try {
            return super.hurt(source, amount);
        } finally {
            damageWindow--;
            if (damageWindow == 0 && def != null && !level().isClientSide) trustedHealth = getHealth();
        }
    }

    /**
     * Anti-tamper for health: something that writes the health value behind setHealth() (raw synched data, reflection, a mixin)
     * is undone here. Health may only go down through an allowed hit; anything else is put back to the last trusted value.
     */
    private void enforceHealth() {
        if (def == null || level().isClientSide || damageWindow != 0 || !NntzDivine.tamperGuarded(this)) return;
        float h = getHealth();
        if (trustedHealth < 0.0F) {
            trustedHealth = h;
            return;
        }
        trustedHealth = Math.min(trustedHealth, getMaxHealth());
        if (trustedHealth > 0.0F && !(h >= trustedHealth)) { // "!(>=)" also catches NaN
            noteRemovalAttempt();
            super.setHealth(trustedHealth); // super: skips our own guard, goes through the normal clamp
        } else if (h > trustedHealth) {
            trustedHealth = h; // healed
        }
    }

    /** True while this being's health is legitimately above 0 (a raw write of 0 / -infinity does not count). */
    public boolean healthTrustedAlive() {
        if (def == null || !NntzDivine.tamperGuarded(this)) return getHealth() > 0.0F;
        return trustedHealth < 0.0F ? getHealth() > 0.0F : trustedHealth > 0.0F;
    }

    @Override
    public void tick() {
        enforceHealth();
        super.tick();
        NntzCounter.tickMob(this); // Meliodas family: Full Counter stance
        NntzDarkSphere.tickMob(this); // Estarossa, Meliodas assault, primordial demon, Zeldris demon king, Abs3, Merascylla: Dark Sphere
        NntzSkills.tickMob(this); // Black Hole / Sword Rain / Judgment Pillar
        NntzHolyArk.tickMob(this); // archangels (GREATER+): Holy Ark
        NntzWindShield.tickMob(this); // Sariel: Wind Shield
        NntzWaterRegen.tickMob(this); // Tarmiel: Water Regeneration
        NntzWaterForm.tickMob(this); // Tarmiel: Water Form
    }

    /** Health may only go down while an allowed hit is being applied (blocks /data merge, commands and other mods setting it directly). */
    @Override
    public void setHealth(float health) {
        if (def != null && damageWindow == 0 && !level().isClientSide && health < getHealth() && NntzDivine.guardsHealth(this)) {
            noteRemovalAttempt();
            return;
        }
        super.setHealth(health);
        if (def != null && !level().isClientSide) trustedHealth = getHealth();
    }

    @Override
    public void die(DamageSource source) {
        if (def != null && damageWindow == 0 && !level().isClientSide && healthTrustedAlive() && NntzDivine.guardsHealth(this)) {
            noteRemovalAttempt();
            enforceHealth();
            return;
        }
        super.die(source);
    }

    /** {@code /kill}. */
    @Override
    public void kill() {
        if (def != null && NntzDivine.blocksKillCommand(this)) return;
        super.kill();
    }

    /** discard() and every other removal that destroys the entity; the anchor refuses it (unloading and dimension changes still work). */
    @Override
    public void remove(Entity.RemovalReason reason) {
        if (def != null && reason.shouldDestroy() && NntzDivine.isAnchored(this)) {
            noteRemovalAttempt();
            return;
        }
        super.remove(reason);
    }

    // -------------------------------------------------------------- melee
    /** Shortest distance between two hitboxes (0 when they touch or overlap). */
    private static double hitboxGap(AABB a, AABB b) {
        double dx = Math.max(0.0, Math.max(a.minX - b.maxX, b.minX - a.maxX));
        double dy = Math.max(0.0, Math.max(a.minY - b.maxY, b.minY - a.maxY));
        double dz = Math.max(0.0, Math.max(a.minZ - b.maxZ, b.minZ - a.maxZ));
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /**
     * Melee attack with a {@link #MELEE_REACH}-block reach: walks up to the target until it is about 2.5 blocks away,
     * then hits it from there once a second. Replaces vanilla MeleeAttackGoal, which only hits at about 1 block.
     */
    private class ReachMeleeGoal extends Goal {
        private final double speed;
        private int cooldown;
        private int repath;

        ReachMeleeGoal(double speed) {
            this.speed = speed;
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            LivingEntity t = getTarget();
            return t != null && t.isAlive();
        }

        @Override
        public boolean canContinueToUse() {
            LivingEntity t = getTarget();
            if (t == null || !t.isAlive()) return false;
            return !(t instanceof Player p && (p.isCreative() || p.isSpectator()));
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public void start() {
            setAggressive(true);
            repath = 0;
        }

        @Override
        public void stop() {
            setAggressive(false);
            getNavigation().stop();
        }

        @Override
        public void tick() {
            LivingEntity t = getTarget();
            if (t == null) return;
            getLookControl().setLookAt(t, 30.0f, 30.0f);
            if (cooldown > 0) cooldown--;
            double gap = hitboxGap(getBoundingBox(), t.getBoundingBox());
            if (gap > MELEE_REACH - 0.5) {
                if (--repath <= 0) {
                    repath = 4 + random.nextInt(7);
                    getNavigation().moveTo(t, speed);
                }
            } else {
                getNavigation().stop();
            }
            if (gap <= MELEE_REACH && cooldown <= 0 && hasLineOfSight(t)) {
                cooldown = 20;
                swing(InteractionHand.MAIN_HAND);
                doHurtTarget(t);
            }
        }
    }

    // ------------------------------------------------------------ ranged
    /** Fires this mob's Bedrock projectile (sun, arrows, magic...) at the target now and then. */
    private class ShootGoal extends Goal {
        ShootGoal() {
            // no flags: shooting never blocks walking / melee
            setFlags(EnumSet.noneOf(Flag.class));
        }

        @Override
        public boolean canUse() {
            LivingEntity t = getTarget();
            return t != null && t.isAlive();
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true; // cooldown counts real ticks
        }

        @Override
        public void tick() {
            LivingEntity t = getTarget();
            if (t == null) return;
            double d2 = distanceToSqr(t);
            if (d2 > 25.0) getLookControl().setLookAt(t, 30.0f, 30.0f);
            if (--shootCooldown > 0) return;
            double r = Math.min(ranged.radius(), 64.0);
            if (d2 > r * r || !hasLineOfSight(t)) {
                shootCooldown = 10;
                return;
            }
            // close enough for a physical attack: let the melee goal handle it
            if (d2 < 9.0) {
                shootCooldown = 10;
                return;
            }
            fire(t);
            shootCooldown = Math.max(5, Mth.floor(20.0f * (ranged.minSec() + random.nextFloat() * Math.max(0.0f, ranged.maxSec() - ranged.minSec()))));
        }
    }

    // ------------------------------------------------------------ Circle of Light (archangels, supreme deity)
    private long lightReadyAt = 0L;

    /** Draws a huge circle of light under the target, then 2.5 seconds later it goes off for 800 damage. */
    private class LightCircleGoal extends Goal {
        private int charge;
        private Vec3 center;

        LightCircleGoal() {
            setFlags(EnumSet.of(Flag.LOOK)); // keeps walking / shooting
        }

        @Override
        public boolean canUse() {
            long now = level().getGameTime();
            if (lightReadyAt == 0L) lightReadyAt = now + 100 + random.nextInt(200);
            if (now < lightReadyAt) return false;
            LivingEntity t = getTarget();
            if (t == null || !t.isAlive()) return false;
            double d2 = distanceToSqr(t);
            return d2 < 40.0 * 40.0 && hasLineOfSight(t);
        }

        @Override
        public boolean canContinueToUse() {
            return charge <= NntzLightCircle.CHARGE_TICKS;
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public void start() {
            charge = 0;
            LivingEntity t = getTarget();
            center = t != null ? t.position() : position();
        }

        @Override
        public void stop() {
            if (charge <= NntzLightCircle.CHARGE_TICKS) lightReadyAt = level().getGameTime() + 200; // interrupted: retry in 10s
            charge = 0;
        }

        @Override
        public void tick() {
            if (!(level() instanceof ServerLevel server)) return;
            LivingEntity t = getTarget();
            if (t != null) getLookControl().setLookAt(t, 30.0f, 30.0f);
            charge++;
            if (charge < NntzLightCircle.CHARGE_TICKS) {
                NntzLightCircle.tick(server, center, charge);
            } else if (charge == NntzLightCircle.CHARGE_TICKS) {
                float damage = (float) (NntzLightCircle.DAMAGE * NntzConfig.mult(def.name(), NntzConfig.Stat.DAMAGE));
                NntzLightCircle.strike(server, NntzEntity.this, center, damage, other -> NntzLightCircle.isTargetOf(NntzEntity.this, other));
                triggerAnim("attack", "attack");
                lightReadyAt = server.getGameTime() + NntzLightCircle.COOLDOWN_SECONDS * 20L;
                charge = NntzLightCircle.CHARGE_TICKS + 1; // done, keeps the 1 minute cooldown
            }
        }
    }

    // ------------------------------------------------------------ Omnius Nebula (Zeldris)
    /** Ticks Zeldris channels the nebula before throwing everything it caught. */
    private static final int NEBULA_CHARGE_TICKS = 75;
    /** Seconds between two nebulas. */
    private static final int NEBULA_COOLDOWN_SECONDS = 40;
    /** His nebula hurts this fraction of the player sword's damage at the same charge. */
    private static final float NEBULA_DAMAGE_SCALE = 0.5f;
    /** While Zeldris channels the nebula he takes this fraction of the damage (10% less). */
    private static final float NEBULA_DAMAGE_TAKEN = 0.9f;
    private boolean channelingNebula = false;
    private long nebulaReadyAt = 0L;

    /** Stands still, pulls every enemy around him in for 3 seconds, then throws them toward his target. */
    private class NebulaGoal extends Goal {
        private int charge;

        NebulaGoal() {
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            long now = level().getGameTime();
            if (nebulaReadyAt == 0L) nebulaReadyAt = now + 60 + random.nextInt(100);
            if (now < nebulaReadyAt) return false;
            LivingEntity t = getTarget();
            if (t == null || !t.isAlive()) return false;
            double d2 = distanceToSqr(t);
            return d2 > 9.0 && d2 < 18.0 * 18.0 && hasLineOfSight(t);
        }

        @Override
        public boolean canContinueToUse() {
            LivingEntity t = getTarget();
            return t != null && t.isAlive() && charge <= NEBULA_CHARGE_TICKS;
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public void start() {
            charge = 0;
            channelingNebula = true;
            getNavigation().stop();
        }

        @Override
        public void stop() {
            channelingNebula = false;
            long now = level().getGameTime();
            // finished: long cooldown (set on release); interrupted: try again soon
            if (charge <= NEBULA_CHARGE_TICKS) nebulaReadyAt = now + 100;
            charge = 0;
        }

        @Override
        public void tick() {
            LivingEntity t = getTarget();
            if (t == null || !(level() instanceof ServerLevel server)) return;
            getLookControl().setLookAt(t, 30.0f, 30.0f);
            getNavigation().stop();
            charge++;
            if (charge < NEBULA_CHARGE_TICKS) {
                NntzNebula.tick(server, NntzEntity.this, charge);
            } else if (charge == NEBULA_CHARGE_TICKS) {
                Vec3 dir = new Vec3(t.getX(), t.getY() + t.getBbHeight() * 0.5, t.getZ())
                        .subtract(getX(), getY() + getBbHeight() * 0.5, getZ());
                dir = dir.lengthSqr() < 1.0e-4 ? getLookAngle() : dir.normalize();
                NntzNebula.release(server, NntzEntity.this, charge, dir, NEBULA_DAMAGE_SCALE);
                triggerAnim("attack", "attack");
                nebulaReadyAt = server.getGameTime() + NEBULA_COOLDOWN_SECONDS * 20L;
                charge = NEBULA_CHARGE_TICKS + 1; // done: canContinueToUse turns false, stop() keeps the long cooldown
            }
        }
    }

    private void fire(LivingEntity target) {
        lastActionTick = tickCount;
        NntzCombat.Proj p = NntzCombat.PROJECTILES.get(ranged.projectile());
        if (p != null && activeBoost != null) {
            p = new NntzCombat.Proj(p.visual(), p.damage() * activeBoost.projectileMult(), p.speed(), p.gravity(), p.explosion(), p.fire());
        }
        if (p != null) {
            p = new NntzCombat.Proj(p.visual(), (float) (p.damage() * rankDamageMult() * NntzConfig.mult(def.name(), NntzConfig.Stat.DAMAGE)), p.speed(), p.gravity(), p.explosion(), p.fire());
        }
        var type = p == null ? null : NntzMod.effectType(p.visual());
        if (type == null) return;
        NntzEffectEntity shot = type.create(level());
        if (shot == null) return;
        Vec3 from = new Vec3(getX(), getY() + getBbHeight() * 0.7, getZ());
        Vec3 aim = new Vec3(target.getX(), target.getY() + target.getBbHeight() * 0.5, target.getZ()).subtract(from);
        if (aim.lengthSqr() < 1.0e-4) return;
        aim = aim.normalize();
        Vec3 start = from.add(aim.scale(getBbWidth() * 0.5 + 0.6));
        shot.setPos(start.x, start.y, start.z);
        shot.launch(this, aim.scale(Math.max(0.4, p.speed() * 1.2)), p);
        level().addFreshEntity(shot);
        triggerAnim("attack", "attack");
        playSound(SoundEvents.BLAZE_SHOOT, 1.0f, 1.0f);
    }

    // ------------------------------------------------------------- flight
    /** True while this entity is currently airborne by choice. */
    public boolean isFlyingNow() {
        return flying;
    }

    @Override
    public boolean causeFallDamage(float fallDistance, float multiplier, DamageSource source) {
        return !canFly && super.causeFallDamage(fallDistance, multiplier, source);
    }

    private void takeOff() {
        getNavigation().stop();
        flying = true;
        flightTicks = 0;
        // Mob ticks its 'navigation' and 'moveControl' fields directly, so swap those
        this.navigation = airNav;
        this.moveControl = airMove;
        setNoGravity(true);
        setDeltaMovement(getDeltaMovement().add(0, 0.3, 0));
    }

    private void land() {
        getNavigation().stop();
        flying = false;
        this.navigation = groundNav;
        this.moveControl = groundMove;
        setNoGravity(false);
    }

    @Override
    protected void customServerAiStep() {
        super.customServerAiStep();
        if (lifespan > 0 && --lifespan == 0) {
            removeInternally();
            return;
        }
        if (guardianAngel && tickCount > 5 && tickCount % 20 == 0) NntzGuardianAngel.validate(this);
        if (isRemoved()) return;
        if (NntzDivine.isAnchored(this)) NntzGuardian.track(this);
        if (tickCount % 2 == 0) NntzDivine.onTarget(this, getTarget());
        if (tickCount % 10 == 0) NntzThreat.scan(this);
        if (power != null && tickCount % 20 == 0) {
            updateDayPower();
            if (isRemoved()) return; // turned into another form
        }
        blinkTick();
        // Built-in regeneration (not a potion effect, so milk / effect clearing can't remove it).
        // Every REGEN_INTERVAL ticks the mob heals a % of its max health that grows with its regen level (see NntzRegen).
        if (regenLevel >= 0 && isAlive() && getHealth() < getMaxHealth() && tickCount % NntzRegen.INTERVAL == 0) {
            heal((float) (getMaxHealth() * NntzRegen.fractionPerPulse(def, regenLevel) * NntzRegen.rankMultiplier(NntzConfig.rank(def)) * NntzConfig.mult(def.name(), NntzConfig.Stat.REGEN)));
        }
        if (!canFly) return;
        if (!flying) {
            if (isNoGravity()) setNoGravity(false); // e.g. reloaded from a save while flying
            fallDistance = 0;
            if (!isInWaterOrBubble() && tickCount > 40) {
                var target = getTarget();
                boolean targetAbove = target != null && target.getY() > getY() + 2.5;
                boolean targetFar = target != null && distanceToSqr(target) > 14 * 14;
                if (targetAbove || targetFar ? random.nextInt(40) == 0 : random.nextInt(600) == 0) {
                    takeOff();
                }
            }
        } else {
            flightTicks++;
            fallDistance = 0;
            if (isInWaterOrBubble()) {
                land();
                return;
            }
            boolean fighting = getTarget() != null && getTarget().isAlive();
            if (!fighting && flightTicks > 160 && random.nextInt(300) == 0) {
                land();
            } else if (fighting && flightTicks > 400 && getTarget().getY() <= getY() + 1 && distanceToSqr(getTarget()) < 4 * 4
                    && random.nextInt(200) == 0) {
                land(); // drop down to fight on the ground now and then
            }
        }
    }

    /** Day / night power: multipliers for melee, projectiles and damage taken, an orange Strength glow by day (visual only), and form swaps. */
    private void updateDayPower() {
        boolean day = level().isDay();
        String form = day ? power.dayForm() : power.nightForm();
        if (form != null) {
            transformInto(form);
            return;
        }
        NntzDayPower.Boost want = day ? power.day() : power.night();
        if (want != activeBoost) {
            activeBoost = want;
            var attack = getAttribute(Attributes.ATTACK_DAMAGE);
            if (attack != null) {
                UUID modId = modifierUuid(DAY_POWER_ID);
                attack.removeModifier(modId);
                if (want != null && want.attackMult() != 1.0) {
                    attack.addTransientModifier(new AttributeModifier(modId, DAY_POWER_ID.toString(), want.attackMult() - 1.0,
                            AttributeModifier.Operation.MULTIPLY_TOTAL));
                }
            }
        }
    }

    /**
     * Replaces this mob by another form (Escanor <-> Escanor-noite) with the same saved data: position, name, effects,
     * current health, max health and damage scaling carry over, so the swap never heals or hurts it.
     */
    private void transformInto(String name) {
        EntityType<NntzEntity> type = NntzMod.mobType(name);
        if (type == null || !(level() instanceof ServerLevel server)) return;
        NntzEntity next = type.create(server);
        if (next == null) return;
        CompoundTag tag = new CompoundTag();
        saveWithoutId(tag);
        tag.remove("attributes"); // the new form keeps its own attack / speed; health is copied below
        next.load(tag);
        next.inheritHealth(getMaxHealth(), getHealth(), hurtScale);
        removeInternally();
        server.addFreshEntity(next);
    }

    private void inheritHealth(double maxHealth, float health, float scale) {
        var max = getAttribute(Attributes.MAX_HEALTH);
        if (max != null) max.setBaseValue(maxHealth);
        this.hurtScale = scale;
        this.hurtScaleInherited = true;
        damageWindow++;
        try {
            setHealth(health);
        } finally {
            damageWindow--;
        }
    }

    /** Picks random hover points a few blocks above the ground while flying. */
    private class FlyWanderGoal extends Goal {
        FlyWanderGoal() {
            setFlags(EnumSet.of(Flag.MOVE));
        }

        @Override
        public boolean canUse() {
            return flying && getTarget() == null && getNavigation().isDone() && random.nextInt(8) == 0;
        }

        @Override
        public boolean canContinueToUse() {
            return flying && getTarget() == null && !getNavigation().isDone();
        }

        @Override
        public void start() {
            for (int i = 0; i < 8; i++) {
                double x = getX() + (random.nextDouble() * 2 - 1) * 8;
                double z = getZ() + (random.nextDouble() * 2 - 1) * 8;
                int ground = level().getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, Mth.floor(x), Mth.floor(z));
                double y = Mth.clamp(ground + 2 + random.nextInt(4), getY() - 3, getY() + 4);
                BlockPos pos = BlockPos.containing(x, y, z);
                if (level().getBlockState(pos).isAir() && level().getBlockState(pos.above()).isAir()) {
                    getNavigation().moveTo(x, y, z, 1.0);
                    return;
                }
            }
        }
    }

    // ----------------------------------------------------------- GeckoLib
    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        RawAnimation idle = RawAnimation.begin().thenLoop("animation." + def.geo() + ".idle");
        RawAnimation walk = RawAnimation.begin().thenLoop("animation." + def.geo() + ".walk");
        RawAnimation attack = RawAnimation.begin().thenPlay("animation." + def.geo() + ".attack");

        controllers.add(new AnimationController<NntzEntity>(this, "move", 4,
                (AnimationState<NntzEntity> state) -> state.setAndContinue(state.isMoving() ? walk : idle)));
        controllers.add(new AnimationController<NntzEntity>(this, "attack", 0,
                (AnimationState<NntzEntity> state) -> PlayState.STOP).triggerableAnim("attack", attack));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }
}

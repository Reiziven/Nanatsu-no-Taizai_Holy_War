package com.nanatsu.nntz;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.item.BoneMealItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * "Wind Manipulation" (Sariel / the Tornado transformation): a utility ability, held with Alt + left click. A steady current of
 * wind blows from you in the direction you look (a cone of {@link #RANGE} blocks) and, while it blows:
 * <ul>
 *   <li>you glide: in the air you fall slowly (no fall damage) and the wind carries you a little forward;</li>
 *   <li>fires in the current are blown out, and burning creatures stop burning;</li>
 *   <li>wind grip: everything in the current (items, experience, foreign arrows, creatures below {@link NntzRank#GREATER}
 *       rank, up to {@link #MAX_GRIPPED}) is wrapped in wind and held in the air at the point you aim at, so you can stop it,
 *       move it by aiming, pull it to you with sneak, push it away with sprint, or fling it by letting go. No damage;</li>
 *   <li>updraft: look up to climb (up to {@link #MAX_LIFT} blocks above the ground you last stood on); sneak hovers when
 *       nothing is gripped (with something gripped, sneak pulls it instead);</li>
 *   <li>boats in the current are sailed along it;</li>
 *   <li>lingering gas clouds (poison, dragon breath, ...) are dispersed;</li>
 *   <li>the current sweeps away cobwebs and snow layers, dries wet sponges, and carries pollen: crops in it grow, and seeds on the wind sometimes act like bone meal on grass blocks (grass and flowers sprout around).</li>
 * </ul>
 * The big combat tornado is a separate ability. It lasts as long as the buttons are held, at most {@link #MAX_HOLD_TICKS},
 * then goes on cooldown.
 */
@EventBusSubscriber(modid = NntzMod.MODID)
public final class NntzWindControl {
    private NntzWindControl() {}

    /** Longest time the wind can be held (15s). */
    public static final int MAX_HOLD_TICKS = 15 * 20;
    /** Seconds of cooldown (shared with the swords, like every form ability) after the wind is let go. */
    public static final int COOLDOWN_SECONDS = 6;
    /** Length of the current (blocks). */
    public static final double RANGE = 12.0;
    /** Width of the current: cosine of its half angle (0.82 is about 35 degrees). */
    private static final double CONE_COS = 0.82;
    /** Most things the wind can hold at once. */
    public static final int MAX_GRIPPED = 16;
    /** Closest a gripped thing can be pulled to you (blocks). */
    private static final double MIN_GRIP_DIST = 2.0;
    /** How fast the pull / push moves the held distance (blocks per tick). */
    private static final double GRIP_STEP = 0.35;
    /** How hard a gripped thing is steered towards its target point, and its top speed (blocks per tick). */
    private static final double GRIP_GAIN = 0.35;
    private static final double GRIP_MAX_SPEED = 0.9;
    /** What each caster is holding: entity uuid -> distance in front of the caster it is held at. */
    private static final Map<UUID, Map<UUID, Double>> GRIPS = new HashMap<>();
    private static final int MAX_AFFECTED = 40;
    /** Highest the updraft carries you above the ground you last stood on. */
    public static final double MAX_LIFT = 20.0;
    /** Chance (per sampled crop) that the pollen makes a crop grow. */
    private static final float POLLEN_CHANCE = 0.2f;
    /** Chance (per sampled grass block with free air above) that the wind works like bone meal on it (grass, tall grass and flowers sprout around). */
    private static final float SEED_CHANCE = 0.05f;

    private static final Set<String> MOBS = Set.of("sariel", "sariel_end");
    private static final String START_KEY = "nntz_wind_control_start";
    private static final String GROUND_Y_KEY = "nntz_wind_control_ground_y";

    private static final DustParticleOptions MINT = new DustParticleOptions(new Vector3f(0.6f, 1.0f, 0.85f), 1.0f);
    private static final DustParticleOptions WHITE = new DustParticleOptions(new Vector3f(0.95f, 1.0f, 1.0f), 0.9f);

    /** True when a form copying the mob with this definition name gets the ability. */
    public static boolean hasControl(String mobName) {
        return MOBS.contains(mobName);
    }

    public static boolean active(Player player) {
        return player.getPersistentData().getLong(START_KEY) > 0L;
    }

    /** Alt + left click pressed (server side). */
    public static void start(ServerPlayer player) {
        if (active(player)) return;
        player.getPersistentData().putLong(START_KEY, player.level().getGameTime() + 1L);
        player.getPersistentData().putDouble(GROUND_Y_KEY, player.getY());
        GRIPS.remove(player.getUUID());
        player.level().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.ENDER_DRAGON_FLAP, SoundSource.PLAYERS, 1.0f, 0.8f);
    }

    /** Buttons let go, ability changed, form removed, held too long...: the wind dies down and the cooldown starts. */
    public static void stop(ServerPlayer player) {
        if (!active(player)) return;
        player.getPersistentData().putLong(START_KEY, 0L);
        GRIPS.remove(player.getUUID()); // everything is let go with the momentum it has
        NntzFormAbilities.applyCooldown(player, NntzFormAbilities.Ability.WIND_MANIPULATION, COOLDOWN_SECONDS * 20);
    }

    private static boolean movable(ServerPlayer caster, LivingEntity e) {
        if (e == caster || !e.isAlive() || e instanceof ArmorStand) return false;
        if (e instanceof Player p && (p.isCreative() || p.isSpectator())) return false;
        if (e instanceof NntzEntity n && n.isSummonedBy(caster)) return false;
        return !NntzDivine.rankOf(e).atLeast(NntzRank.GREATER); // greater rank and above cannot be moved
    }

    @SubscribeEvent
    public static void onTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (event.player instanceof ServerPlayer p) tick(p);
    }

    private static void tick(ServerPlayer p) {
        if (!active(p)) return;
        NntzFormDefs.Form form = NntzForms.current(p);
        NntzEntityDef mob = form == null ? null : NntzRegen.matchedMob(form);
        long held = p.level().getGameTime() - p.getPersistentData().getLong(START_KEY);
        if (!p.isAlive() || mob == null || !hasControl(mob.name()) || held > MAX_HOLD_TICKS || !(p.level() instanceof ServerLevel level)) {
            stop(p);
            return;
        }
        Vec3 look = p.getLookAngle().normalize();
        Vec3 origin = p.getEyePosition().add(look.scale(0.6)).add(0, -0.3, 0);
        glide(p, look);
        lift(p, look);
        affect(level, p, origin, look);
        if (level.getGameTime() % 4 == 0) extinguish(level, p, origin, look);
        if (level.getGameTime() % 5 == 0) sweep(level, p, origin, look);
        draw(level, p, origin, look, level.getGameTime());
        if (level.getGameTime() % 10 == 0) level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.ENDER_DRAGON_FLAP, SoundSource.PLAYERS, 0.5f, 0.7f);
    }

    /** In the air the wind holds you up: slow fall (so no fall damage) and a push forward. */
    private static void glide(ServerPlayer p, Vec3 look) {
        if (p.onGround() || p.isInWater() || p.isInLava() || p.getAbilities().flying) return;
        p.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 5, 0, false, false, false));
        p.fallDistance = 0.0f;
        Vec3 v = p.getDeltaMovement();
        Vec3 forward = new Vec3(look.x, 0, look.z);
        if (forward.lengthSqr() > 1.0e-4 && Math.sqrt(v.x * v.x + v.z * v.z) < 0.9) {
            Vec3 add = forward.normalize().scale(0.035);
            p.setDeltaMovement(v.x + add.x, v.y, v.z + add.z);
            p.hurtMarked = true; // sends the new velocity to the client
        }
    }

    /** Updraft: look up to climb, sneak in the air to hover. The climb is capped above the ground you last stood on. */
    private static void lift(ServerPlayer p, Vec3 look) {
        if (p.isInWater() || p.isInLava() || p.getAbilities().flying || p.isPassenger()) return;
        if (p.onGround()) {
            p.getPersistentData().putDouble(GROUND_Y_KEY, p.getY());
        }
        Vec3 v = p.getDeltaMovement();
        if (p.isShiftKeyDown() && !p.onGround() && !hasGrips(p)) { // hover: the wind holds you in place
            p.setDeltaMovement(v.x * 0.8, Math.abs(v.y) < 0.05 ? 0.0 : v.y * 0.5, v.z * 0.8);
            p.fallDistance = 0.0f;
            p.hurtMarked = true;
            return;
        }
        double limit = p.getPersistentData().getDouble(GROUND_Y_KEY) + MAX_LIFT;
        if (look.y > 0.35 && p.getY() < limit) {
            p.setDeltaMovement(v.x, Math.min(0.42, Math.max(v.y, 0.0) + 0.07 + 0.08 * look.y), v.z);
            p.fallDistance = 0.0f;
            p.hurtMarked = true;
        }
    }

    private static boolean inCone(Vec3 origin, Vec3 look, Vec3 point) {
        Vec3 to = point.subtract(origin);
        double d = to.length();
        return d > 0.5 && d <= RANGE && to.scale(1.0 / d).dot(look) >= CONE_COS;
    }

    /** True when the wind can take hold of this entity (items, experience, foreign arrows, creatures below Greater rank). */
    private static boolean grippable(ServerPlayer caster, Entity e) {
        if (e == caster || !e.isAlive()) return false;
        if (e instanceof ItemEntity || e instanceof ExperienceOrb) return true;
        if (e instanceof AbstractArrow arrow) return arrow.getOwner() != caster && arrow.getDeltaMovement().lengthSqr() > 0.01;
        return e instanceof LivingEntity le && movable(caster, le);
    }

    private static Vec3 center(Entity e) {
        return e.position().add(0, e.getBbHeight() * 0.5, 0);
    }

    private static boolean hasGrips(ServerPlayer p) {
        Map<UUID, Double> g = GRIPS.get(p.getUUID());
        return g != null && !g.isEmpty();
    }

    /**
     * The wind takes hold of whatever enters the current (up to {@link #MAX_GRIPPED} things) and wraps it in air: it stops dead,
     * hangs in the air and is carried to the point you are aiming at, at the distance it was caught. So aim moves it, aiming
     * still holds it, <b>sneak</b> pulls everything gripped towards you and <b>sprint</b> pushes it away. Letting go of the
     * buttons releases everything with the momentum it had, so a quick flick of the aim flings it. No damage.
     */
    private static void affect(ServerLevel level, ServerPlayer caster, Vec3 origin, Vec3 look) {
        Map<UUID, Double> grips = GRIPS.computeIfAbsent(caster.getUUID(), k -> new LinkedHashMap<>());
        boolean pull = caster.isShiftKeyDown();
        boolean repel = caster.isSprinting() && !pull;
        AABB box = new AABB(origin, origin.add(look.scale(RANGE))).inflate(RANGE * 0.55);
        int n = 0;
        for (Entity e : level.getEntities(caster, box)) { // catch what enters the current
            if (n >= MAX_AFFECTED) break;
            Vec3 pos = center(e);
            if (!inCone(origin, look, pos)) continue;
            if (e instanceof Boat boat) { // sailing
                Vec3 v = boat.getDeltaMovement();
                if (Math.sqrt(v.x * v.x + v.z * v.z) < 0.5) {
                    boat.setDeltaMovement(v.x + look.x * 0.05, v.y, v.z + look.z * 0.05);
                    boat.hurtMarked = true;
                }
                n++;
            } else if (e instanceof AreaEffectCloud cloud) { // lingering gas is dispersed
                cloud.setRadius(cloud.getRadius() - 0.08f);
                if (cloud.getRadius() < 0.5f) cloud.discard();
                n++;
            } else if (grips.size() < MAX_GRIPPED && !grips.containsKey(e.getUUID()) && grippable(caster, e)) {
                grips.put(e.getUUID(), Math.max(MIN_GRIP_DIST, pos.distanceTo(origin)));
                level.sendParticles(ParticleTypes.CLOUD, pos.x, pos.y, pos.z, 8, 0.3, 0.3, 0.3, 0.05);
                n++;
            }
        }
        long t = level.getGameTime();
        Iterator<Map.Entry<UUID, Double>> it = grips.entrySet().iterator();
        while (it.hasNext()) { // hold everything that is gripped
            Map.Entry<UUID, Double> en = it.next();
            Entity e = level.getEntity(en.getKey());
            if (e == null || !e.isAlive() || e.distanceToSqr(caster) > 40.0 * 40.0
                    || (e instanceof LivingEntity le && !movable(caster, le))) { // gone, too far, or no longer movable
                it.remove();
                continue;
            }
            double d = en.getValue();
            if (pull) d = Math.max(MIN_GRIP_DIST, d - GRIP_STEP);
            else if (repel) d = Math.min(RANGE, d + GRIP_STEP);
            en.setValue(d);
            Vec3 v = origin.add(look.scale(d)).subtract(center(e)).scale(GRIP_GAIN);
            if (v.lengthSqr() > GRIP_MAX_SPEED * GRIP_MAX_SPEED) v = v.normalize().scale(GRIP_MAX_SPEED);
            e.setDeltaMovement(v);
            e.hurtMarked = true; // sends the new velocity to players
            e.fallDistance = 0.0f;
            e.clearFire();
            if (t % 2 == 0) { // a ring of wind around the gripped thing
                double r = Math.max(0.5, e.getBbWidth() * 0.7);
                Vec3 c = center(e);
                double a = t * 0.5;
                for (int k = 0; k < 4; k++) {
                    double aa = a + k * Math.PI * 0.5;
                    level.sendParticles(k % 2 == 0 ? WHITE : MINT, c.x + Math.cos(aa) * r, c.y + Math.sin(t * 0.3 + k) * e.getBbHeight() * 0.4, c.z + Math.sin(aa) * r, 1, 0, 0, 0, 0);
                }
            }
            if (t % 3 == 0) { // a thin thread of wind between you and it
                Vec3 c = center(e);
                for (int k = 1; k <= 4; k++) {
                    Vec3 p = origin.add(c.subtract(origin).scale(k / 5.0));
                    level.sendParticles(ParticleTypes.CLOUD, p.x, p.y, p.z, 0, 0, 0, 0, 0);
                }
            }
        }
    }

    /** Blows out the fires in the current. */
    private static void extinguish(ServerLevel level, ServerPlayer caster, Vec3 origin, Vec3 look) {
        Vec3 right = new Vec3(-look.z, 0, look.x);
        if (right.lengthSqr() < 1.0e-4) right = new Vec3(1, 0, 0);
        right = right.normalize();
        Vec3 up = right.cross(look).normalize();
        for (int i = 0; i < 14; i++) {
            double d = 1.0 + level.random.nextDouble() * (RANGE - 1.0);
            double r = d * 0.5 * Math.sqrt(level.random.nextDouble());
            double a = level.random.nextDouble() * Math.PI * 2.0;
            Vec3 point = origin.add(look.scale(d)).add(right.scale(Math.cos(a) * r)).add(up.scale(Math.sin(a) * r));
            BlockPos pos = BlockPos.containing(point);
            var state = level.getBlockState(pos);
            if ((state.is(Blocks.FIRE) || state.is(Blocks.SOUL_FIRE)) && level.mayInteract(caster, pos)) {
                level.removeBlock(pos, false);
                level.sendParticles(ParticleTypes.CLOUD, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, 6, 0.2, 0.2, 0.2, 0.05);
                level.playSound(null, pos, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.6f, 1.2f);
            }
        }
    }

    /** The current sweeps away cobwebs and snow layers, dries wet sponges and pollinates crops. */
    private static void sweep(ServerLevel level, ServerPlayer caster, Vec3 origin, Vec3 look) {
        Vec3 right = new Vec3(-look.z, 0, look.x);
        if (right.lengthSqr() < 1.0e-4) right = new Vec3(1, 0, 0);
        right = right.normalize();
        Vec3 up = right.cross(look).normalize();
        for (int i = 0; i < 24; i++) {
            double d = 1.0 + level.random.nextDouble() * (RANGE - 1.0);
            double r = d * 0.5 * Math.sqrt(level.random.nextDouble());
            double a = level.random.nextDouble() * Math.PI * 2.0;
            Vec3 point = origin.add(look.scale(d)).add(right.scale(Math.cos(a) * r)).add(up.scale(Math.sin(a) * r));
            BlockPos pos = BlockPos.containing(point);
            var state = level.getBlockState(pos);
            if (state.isAir() || !level.mayInteract(caster, pos)) continue;
            if (state.is(Blocks.COBWEB) || state.is(Blocks.SNOW)) {
                level.removeBlock(pos, false);
                level.sendParticles(ParticleTypes.CLOUD, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, 5, 0.25, 0.25, 0.25, 0.05);
            } else if (state.is(Blocks.WET_SPONGE)) {
                level.setBlock(pos, Blocks.SPONGE.defaultBlockState(), 3);
                level.sendParticles(ParticleTypes.CLOUD, pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5, 6, 0.3, 0.2, 0.3, 0.03);
            } else if (state.is(Blocks.GRASS_BLOCK)) { // seeds carried by the wind: a small chance of a bone meal effect on grass
                if (level.random.nextFloat() < SEED_CHANCE && level.getBlockState(pos.above()).isAir()
                        && BoneMealItem.growCrop(new ItemStack(Items.BONE_MEAL), level, pos)) {
                    level.sendParticles(ParticleTypes.HAPPY_VILLAGER, pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5, 8, 0.5, 0.2, 0.5, 0.0);
                }
            } else if (state.getBlock() instanceof CropBlock crop && !crop.isMaxAge(state) && level.random.nextFloat() < POLLEN_CHANCE) {
                crop.growCrops(level, pos, state);
                level.sendParticles(ParticleTypes.HAPPY_VILLAGER, pos.getX() + 0.5, pos.getY() + 0.6, pos.getZ() + 0.5, 4, 0.25, 0.2, 0.25, 0.0);
            }
        }
    }

    /** Streaks of wind flowing out of you along the current, plus puffs of cloud carried by it. */
    private static void draw(ServerLevel level, ServerPlayer caster, Vec3 origin, Vec3 look, long t) {
        Vec3 right = new Vec3(-look.z, 0, look.x);
        if (right.lengthSqr() < 1.0e-4) right = new Vec3(1, 0, 0);
        right = right.normalize();
        Vec3 up = right.cross(look).normalize();
        for (int i = 0; i < 12; i++) { // streaks that slide forward, each one on its own line inside the cone
            double d = (t * 0.9 + i * 1.7) % RANGE;
            double a = i * 2.399963229728653;
            double r = d * 0.42 * (0.35 + 0.65 * ((i * 37) % 10) / 10.0);
            Vec3 p = origin.add(look.scale(d)).add(right.scale(Math.cos(a) * r)).add(up.scale(Math.sin(a) * r));
            level.sendParticles(i % 2 == 0 ? WHITE : MINT, p.x, p.y, p.z, 1, 0, 0, 0, 0);
        }
        for (int i = 0; i < 5; i++) { // cloud carried by the wind
            double d = 1.0 + level.random.nextDouble() * (RANGE - 1.0);
            double r = d * 0.4 * Math.sqrt(level.random.nextDouble());
            double a = level.random.nextDouble() * Math.PI * 2.0;
            Vec3 p = origin.add(look.scale(d)).add(right.scale(Math.cos(a) * r)).add(up.scale(Math.sin(a) * r));
            level.sendParticles(ParticleTypes.CLOUD, p.x, p.y, p.z, 0, look.x, look.y, look.z, 0.5);
        }
        if (!caster.onGround()) level.sendParticles(ParticleTypes.CLOUD, caster.getX(), caster.getY() + 0.1, caster.getZ(), 2, 0.3, 0.05, 0.3, 0.02);
    }
}

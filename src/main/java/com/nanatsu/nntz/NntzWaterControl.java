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
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.FarmBlock;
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
import java.util.UUID;

/**
 * "Water Manipulation" (Oceano form only): a utility ability, held with Alt + left click. A jet of water flows from you in the
 * direction you look (a cone of {@link #RANGE} blocks) and, while it flows:
 * <ul>
 *   <li>you breathe and swim like a fish (water breathing, dolphin's grace) and a cushion of water breaks every fall;</li>
 *   <li>fires in the current are put out and burning creatures stop burning;</li>
 *   <li>water grip: items, experience, foreign arrows and creatures below {@link NntzRank#GREATER} rank (up to
 *       {@link #MAX_GRIPPED}) are wrapped in a bubble of water and held where you aim: aim to move them, sneak to pull them
 *       to you, sprint to push them away, let go to fling them. No damage;</li>
 *   <li>boats in the current are carried along it; farmland in it is watered; crops in it grow; dry sponges soak up water.</li>
 * </ul>
 * It lasts as long as the buttons are held, at most {@link #MAX_HOLD_TICKS}, then goes on cooldown.
 */
@EventBusSubscriber(modid = NntzMod.MODID)
public final class NntzWaterControl {
    private NntzWaterControl() {}

    public static final int MAX_HOLD_TICKS = 15 * 20;
    public static final int COOLDOWN_SECONDS = 6;
    public static final double RANGE = 12.0;
    private static final double CONE_COS = 0.82;
    public static final int MAX_GRIPPED = 16;
    private static final double MIN_GRIP_DIST = 2.0;
    private static final double GRIP_STEP = 0.35;
    private static final double GRIP_GAIN = 0.35;
    private static final double GRIP_MAX_SPEED = 0.9;
    private static final int MAX_AFFECTED = 40;
    private static final float GROW_CHANCE = 0.15f;
    private static final Map<UUID, Map<UUID, Double>> GRIPS = new HashMap<>();

    private static final String FORM_ID = "oceano";
    private static final String START_KEY = "nntz_water_control_start";

    private static final DustParticleOptions BLUE = new DustParticleOptions(new Vector3f(0.25f, 0.6f, 1.0f), 1.0f);
    private static final DustParticleOptions AQUA = new DustParticleOptions(new Vector3f(0.4f, 0.95f, 0.9f), 0.9f);

    /** True only for the Oceano form (not the Tarmiel mob, not any other form). */
    public static boolean hasControl(NntzFormDefs.Form form) {
        return form != null && FORM_ID.equals(form.id());
    }

    public static boolean active(Player player) {
        return player.getPersistentData().getLong(START_KEY) > 0L;
    }

    /** Alt + left click pressed (server side). */
    public static void start(ServerPlayer player) {
        if (active(player)) return;
        player.getPersistentData().putLong(START_KEY, player.level().getGameTime() + 1L);
        GRIPS.remove(player.getUUID());
        player.level().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.PLAYER_SPLASH_HIGH_SPEED, SoundSource.PLAYERS, 1.0f, 0.8f);
    }

    /** Buttons let go, ability changed, form removed, held too long...: the water falls away and the cooldown starts. */
    public static void stop(ServerPlayer player) {
        if (!active(player)) return;
        player.getPersistentData().putLong(START_KEY, 0L);
        GRIPS.remove(player.getUUID());
        NntzFormAbilities.applyCooldown(player, NntzFormAbilities.Ability.WATER_MANIPULATION, COOLDOWN_SECONDS * 20);
    }

    private static boolean movable(ServerPlayer caster, LivingEntity e) {
        if (e == caster || !e.isAlive() || e instanceof ArmorStand) return false;
        if (e instanceof Player p && (p.isCreative() || p.isSpectator())) return false;
        if (e instanceof NntzEntity n && n.isSummonedBy(caster)) return false;
        return !NntzDivine.rankOf(e).atLeast(NntzRank.GREATER);
    }

    @SubscribeEvent
    public static void onTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (event.player instanceof ServerPlayer p) tick(p);
    }

    private static void tick(ServerPlayer p) {
        if (!active(p)) return;
        long held = p.level().getGameTime() - p.getPersistentData().getLong(START_KEY);
        if (!p.isAlive() || !hasControl(NntzForms.current(p)) || held > MAX_HOLD_TICKS || !(p.level() instanceof ServerLevel level)) {
            stop(p);
            return;
        }
        Vec3 look = p.getLookAngle().normalize();
        Vec3 origin = p.getEyePosition().add(look.scale(0.6)).add(0, -0.3, 0);
        p.addEffect(new MobEffectInstance(MobEffects.WATER_BREATHING, 40, 0, false, false, false));
        p.addEffect(new MobEffectInstance(MobEffects.DOLPHINS_GRACE, 40, 0, false, false, false));
        if (!p.onGround() && !p.isInWater() && !p.getAbilities().flying) { // water cushion: no fall damage
            p.fallDistance = 0.0f;
        }
        affect(level, p, origin, look);
        long t = level.getGameTime();
        if (t % 4 == 0) extinguish(level, p, origin, look);
        if (t % 5 == 0) soak(level, p, origin, look);
        draw(level, p, origin, look, t);
        if (t % 10 == 0) level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.BUBBLE_COLUMN_WHIRLPOOL_AMBIENT, SoundSource.PLAYERS, 0.6f, 1.0f);
    }

    private static boolean inCone(Vec3 origin, Vec3 look, Vec3 point) {
        Vec3 to = point.subtract(origin);
        double d = to.length();
        return d > 0.5 && d <= RANGE && to.scale(1.0 / d).dot(look) >= CONE_COS;
    }

    private static boolean grippable(ServerPlayer caster, Entity e) {
        if (e == caster || !e.isAlive()) return false;
        if (e instanceof ItemEntity || e instanceof ExperienceOrb) return true;
        if (e instanceof AbstractArrow arrow) return arrow.getOwner() != caster && arrow.getDeltaMovement().lengthSqr() > 0.01;
        return e instanceof LivingEntity le && movable(caster, le);
    }

    private static Vec3 center(Entity e) {
        return e.position().add(0, e.getBbHeight() * 0.5, 0);
    }

    private static void affect(ServerLevel level, ServerPlayer caster, Vec3 origin, Vec3 look) {
        Map<UUID, Double> grips = GRIPS.computeIfAbsent(caster.getUUID(), k -> new LinkedHashMap<>());
        boolean pull = caster.isShiftKeyDown();
        boolean repel = caster.isSprinting() && !pull;
        AABB box = new AABB(origin, origin.add(look.scale(RANGE))).inflate(RANGE * 0.55);
        int n = 0;
        for (Entity e : level.getEntities(caster, box)) {
            if (n >= MAX_AFFECTED) break;
            Vec3 pos = center(e);
            if (!inCone(origin, look, pos)) continue;
            if (e instanceof Boat boat) {
                Vec3 v = boat.getDeltaMovement();
                if (Math.sqrt(v.x * v.x + v.z * v.z) < 0.5) {
                    boat.setDeltaMovement(v.x + look.x * 0.05, v.y, v.z + look.z * 0.05);
                    boat.hurtMarked = true;
                }
                n++;
            } else if (grips.size() < MAX_GRIPPED && !grips.containsKey(e.getUUID()) && grippable(caster, e)) {
                grips.put(e.getUUID(), Math.max(MIN_GRIP_DIST, pos.distanceTo(origin)));
                level.sendParticles(ParticleTypes.SPLASH, pos.x, pos.y, pos.z, 12, 0.3, 0.3, 0.3, 0.1);
                n++;
            }
        }
        long t = level.getGameTime();
        Iterator<Map.Entry<UUID, Double>> it = grips.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, Double> en = it.next();
            Entity e = level.getEntity(en.getKey());
            if (e == null || !e.isAlive() || e.distanceToSqr(caster) > 40.0 * 40.0
                    || (e instanceof LivingEntity le && !movable(caster, le))) {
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
            e.hurtMarked = true;
            e.fallDistance = 0.0f;
            e.clearFire();
            if (t % 2 == 0) { // a bubble of water around the gripped thing
                double r = Math.max(0.6, e.getBbWidth() * 0.8);
                Vec3 c = center(e);
                double a = t * 0.5;
                for (int k = 0; k < 6; k++) {
                    double aa = a + k * Math.PI / 3.0;
                    level.sendParticles(k % 2 == 0 ? BLUE : AQUA, c.x + Math.cos(aa) * r, c.y + Math.sin(t * 0.3 + k) * e.getBbHeight() * 0.45, c.z + Math.sin(aa) * r, 1, 0, 0, 0, 0);
                }
                level.sendParticles(ParticleTypes.BUBBLE, c.x, c.y, c.z, 2, r * 0.4, e.getBbHeight() * 0.3, r * 0.4, 0.0);
            }
            if (t % 3 == 0) { // a thin stream of water between you and it
                Vec3 c = center(e);
                for (int k = 1; k <= 4; k++) {
                    Vec3 p = origin.add(c.subtract(origin).scale(k / 5.0));
                    level.sendParticles(ParticleTypes.SPLASH, p.x, p.y, p.z, 0, 0, 0, 0, 0);
                }
            }
        }
    }

    private static Vec3 randomPoint(ServerLevel level, Vec3 origin, Vec3 look) {
        Vec3 right = new Vec3(-look.z, 0, look.x);
        if (right.lengthSqr() < 1.0e-4) right = new Vec3(1, 0, 0);
        right = right.normalize();
        Vec3 up = right.cross(look).normalize();
        double d = 1.0 + level.random.nextDouble() * (RANGE - 1.0);
        double r = d * 0.5 * Math.sqrt(level.random.nextDouble());
        double a = level.random.nextDouble() * Math.PI * 2.0;
        return origin.add(look.scale(d)).add(right.scale(Math.cos(a) * r)).add(up.scale(Math.sin(a) * r));
    }

    /** Puts out the fires in the current. */
    private static void extinguish(ServerLevel level, ServerPlayer caster, Vec3 origin, Vec3 look) {
        for (int i = 0; i < 14; i++) {
            BlockPos pos = BlockPos.containing(randomPoint(level, origin, look));
            var state = level.getBlockState(pos);
            if ((state.is(Blocks.FIRE) || state.is(Blocks.SOUL_FIRE)) && level.mayInteract(caster, pos)) {
                level.removeBlock(pos, false);
                level.sendParticles(ParticleTypes.CLOUD, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, 6, 0.2, 0.2, 0.2, 0.05);
                level.playSound(null, pos, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.6f, 1.2f);
            }
        }
    }

    /** Waters farmland, makes crops grow and soaks sponges. */
    private static void soak(ServerLevel level, ServerPlayer caster, Vec3 origin, Vec3 look) {
        for (int i = 0; i < 24; i++) {
            BlockPos pos = BlockPos.containing(randomPoint(level, origin, look));
            var state = level.getBlockState(pos);
            if (state.isAir() || !level.mayInteract(caster, pos)) continue;
            if (state.is(Blocks.SPONGE)) {
                level.setBlock(pos, Blocks.WET_SPONGE.defaultBlockState(), 3);
                level.sendParticles(ParticleTypes.SPLASH, pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5, 8, 0.3, 0.2, 0.3, 0.1);
            } else if (state.getBlock() instanceof FarmBlock && state.getValue(FarmBlock.MOISTURE) < 7) {
                level.setBlock(pos, state.setValue(FarmBlock.MOISTURE, 7), 2);
                level.sendParticles(ParticleTypes.SPLASH, pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5, 6, 0.3, 0.1, 0.3, 0.1);
            } else if (state.getBlock() instanceof CropBlock crop && !crop.isMaxAge(state) && level.random.nextFloat() < GROW_CHANCE) {
                crop.growCrops(level, pos, state);
                level.sendParticles(ParticleTypes.HAPPY_VILLAGER, pos.getX() + 0.5, pos.getY() + 0.6, pos.getZ() + 0.5, 4, 0.25, 0.2, 0.25, 0.0);
            }
        }
    }

    /** Streams of water flowing out of you along the current, with splashes and bubbles carried by it. */
    private static void draw(ServerLevel level, ServerPlayer caster, Vec3 origin, Vec3 look, long t) {
        Vec3 right = new Vec3(-look.z, 0, look.x);
        if (right.lengthSqr() < 1.0e-4) right = new Vec3(1, 0, 0);
        right = right.normalize();
        Vec3 up = right.cross(look).normalize();
        for (int i = 0; i < 14; i++) {
            double d = (t * 0.9 + i * 1.5) % RANGE;
            double a = i * 2.399963229728653 + d * 0.5; // the streams twist as they flow
            double r = d * 0.4 * (0.35 + 0.65 * ((i * 37) % 10) / 10.0);
            Vec3 p = origin.add(look.scale(d)).add(right.scale(Math.cos(a) * r)).add(up.scale(Math.sin(a) * r));
            level.sendParticles(i % 2 == 0 ? BLUE : AQUA, p.x, p.y, p.z, 1, 0, 0, 0, 0);
        }
        for (int i = 0; i < 4; i++) {
            Vec3 p = randomPoint(level, origin, look);
            level.sendParticles(i % 2 == 0 ? ParticleTypes.SPLASH : ParticleTypes.BUBBLE, p.x, p.y, p.z, 0, look.x, look.y, look.z, 0.5);
        }
    }
}

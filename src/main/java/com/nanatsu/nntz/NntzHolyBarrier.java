package com.nanatsu.nntz;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.FlyingMob;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.navigation.FlyingPathNavigation;
import net.minecraft.world.entity.animal.WaterAnimal;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.MobSpawnEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * "Holy Barrier" (ocean, tornado, sun, flash and supreme deity forms, see {@code holyBarrier.forms} in the config): the player raises a giant sphere of
 * holy light around themselves. While it is up:
 * <ul>
 *   <li>hostile mobs cannot spawn inside it (natural spawns, spawners, structures, raids/patrols, reinforcements...; spawn eggs,
 *       commands and dispensers still work);</li>
 *   <li>hostile mobs that are inside anyway (they were already there, walked in, were summoned...) are teleported to just outside of it;</li>
 *   <li>nntz beings of rank GREATER and above are never blocked nor teleported, and neither is anything in {@code holyBarrier.exemptEntities}.</li>
 * </ul>
 * The radius, how long it lasts, the cooldown, whether it follows the caster and the forms that have it are all in the config
 * ({@code config/nntz-common.toml}, section {@code [holyBarrier]}). Use the ability again to lower the barrier early. The cooldown starts
 * when the barrier ends. Barriers do not survive a server restart. The caster is not hurt and nothing is damaged: it only keeps hostiles out.
 */
@EventBusSubscriber(modid = NntzMod.MODID)
public final class NntzHolyBarrier {
    private NntzHolyBarrier() {}

    /** Spawn reasons the barrier refuses. Eggs, commands, dispensers, breeding, conversions... are the player's own doing and still work. */
    private static final Set<MobSpawnType> BLOCKED_SPAWNS = EnumSet.of(MobSpawnType.NATURAL, MobSpawnType.STRUCTURE, MobSpawnType.JOCKEY,
            MobSpawnType.EVENT, MobSpawnType.REINFORCEMENT, MobSpawnType.TRIGGERED, MobSpawnType.PATROL, MobSpawnType.SPAWNER);

    private static final class Barrier {
        final ServerLevel level;
        final ServerPlayer owner;
        Vec3 center;
        int age;
        /** > 0 = raised by a guardian angel for this many ticks (no form needed, no cooldown on the form ability). */
        int guardianTicks;
        NntzEffectEntity visual;

        Barrier(ServerLevel level, ServerPlayer owner, Vec3 center) {
            this.level = level;
            this.owner = owner;
            this.center = center;
        }
    }

    /** One barrier per player. A concurrent map because spawn events can be asked from other threads. */
    private static final Map<UUID, Barrier> ACTIVE = new ConcurrentHashMap<>();

    // ------------------------------------------------------------------ who has it
    private static String formsRaw = null;
    private static Set<String> formsSet = Set.of();
    private static String exemptRaw = null;
    private static Set<ResourceLocation> exemptSet = Set.of();

    /** True when a player in {@code form} has the Holy Barrier (forms listed in the config; oceano, tornado, sol, flash and divindade by default). */
    public static boolean hasBarrier(NntzFormDefs.Form form) {
        if (form == null) return false;
        String raw = NntzConfig.barrierForms();
        if (!raw.equals(formsRaw)) {
            Set<String> out = new HashSet<>();
            for (String t : raw.split(",")) {
                String id = t.trim().toLowerCase(Locale.ROOT);
                if (!id.isEmpty()) out.add(id);
            }
            formsSet = out;
            formsRaw = raw;
        }
        return formsSet.contains(form.id());
    }

    private static boolean exemptType(Mob mob) {
        String raw = NntzConfig.barrierExempt();
        if (!raw.equals(exemptRaw)) {
            Set<ResourceLocation> out = new HashSet<>();
            for (String t : raw.split(",")) {
                String id = t.trim().toLowerCase(Locale.ROOT);
                if (id.isEmpty()) continue;
                ResourceLocation rl = ResourceLocation.tryParse(id.contains(":") ? id : "minecraft:" + id);
                if (rl != null) out.add(rl);
            }
            exemptSet = out;
            exemptRaw = raw;
        }
        if (exemptSet.isEmpty()) return false;
        ResourceLocation key = ForgeRegistries.ENTITY_TYPES.getKey(mob.getType());
        return key != null && exemptSet.contains(key);
    }

    /** Hostile = a vanilla {@link Enemy} (zombies, creepers, slimes, phantoms...) or an nntz mob that attacks players. */
    private static boolean hostile(Mob mob) {
        if (mob instanceof Enemy) return true;
        if (mob instanceof NntzEntity n) {
            NntzEntityDef def = n.def();
            return def != null && Arrays.asList(def.targets()).contains("player");
        }
        return false;
    }

    /** True when the barrier keeps this mob out: hostile, not an nntz being of rank GREATER or above, not on the exempt list. */
    public static boolean isRepelled(Mob mob) {
        if (!hostile(mob)) return false;
        if (mob instanceof NntzEntity n && n.rank().atLeast(NntzRank.GREATER)) return false; // greater and above are never touched
        return !exemptType(mob);
    }

    // ------------------------------------------------------------------ casting
    public static boolean isActive(ServerPlayer player) {
        return ACTIVE.containsKey(player.getUUID());
    }

    /** Alt + left click: raises the barrier around the player, or lowers it if it is already up. */
    public static void toggle(ServerPlayer player) {
        Barrier up = ACTIVE.get(player.getUUID());
        if (up != null) {
            end(up, "message.nntz.holy_barrier_down");
            return;
        }
        Barrier b = new Barrier(player.serverLevel(), player, player.position());
        ACTIVE.put(player.getUUID(), b);
        spawnVisual(b);
        b.level.playSound(null, b.center.x, b.center.y, b.center.z, SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 4.0f, 0.9f);
        player.displayClientMessage(Component.translatable("message.nntz.holy_barrier_up"), true);
    }

    /** A guardian angel raises the barrier around {@code player} for {@code ticks}. False if the player already has one up. */
    public static boolean raiseForGuardian(ServerPlayer player, int ticks) {
        if (ACTIVE.containsKey(player.getUUID())) return false;
        Barrier b = new Barrier(player.serverLevel(), player, player.position());
        b.guardianTicks = Math.max(20, ticks);
        ACTIVE.put(player.getUUID(), b);
        spawnVisual(b);
        b.level.playSound(null, b.center.x, b.center.y, b.center.z, SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 4.0f, 0.9f);
        player.displayClientMessage(Component.translatable("message.nntz.holy_barrier_up"), true);
        return true;
    }

    private static void end(Barrier b, String messageKey) {
        ACTIVE.remove(b.owner.getUUID(), b);
        if (b.visual != null) b.visual.discard();
        b.level.playSound(null, b.center.x, b.center.y, b.center.z, SoundEvents.BEACON_DEACTIVATE, SoundSource.PLAYERS, 4.0f, 1.1f);
        ServerPlayer owner = b.owner;
        if (owner.isRemoved() || !owner.isAlive()) return;
        if (messageKey != null) owner.displayClientMessage(Component.translatable(messageKey), true);
        int cooldown = b.guardianTicks > 0 ? 0 : NntzConfig.barrierCooldownSeconds() * 20;
        if (cooldown > 0) NntzFormAbilities.applyCooldown(owner, NntzFormAbilities.Ability.HOLY_BARRIER, cooldown); // the cooldown starts when the barrier ends
    }

    /** Drops every barrier without a cooldown (server stopping, so nothing is left in the static map of the next world). */
    public static void clearAll() {
        ACTIVE.clear();
    }

    // ------------------------------------------------------------------ the sphere (visual)
    private static void spawnVisual(Barrier b) {
        EntityType<NntzEffectEntity> type = NntzMod.effectType("holy_ark");
        if (type == null) return;
        NntzEffectEntity visual = type.create(b.level);
        if (visual == null) return;
        visual.setBarrierRadius((float) NntzConfig.barrierRadius());
        visual.setPos(b.center.x, b.center.y, b.center.z);
        b.level.addFreshEntity(visual);
        b.visual = visual;
    }

    // ------------------------------------------------------------------ spawn blocking
    /** True when a hostile mob that is about to appear at {@code pos} must be refused because a barrier covers that spot. */
    public static boolean blocksSpawn(ServerLevel level, Mob mob, Vec3 pos) {
        if (ACTIVE.isEmpty() || !NntzConfig.barrierBlockSpawns() || !isRepelled(mob)) return false;
        double r = NntzConfig.barrierRadius();
        for (Barrier b : ACTIVE.values()) {
            if (b.level == level && b.center.distanceToSqr(pos) <= r * r) return true;
        }
        return false;
    }

    @SubscribeEvent
    public static void onFinalizeSpawn(MobSpawnEvent.FinalizeSpawn event) {
        if (ACTIVE.isEmpty() || !BLOCKED_SPAWNS.contains(event.getSpawnType())) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return; // world generation: nothing to protect yet
        if (blocksSpawn(level, event.getEntity(), new Vec3(event.getX(), event.getY(), event.getZ()))) {
            event.setSpawnCancelled(true);
        }
    }

    // ------------------------------------------------------------------ teleporting hostiles out
    private static void enforce(Barrier b, double r) {
        ServerLevel level = b.level;
        Vec3 c = b.center;
        AABB box = new AABB(c.x - r, c.y - r, c.z - r, c.x + r, c.y + r, c.z + r);
        List<Mob> inside = level.getEntitiesOfClass(Mob.class, box, m -> m.isAlive() && !m.isRemoved() && isRepelled(m));
        for (Mob mob : inside) {
            double dx = mob.getX() - c.x, dy = mob.getY() + mob.getBbHeight() * 0.5 - c.y, dz = mob.getZ() - c.z;
            if (dx * dx + dy * dy + dz * dz > r * r) continue;
            Vec3 dest = findOutside(level, mob, c, r);
            if (dest != null) throwOut(level, mob, dest);
        }
    }

    private static void throwOut(ServerLevel level, Mob mob, Vec3 dest) {
        double h = mob.getBbHeight() * 0.5;
        level.sendParticles(ParticleTypes.END_ROD, mob.getX(), mob.getY() + h, mob.getZ(), 14, 0.3, 0.5, 0.3, 0.12);
        level.playSound(null, mob.getX(), mob.getY(), mob.getZ(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.HOSTILE, 1.2f, 0.7f);
        if (mob.isPassenger()) mob.stopRiding();
        mob.moveTo(dest.x, dest.y, dest.z, mob.getYRot(), mob.getXRot());
        mob.setDeltaMovement(Vec3.ZERO);
        mob.resetFallDistance();
        mob.getNavigation().stop();
        mob.setTarget(null);
        level.sendParticles(ParticleTypes.END_ROD, dest.x, dest.y + h, dest.z, 10, 0.3, 0.5, 0.3, 0.05);
    }

    /**
     * A free spot just outside the sphere, in the direction the mob already is from the center (so it ends up on its own side),
     * on solid ground (or in free air for flyers, in liquid for water mobs). Null when nothing suitable was found this time.
     */
    private static Vec3 findOutside(ServerLevel level, Mob mob, Vec3 c, double r) {
        RandomSource rnd = level.random;
        double dx = mob.getX() - c.x, dz = mob.getZ() - c.z;
        double base = dx * dx + dz * dz < 1.0e-4 ? rnd.nextDouble() * Math.PI * 2.0 : Math.atan2(dz, dx);
        double extra = NntzConfig.barrierPushDistance();
        boolean flyer = mob instanceof FlyingMob || mob.isNoGravity() || mob.getNavigation() instanceof FlyingPathNavigation;
        boolean aquatic = mob.isInWater() || mob.isInLava() || mob instanceof WaterAnimal;
        for (int attempt = 0; attempt < 24; attempt++) {
            double angle = base + (attempt == 0 ? 0.0 : (rnd.nextDouble() - 0.5) * Math.min(Math.PI, 0.3 * attempt));
            double dist = r + extra + attempt * 0.5 + rnd.nextDouble() * 2.0; // horizontal distance >= radius: always outside the sphere
            double x = c.x + Math.cos(angle) * dist, z = c.z + Math.sin(angle) * dist;
            BlockPos col = BlockPos.containing(x, mob.getY(), z);
            if (!level.hasChunkAt(col) || !level.getWorldBorder().isWithinBounds(col)) continue;
            for (int i = 0; i < 25; i++) { // heights 0, +1, -1, +2, -2 ... around the mob's own
                int off = ((i + 1) / 2) * (i % 2 == 1 ? 1 : -1);
                double y = mob.getY() + off;
                if (y < level.getMinBuildHeight() || y > level.getMaxBuildHeight() - mob.getBbHeight()) continue;
                AABB at = mob.getBoundingBox().move(x - mob.getX(), y - mob.getY(), z - mob.getZ());
                if (!level.noCollision(mob, at)) continue;
                boolean liquid = level.containsAnyLiquid(at);
                if (aquatic && !liquid) continue; // water mobs stay in water
                if (liquid && !aquatic && !flyer) continue; // never drop a land mob into water or lava
                if (!flyer && !aquatic && level.noCollision(mob, at.move(0.0, -0.6, 0.0))) continue; // nothing to stand on
                return new Vec3(x, y, z);
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ tick
    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || ACTIVE.isEmpty()) return;
        double r = NntzConfig.barrierRadius();
        int duration = NntzConfig.barrierDurationSeconds() * 20;
        int interval = NntzConfig.barrierCheckTicks();
        for (Barrier b : ACTIVE.values()) {
            ServerPlayer owner = b.owner;
            if (owner.isRemoved() || !owner.isAlive() || owner.level() != b.level) { // logged out, died or left the dimension
                end(b, null);
                continue;
            }
            if (b.guardianTicks == 0 && !hasBarrier(NntzForms.current(owner))) { // changed back or into a form that has no barrier
                end(b, "message.nntz.holy_barrier_down");
                continue;
            }
            int limit = b.guardianTicks > 0 ? b.guardianTicks : duration;
            if (limit > 0 && b.age >= limit) {
                end(b, "message.nntz.holy_barrier_down");
                continue;
            }
            b.age++;
            if (NntzConfig.barrierFollowsCaster()) b.center = owner.position();
            // the visual is an entity: put it back if its chunk was unloaded, keep its size and place in line with the config / the caster
            if (b.visual == null || b.visual.isRemoved()) {
                if (b.age % 20 == 0 && b.level.hasChunkAt(BlockPos.containing(b.center))) spawnVisual(b);
            } else {
                if (b.visual.barrierRadius() != (float) r) b.visual.setBarrierRadius((float) r);
                if (b.visual.position().distanceToSqr(b.center) > 1.0e-4) b.visual.setPos(b.center.x, b.center.y, b.center.z);
            }
            if (NntzConfig.barrierTeleportHostiles() && b.age % interval == 0) enforce(b, r);
        }
    }

    /** A stopping server must not carry barriers into the next world loaded in the same session. */
    @SubscribeEvent
    public static void onServerStopped(net.minecraftforge.event.server.ServerStoppedEvent event) {
        clearAll();
    }
}

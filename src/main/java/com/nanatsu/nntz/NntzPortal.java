package com.nanatsu.nntz;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.portal.PortalInfo;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.ITeleporter;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.function.Function;

/**
 * Dark Portal / Holy Portal: a swirling gate (drawn by the client, see NntzPortalRenderer) opens in front of the caster, standing on the ground.
 * Whoever walks into it is sent through the dimension change:
 * <ul>
 *   <li>Dark Portal (demon clan and hybrids, GREATER rank and above): Overworld -> Nether, and back to the Overworld when cast in the Nether.</li>
 *   <li>Holy Portal (goddess clan, GREATER rank and above): Overworld -> Aether, and back to the Overworld when cast in the Aether.
 *       Without the Aether mod it only exists when the config option {@code portal.holyPortalWithoutAether} is true (default false), and then it just leads to the Overworld.</li>
 * </ul>
 * The coordinates follow the dimensions' own scale (Nether 1:8), the arrival spot is searched for a safe floor and, if none is found nearby,
 * a small platform is made. The gate only exists in the dimension it was opened in, for {@link #DURATION_TICKS}.
 */
@EventBusSubscriber(modid = NntzMod.MODID)
public final class NntzPortal {
    private NntzPortal() {}

    public enum Kind {
        DARK("dark_portal"), HOLY("holy_portal");

        public final String entity;

        Kind(String entity) {
            this.entity = entity;
        }
    }

    /** How long the gate stays (9s, it must stay under NntzEffectEntity.LIFETIME_TICKS). */
    public static final int DURATION_TICKS = 9 * 20;
    /** Ticks it takes to open (nobody can enter before) and to close (nobody can enter anymore). */
    public static final int OPEN_TICKS = 15;
    public static final int CLOSE_TICKS = 12;
    public static final int COOLDOWN_SECONDS = 30;
    /** Distance in front of the caster, in blocks. */
    public static final double DISTANCE = 4.6;
    /** Half size of the gate (an upright ellipse standing on the ground): shared with the renderer. */
    public static final float HALF_WIDTH = 1.7f;
    public static final float HALF_HEIGHT = 2.1f;
    /** How far the dome sticks out toward the caster, in blocks (before the size multiplier): shared with the renderer. */
    public static final float DOME_DEPTH = 2.4f;
    /** Holy Portal: set to true to let hybrid forms open it too. */
    private static final boolean HYBRIDS_GET_HOLY = false;

    public static final String AETHER_ID = "aether";
    private static final ResourceKey<Level> AETHER = ResourceKey.create(Registries.DIMENSION, new ResourceLocation(AETHER_ID, "the_aether"));
    private static final String UNTIL_KEY = "nntz_portal_until";
    private static final int SEARCH_RADIUS = 24;

    public static boolean aetherLoaded() {
        return ModList.get().isLoaded(AETHER_ID);
    }

    /** The Holy Portal exists with the Aether mod, or without it when the config option {@code holyPortalWithoutAether} is on (it then leads to the Overworld). */
    public static boolean holyAvailable() {
        return aetherLoaded() || NntzConfig.holyPortalWithoutAether();
    }

    /** True when a player in {@code form} has this portal.  */
    public static boolean has(Kind kind, NntzFormDefs.Form form) {
        if (form == null || !NntzConfig.formRank(form).atLeast(NntzRank.GREATER)) return false;
        if (kind == Kind.HOLY && !holyAvailable()) return false;
        NntzClan.Clan clan = NntzClan.clanOf(form);
        if (kind == Kind.DARK) return clan == NntzClan.Clan.DEMON || clan == NntzClan.Clan.HYBRID;
        return clan == NntzClan.Clan.HOLY || (HYBRIDS_GET_HOLY && clan == NntzClan.Clan.HYBRID);
    }

    private static final class Active {
        final ServerLevel level;
        final Kind kind;
        final Vec3 center;
        final double nx, nz, tx, tz;
        final float scale;
        int age;
        NntzEffectEntity visual;

        Active(ServerLevel level, Kind kind, Vec3 center, float yaw, float scale) {
            this.scale = scale;
            this.level = level;
            this.kind = kind;
            this.center = center;
            double rad = yaw * Mth.DEG_TO_RAD;
            this.nx = -Math.sin(rad);
            this.nz = Math.cos(rad);
            this.tx = Math.cos(rad);
            this.tz = Math.sin(rad);
        }
    }

    /** Gates that are still open. Server thread only. */
    private static final List<Active> ACTIVE = new ArrayList<>();

    private static ServerLevel destination(ServerLevel level, Kind kind) {
        MinecraftServer server = level.getServer();
        if (kind == Kind.DARK) return level.dimension() == Level.NETHER ? server.overworld() : server.getLevel(Level.NETHER);
        // Holy Portal: the Aether from anywhere else; from inside the Aether it leads to the Overworld.
        // Without the Aether mod it only exists when the config option is on, and then it just leads to the Overworld.
        if (!holyAvailable()) return null;
        if (aetherLoaded() && !level.dimension().equals(AETHER)) {
            ServerLevel aether = server.getLevel(AETHER);
            if (aether != null) return aether;
        }
        return level.dimension() == Level.OVERWORLD ? null : server.overworld();
    }

    /** Opens the gate in front of {@code owner}. Returns false (and tells the player) when the other dimension is not there. */
    public static boolean castByPlayer(ServerPlayer owner, Kind kind) {
        ServerLevel level = owner.serverLevel();
        if (destination(level, kind) == null) {
            owner.displayClientMessage(Component.translatable("message.nntz.portal_unavailable"), true);
            return false;
        }
        float yaw = owner.getYRot();
        double rad = yaw * Mth.DEG_TO_RAD;
        Vec3 dir = new Vec3(-Math.sin(rad), 0, Math.cos(rad));
        Vec3 eye = owner.getEyePosition();
        float scale = (float) NntzConfig.portalSize();
        double extra = DOME_DEPTH * (scale - 1.0); // a bigger dome sticks out further toward the caster
        double dist = DISTANCE + extra;
        BlockHitResult wall = level.clip(new ClipContext(eye, eye.add(dir.scale(DISTANCE + extra + 1.0)), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, owner));
        if (wall.getType() != HitResult.Type.MISS) { // a wall in the way: open it closer, never inside the wall
            dist = Math.max(2.8 + extra, Math.min(DISTANCE + extra, eye.distanceTo(wall.getLocation()) - 1.0));
        }
        Vec3 center = owner.position().add(dir.scale(dist));
        Active gate = new Active(level, kind, center, yaw, scale);
        EntityType<NntzEffectEntity> type = NntzMod.effectType(kind.entity);
        if (type != null) {
            NntzEffectEntity visual = type.create(level);
            if (visual != null) {
                visual.setPos(center.x, center.y, center.z);
                visual.setYRot(yaw);
                visual.yRotO = yaw;
                visual.setPortalScale(scale);
                level.addFreshEntity(visual);
                gate.visual = visual;
            }
        }
        ACTIVE.add(gate);
        if (kind == Kind.DARK) {
            level.playSound(null, center.x, center.y, center.z, SoundEvents.PORTAL_TRIGGER, SoundSource.PLAYERS, 1.2f, 0.6f);
        } else {
            level.playSound(null, center.x, center.y, center.z, SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 1.5f, 1.4f);
        }
        return true;
    }

    // ------------------------------------------------------------------ who walks in
    private static boolean inGate(Active g, LivingEntity e) {
        double dx = e.getX() - g.center.x, dz = e.getZ() - g.center.z;
        double along = dx * g.nx + dz * g.nz;   // distance in front of / behind the gate
        double side = dx * g.tx + dz * g.tz;    // distance to the left / right of the middle
        double up = e.getY() + e.getBbHeight() * 0.5 - (g.center.y + HALF_HEIGHT * g.scale);
        // the dome bulges up to ~2.4 blocks toward the caster: touching its front already counts as walking in
        if (along > 1.3 * g.scale + e.getBbWidth() * 0.5 || along < -0.9 - e.getBbWidth() * 0.5) return false;
        double a = HALF_WIDTH * g.scale + e.getBbWidth() * 0.4;
        double b = HALF_HEIGHT * g.scale + e.getBbHeight() * 0.3;
        return (side / a) * (side / a) + (up / b) * (up / b) <= 1.0;
    }

    private static void scan(Active g) {
        long now = g.level.getGameTime();
        double r = HALF_WIDTH * g.scale + 3.0;
        AABB box = new AABB(g.center.x - r, g.center.y - 1.0, g.center.z - r, g.center.x + r, g.center.y + HALF_HEIGHT * 2 * g.scale + 1.0, g.center.z + r);
        for (LivingEntity e : g.level.getEntitiesOfClass(LivingEntity.class, box,
                e -> e.isAlive() && !e.isPassenger() && !e.isVehicle() && !(e instanceof EnderDragon) && !(e instanceof WitherBoss))) {
            if (e.getPersistentData().getLong(UNTIL_KEY) > now || !inGate(g, e)) continue;
            e.getPersistentData().putLong(UNTIL_KEY, now + 60L);
            travel(g, e);
        }
    }

    // ------------------------------------------------------------------ the trip
    private static void travel(Active g, LivingEntity e) {
        ServerLevel dest = destination(g.level, g.kind);
        if (dest == null) return;
        Vec3 landing = findLanding(dest, g.level, e.position());
        g.level.sendParticles(g.kind == Kind.DARK ? ParticleTypes.REVERSE_PORTAL : ParticleTypes.END_ROD, e.getX(), e.getY() + e.getBbHeight() * 0.5, e.getZ(), 30, 0.4, 0.8, 0.4, 0.1);
        g.level.playSound(null, e.getX(), e.getY(), e.getZ(), SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 1.0f, g.kind == Kind.DARK ? 0.6f : 1.4f);
        if (e instanceof ServerPlayer player) {
            player.teleportTo(dest, landing.x, landing.y, landing.z, e.getYRot(), e.getXRot());
        } else {
            e.changeDimension(dest, new ITeleporter() { // puts the mob exactly on the landing spot instead of searching for a vanilla portal
                @Override
                public PortalInfo getPortalInfo(Entity entity, ServerLevel destWorld, Function<ServerLevel, PortalInfo> defaultPortalInfo) {
                    return new PortalInfo(landing, Vec3.ZERO, entity.getYRot(), entity.getXRot());
                }
            });
        }
        dest.sendParticles(g.kind == Kind.DARK ? ParticleTypes.REVERSE_PORTAL : ParticleTypes.END_ROD, landing.x, landing.y + 1.0, landing.z, 30, 0.4, 0.8, 0.4, 0.1);
        dest.playSound(null, landing.x, landing.y, landing.z, SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 1.0f, g.kind == Kind.DARK ? 0.6f : 1.4f);
    }

    /** Same spot in the other dimension (scaled like vanilla portals), moved to the nearest safe floor; a small platform when there is none. */
    private static Vec3 findLanding(ServerLevel dest, ServerLevel from, Vec3 pos) {
        double ratio = from.dimensionType().coordinateScale() / dest.dimensionType().coordinateScale();
        BlockPos clamped = dest.getWorldBorder().clampToBounds(pos.x * ratio, pos.y, pos.z * ratio);
        int cx = clamped.getX(), cz = clamped.getZ();
        int hint = Mth.clamp((int) pos.y, 36, 110);
        for (int r = 0; r <= SEARCH_RADIUS; r += 3) {
            int n = r == 0 ? 1 : 8;
            for (int k = 0; k < n; k++) {
                double ang = k * Math.PI / 4.0;
                BlockPos feet = safeSpot(dest, cx + (int) Math.round(Math.cos(ang) * r), cz + (int) Math.round(Math.sin(ang) * r), hint);
                if (feet != null) return Vec3.atBottomCenterOf(feet);
            }
        }
        return platform(dest, cx, cz, hint);
    }

    private static BlockPos safeSpot(ServerLevel dest, int x, int z, int hint) {
        dest.getChunk(x >> 4, z >> 4); // load / generate it first: the height map of an unloaded chunk is empty
        int min = dest.getMinBuildHeight();
        if (dest.dimensionType().hasCeiling()) { // Nether: search up and down from the hint, between the lava sea and the roof
            int low = min + 33, high = min + dest.dimensionType().logicalHeight() - 12;
            for (int i = 0; i <= 90; i++) {
                for (int sign = 1; sign >= -1; sign -= 2) {
                    int y = hint + sign * i;
                    if (y < low || y > high || (i == 0 && sign == -1)) continue;
                    BlockPos feet = new BlockPos(x, y, z);
                    if (fits(dest, feet)) return feet;
                }
            }
            return null;
        }
        int y = dest.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        if (y <= min + 1) return null; // nothing there (void between islands)
        BlockPos feet = new BlockPos(x, y, z);
        return fits(dest, feet) ? feet : null;
    }

    private static boolean fits(ServerLevel l, BlockPos feet) {
        BlockPos floor = feet.below();
        BlockState f = l.getBlockState(floor);
        if (!f.isFaceSturdy(l, floor, Direction.UP) || !f.getFluidState().isEmpty() || f.is(Blocks.MAGMA_BLOCK)) return false;
        return free(l, feet) && free(l, feet.above());
    }

    private static boolean free(ServerLevel l, BlockPos p) {
        BlockState s = l.getBlockState(p);
        return s.getCollisionShape(l, p).isEmpty() && s.getFluidState().isEmpty() && !s.is(BlockTags.FIRE);
    }

    /** Last resort: a 3x3 floor with room above it. */
    private static Vec3 platform(ServerLevel l, int x, int z, int hint) {
        boolean nether = l.dimensionType().hasCeiling();
        int y = nether ? hint : l.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        if (l.dimension().equals(AETHER)) y = Math.max(y, 100);
        y = Math.max(y, l.getMinBuildHeight() + 5);
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                l.setBlock(new BlockPos(x + dx, y - 1, z + dz), nether ? Blocks.NETHERRACK.defaultBlockState() : Blocks.STONE.defaultBlockState(), 3);
                for (int dy = 0; dy < 3; dy++) l.setBlock(new BlockPos(x + dx, y + dy, z + dz), Blocks.AIR.defaultBlockState(), 3);
            }
        }
        return Vec3.atBottomCenterOf(new BlockPos(x, y, z));
    }

    // ------------------------------------------------------------------ loop
    private static void tickAll() {
        if (ACTIVE.isEmpty()) return;
        for (Iterator<Active> it = ACTIVE.iterator(); it.hasNext(); ) {
            Active g = it.next();
            if (g.age >= DURATION_TICKS) {
                if (g.visual != null) g.visual.discard();
                g.level.playSound(null, g.center.x, g.center.y, g.center.z, SoundEvents.BEACON_DEACTIVATE, SoundSource.PLAYERS, 1.5f, g.kind == Kind.DARK ? 0.5f : 1.3f);
                it.remove();
                continue;
            }
            g.age++;
            if (g.age % 40 == 0) {
                g.level.playSound(null, g.center.x, g.center.y, g.center.z, g.kind == Kind.DARK ? SoundEvents.PORTAL_AMBIENT : SoundEvents.BEACON_AMBIENT,
                        SoundSource.PLAYERS, 1.0f, g.kind == Kind.DARK ? 0.8f : 1.5f);
            }
            if (g.age >= OPEN_TICKS && g.age <= DURATION_TICKS - CLOSE_TICKS) scan(g);
        }
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        tickAll();
    }
}

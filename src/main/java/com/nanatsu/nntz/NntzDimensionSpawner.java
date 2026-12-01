package com.nanatsu.nntz;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.TickEvent;

import java.util.ArrayList;
import java.util.List;

/**
 * Dedicated natural spawner for the Nether, the Aether and the Overworld surface.
 * <p>
 * Vanilla only runs the CREATURE spawn pass once every 400 ticks, shares one small mob cap with every vanilla / Aether animal,
 * and never touches chunks that were generated before the mod was installed. That made nntz demons (Nether) and the goddess
 * clan (Aether) practically never appear. This pump runs around every player in those two dimensions and uses the very same
 * {@link NntzSpawns} rules (biome, weight, rarity, grass, difficulty, config templates), but with its own cap.
 */
public final class NntzDimensionSpawner {
    private NntzDimensionSpawner() {}

    private static final int INTERVAL = 40;        // ticks between rounds per player
    private static final int TRIES = 12;           // random positions per round
    private static final int CAP_PER_PLAYER = 6;   // natural nntz mobs within CAP_RADIUS of a player
    private static final int OVERWORLD_CAP_PER_PLAYER = 1;
    private static final int OVERWORLD_INTERVAL = 400; // the Overworld pump runs 10x less often than the Nether / Aether one
    private static final int AETHER_CAP_PER_PLAYER = 4;
    private static final int CAP_RADIUS = 96;
    private static final int MIN_DIST = 24;
    private static final int MAX_DIST = 56;

    public static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (!(event.level instanceof ServerLevel level)) return;
        if (level.getGameTime() % INTERVAL != 0) return;
        if (level.dimension().equals(net.minecraft.world.level.Level.OVERWORLD)
                && level.getGameTime() % OVERWORLD_INTERVAL != 0) return;
        if (!NntzConfig.naturalSpawning()) return;
        if (!level.getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_DOMOBSPAWNING)) return;
        for (ServerPlayer player : level.players()) {
            if (player.isSpectator()) continue;
            Holder<Biome> here = level.getBiome(player.blockPosition());
            if (!NntzSpawns.Where.NETHER.matches(here) && !NntzSpawns.Where.AETHER.matches(here)
                    && !level.dimension().equals(net.minecraft.world.level.Level.OVERWORLD)) continue;
            round(level, player);
        }
    }

    private static void round(ServerLevel level, ServerPlayer player) {
        AABB box = player.getBoundingBox().inflate(CAP_RADIUS);
        int existing = level.getEntitiesOfClass(NntzEntity.class, box,
                e -> e.getPersistentData().getBoolean("nntz_natural")).size();
        boolean overworld = level.dimension().equals(net.minecraft.world.level.Level.OVERWORLD);
        boolean aetherHere = NntzSpawns.Where.AETHER.matches(level.getBiome(player.blockPosition()));
        if (existing >= (overworld ? OVERWORLD_CAP_PER_PLAYER : aetherHere ? AETHER_CAP_PER_PLAYER : CAP_PER_PLAYER)) return;
        RandomSource random = level.random;
        for (int i = 0; i < TRIES; i++) {
            double angle = random.nextDouble() * Math.PI * 2.0D;
            double dist = MIN_DIST + random.nextDouble() * (MAX_DIST - MIN_DIST);
            int x = player.getBlockX() + (int) Math.round(Math.cos(angle) * dist);
            int z = player.getBlockZ() + (int) Math.round(Math.sin(angle) * dist);
            BlockPos ground = findGround(level, x, player.getBlockY() + random.nextInt(33) - 16, z);
            if (ground == null) continue;
            if (level.getNearestPlayer(ground.getX() + 0.5D, ground.getY(), ground.getZ() + 0.5D, MIN_DIST - 4, false) != null) continue;
            if (trySpawnPack(level, ground, random)) return;
        }
    }

    /** First standable spot at or below (x, y, z) within 24 blocks: air above a solid block. */
    private static BlockPos findGround(ServerLevel level, int x, int startY, int z) {
        int top = Math.min(level.getMaxBuildHeight() - 2, startY);
        int bottom = Math.max(level.getMinBuildHeight() + 1, startY - 24);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(x, top, z);
        if (!level.hasChunkAt(pos) || !level.isPositionEntityTicking(pos)) return null;
        for (int y = top; y >= bottom; y--) {
            pos.setY(y);
            BlockState below = level.getBlockState(pos.below());
            if (below.isFaceSturdy(level, pos.below(), net.minecraft.core.Direction.UP)
                    && level.getBlockState(pos).getCollisionShape(level, pos).isEmpty()
                    && level.getFluidState(pos).isEmpty()
                    && level.getBlockState(pos.above()).getCollisionShape(level, pos.above()).isEmpty()
                    && !below.is(Blocks.BEDROCK)) {
                return pos.immutable();
            }
        }
        return null;
    }

    private record Candidate(NntzMod.Registered<NntzEntity> reg, NntzSpawns.Rule rule, int weight) {}

    private static boolean trySpawnPack(ServerLevel level, BlockPos pos, RandomSource random) {
        Holder<Biome> biome = level.getBiome(pos);
        boolean nether = NntzSpawns.Where.NETHER.matches(biome);
        boolean aether = NntzSpawns.Where.AETHER.matches(biome);
        boolean overworld = level.dimension().equals(net.minecraft.world.level.Level.OVERWORLD);
        if (!nether && !aether && !overworld) return false;
        if (overworld && !level.canSeeSky(pos)) return false; // surface only, no caves

        List<Candidate> list = new ArrayList<>();
        int total = 0;
        for (NntzMod.Registered<NntzEntity> r : NntzMod.MOBS) {
            NntzEntityDef d = r.def();
            if (!NntzSpawns.spawnable(d)) continue;
            NntzSpawns.Rule rule = NntzSpawns.ruleFor(d, biome);
            if (rule == null) continue;
            if (rule.hardOnly() && level.getDifficulty() != Difficulty.HARD) continue;
            if (rule.onGrass() && !isGrass(level, pos.below())) continue;
            int w = NntzSpawns.weight(d, rule);
            list.add(new Candidate(r, rule, w));
            total += w;
        }
        if (list.isEmpty()) return false;

        int roll = random.nextInt(total);
        Candidate pick = list.get(0);
        for (Candidate c : list) {
            roll -= c.weight();
            if (roll < 0) { pick = c; break; }
        }
        NntzEntityDef def = pick.reg().def();
        if (random.nextDouble() >= NntzSpawns.chanceNoDilution(def, pick.rule())) return false;

        EntityType<NntzEntity> type = pick.reg().type().get();
        NntzSpawns.Rule rule = pick.rule();
        int count = rule.min() + (rule.max() > rule.min() ? random.nextInt(rule.max() - rule.min() + 1) : 0);
        boolean any = false;
        for (int n = 0; n < count; n++) {
            BlockPos at = n == 0 ? pos : findGround(level, pos.getX() + random.nextInt(7) - 3, pos.getY() + 2, pos.getZ() + random.nextInt(7) - 3);
            if (at == null) continue;
            NntzEntity mob = type.create(level);
            if (mob == null) continue;
            mob.moveTo(at.getX() + 0.5D, at.getY(), at.getZ() + 0.5D, random.nextFloat() * 360.0F, 0.0F);
            if (!level.noCollision(mob.getBoundingBox()) || level.containsAnyLiquid(mob.getBoundingBox())) {
                mob.removeInternally();
                continue;
            }
            if (NntzHolyBarrier.blocksSpawn(level, mob, mob.position())) { // this spawner does not go through the spawn event
                mob.removeInternally();
                continue;
            }
            mob.finalizeSpawn(level, level.getCurrentDifficultyAt(at), MobSpawnType.NATURAL, null, null);
            level.addFreshEntityWithPassengers(mob);
            any = true;
        }
        return any;
    }

    private static boolean isGrass(ServerLevel level, BlockPos below) {
        return level.getBlockState(below).is(Blocks.GRASS_BLOCK)
                || level.getBlockState(below).is(net.minecraft.tags.BlockTags.DIRT);
    }
}

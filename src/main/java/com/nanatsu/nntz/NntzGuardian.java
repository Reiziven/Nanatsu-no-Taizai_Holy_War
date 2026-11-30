package com.nanatsu.nntz;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import java.util.Comparator;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/**
 * Last line of defence of the anchored beings, plus the end-of-tick work of {@link NntzErase}.
 * <p>
 * An anchored being refuses every removal that goes through the game's API (see {@link NntzDivine}). Code that does not use the API
 * (another mod deleting the entity from the world's storage by hand, like OmniMobs' entity remover does) cannot be refused, so the
 * guardian remembers every anchored being and, if one is missing from its level although it is alive and was not unloaded, it clears
 * the removal flag and adds it to the world again where it stood. It also pulls beings that fell out of the world back up.
 */
@Mod.EventBusSubscriber(modid = NntzMod.MODID)
public final class NntzGuardian {
    private NntzGuardian() {}

    private static final class Anchor {
        final NntzEntity entity;
        ServerLevel level;
        double x, y, z;
        double safeX, safeY, safeZ;
        boolean hasSafe;
        int restores;
        int missing;

        Anchor(NntzEntity entity, ServerLevel level) {
            this.entity = entity;
            this.level = level;
        }
    }

    /** Keeps the chunks around an anchored being loaded and entity-ticking (expires after 60 ticks, refreshed by every check). */
    private static final TicketType<ChunkPos> TICKET = TicketType.create("nntz_anchor", Comparator.comparingLong(ChunkPos::toLong), 60);
    private static final Map<UUID, Anchor> ANCHORS = new HashMap<>();
    /** Entity types refused at EntityJoinLevelEvent until the given server tick (ERASE mode). */
    private static final Map<EntityType<?>, Long> SUPPRESS = new HashMap<>();

    /** Called every server tick by an anchored being. */
    public static void track(NntzEntity e) {
        if (!(e.level() instanceof ServerLevel level)) return;
        Anchor a = ANCHORS.get(e.getUUID());
        if (a == null || a.entity != e) {
            a = new Anchor(e, level);
            ANCHORS.put(e.getUUID(), a);
        }
        a.level = level;
        a.x = e.getX();
        a.y = e.getY();
        a.z = e.getZ();
        if (e.onGround() && e.getY() > level.getMinBuildHeight() + 1) {
            a.safeX = a.x;
            a.safeY = a.y;
            a.safeZ = a.z;
            a.hasSafe = true;
        }
    }

    /** Refuses {@code type} at EntityJoinLevelEvent for a while (new entities only, never ones loaded from disk). */
    static void suppress(ServerLevel level, EntityType<?> type, int ticks) {
        if (ticks <= 0 || level.getServer() == null) return;
        SUPPRESS.put(type, level.getServer().getTickCount() + (long) ticks);
    }

    // ------------------------------------------------------------------------------------------------ events

    @SubscribeEvent
    public static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (!(event.level instanceof ServerLevel level)) return;
        NntzErase.process(level);
        if (ANCHORS.isEmpty() || level.getGameTime() % NntzConfig.guardianInterval() != 0) return;
        check(level);
    }

    @SubscribeEvent
    public static void onEntityJoin(EntityJoinLevelEvent event) {
        if (SUPPRESS.isEmpty() || event.getLevel().isClientSide || event.loadedFromDisk()) return;
        if (!(event.getLevel() instanceof ServerLevel level) || level.getServer() == null) return;
        Entity entity = event.getEntity();
        Long until = SUPPRESS.get(entity.getType());
        if (until == null) return;
        if (level.getServer().getTickCount() > until) {
            SUPPRESS.remove(entity.getType());
            return;
        }
        if (entity instanceof Player || entity instanceof NntzEntity || entity instanceof NntzEffectEntity) return;
        event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        ANCHORS.clear();
        SUPPRESS.clear();
        NntzErase.clear();
    }

    // ------------------------------------------------------------------------------------------------ the check

    private static void check(ServerLevel level) {
        for (Iterator<Anchor> it = ANCHORS.values().iterator(); it.hasNext(); ) {
            Anchor a = it.next();
            if (a.level != level) continue;
            NntzEntity e = a.entity;
            Entity.RemovalReason reason = e.getRemovalReason();
            // not anchored any more: slain by a SUPREME being, switched off in the config, or removed on purpose by the mod itself
            if (!NntzDivine.enabled() || e.getHealth() <= 0.0F || e.isInternalRemoval()) {
                it.remove();
                continue;
            }
            BlockPos at = BlockPos.containing(a.x, a.y, a.z);
            if (NntzConfig.keepLoaded()) { // no chunk unloading, no matter where the players are
                ChunkPos cp = new ChunkPos(at);
                level.getChunkSource().addRegionTicket(TICKET, cp, 2, cp);
            }
            Entity registered = level.getEntity(e.getUUID());
            if (registered == e && reason == null) {
                a.missing = 0;
                rescueFromVoid(level, a);
                continue;
            }
            if (registered != null && registered != e) { // the uuid belongs to another entity object now
                it.remove();
                continue;
            }
            if (!level.isLoaded(at)) {
                // its chunk really is unloaded: it is saved with the chunk and tracks itself again when loaded
                if (reason != null && !reason.shouldDestroy()) it.remove();
                continue;
            }
            // Missing although its chunk is loaded. That is never a real unload, whatever removal reason was used (a forged
            // "unloaded" / "changed dimension" removal looks exactly like a real one to the entity itself).
            if (reason == Entity.RemovalReason.CHANGED_DIMENSION && existsElsewhere(level, e)) {
                it.remove();
                continue;
            }
            if (++a.missing < 2) continue; // grace period: a real unload can still be finishing
            restore(level, a);
            a.missing = 0;
        }
    }

    private static boolean existsElsewhere(ServerLevel level, NntzEntity e) {
        if (level.getServer() == null) return false;
        for (ServerLevel other : level.getServer().getAllLevels()) {
            if (other != level && other.getEntity(e.getUUID()) != null) return true;
        }
        return false;
    }

    private static void rescueFromVoid(ServerLevel level, Anchor a) {
        NntzEntity e = a.entity;
        if (e.getY() >= level.getMinBuildHeight() - 16) return;
        Vec3 to = a.hasSafe ? new Vec3(a.safeX, a.safeY, a.safeZ) : Vec3.atBottomCenterOf(level.getSharedSpawnPos());
        e.moveTo(to.x, to.y, to.z);
        e.setDeltaMovement(Vec3.ZERO);
        e.fallDistance = 0.0F;
    }

    private static void restore(ServerLevel level, Anchor a) {
        NntzEntity e = a.entity;
        NntzErase.clearRemoval(e);
        double x = a.y < level.getMinBuildHeight() && a.hasSafe ? a.safeX : a.x;
        double y = a.y < level.getMinBuildHeight() && a.hasSafe ? a.safeY : a.y;
        double z = a.y < level.getMinBuildHeight() && a.hasSafe ? a.safeZ : a.z;
        e.moveTo(x, y, z);
        boolean ok = level.addFreshEntity(e);
        if (!ok) { // the world may still think the uuid is taken
            NntzErase.forgetUuid(level, e.getUUID());
            NntzErase.clearRemoval(e);
            ok = level.addFreshEntity(e);
        }
        if (a.restores++ < 5) {
            NntzMod.LOGGER.warn("[nntz] {} was removed from the world by force; {}", e.getType().getDescriptionId(),
                    ok ? "the guardian put it back" : "the guardian could not put it back");
        }
    }
}

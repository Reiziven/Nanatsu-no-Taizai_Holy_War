package com.nanatsu.nntz;

import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundTeleportEntityPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.entity.EntityInLevelCallback;
import net.minecraft.world.level.entity.EntityTickList;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import net.neoforged.neoforge.entity.PartEntity;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Removes foreign entities (anything that is not a player or an nntz mob) from the world, in three strengths
 * ({@link NntzConfig.EraseMode}):
 * <ol>
 *   <li><b>DISCARD</b>: plain {@code entity.discard()}. The target can refuse (override {@code remove}, cancel it with a mixin...).</li>
 *   <li><b>FORCE</b> (strong discard): never asks the entity. Writes the removal reason straight into the entity and calls the world's
 *       own "entity removed" callback; if the entity is still registered afterwards (something cancelled that too), it is cut out of
 *       the world's entity storage by hand: id/uuid lookup, chunk section, tick list, navigation list, chunk tracker. Works on entities
 *       that refuse to disappear.</li>
 *   <li><b>ERASE</b> (strongest): FORCE, preceded by a teleport packet that throws the client-side ghost far away and followed by a removal
 *       packet for every player, and the erased type is refused re-entry into the world for a short time (mobs that "respawn"
 *       themselves or spawn a replacement when they are removed). The removal reason recorded is {@code UNLOADED_WITH_PLAYER}
 *       (not {@code DISCARDED}), so mods that bring an entity back through an item when it is killed / discarded do not trigger.</li>
 * </ol>
 * Everything here is wrapped in try/catch and falls back to the weaker step: a failing reflection lookup logs a warning, never crashes.
 * Players and nntz mobs are never touched.
 */
public final class NntzErase {
    private NntzErase() {}

    // ------------------------------------------------------------------------------------------------ reflection (looked up once)

    private static final Field F_REMOVAL = byType(Entity.class, Entity.RemovalReason.class);
    private static final Field F_CALLBACK = byType(Entity.class, EntityInLevelCallback.class);
    private static final Field F_MANAGER = byType(ServerLevel.class, PersistentEntitySectionManager.class);
    private static final Field F_TICK_LIST = byType(ServerLevel.class, EntityTickList.class);
    private static final Field F_NAVIGATING = byName(ServerLevel.class, "navigatingMobs");
    private static final Field F_VISIBLE = byName(PersistentEntitySectionManager.class, "visibleEntityStorage");
    private static final Field F_SECTIONS = byName(PersistentEntitySectionManager.class, "sectionStorage");
    private static final Field F_KNOWN = byName(PersistentEntitySectionManager.class, "knownUuids");
    private static final Field F_BY_UUID = byName(net.minecraft.world.level.entity.EntityLookup.class, "byUuid");
    private static final Field F_BY_ID = byName(net.minecraft.world.level.entity.EntityLookup.class, "byId");
    private static final Field F_ENTITY_MAP = byName(net.minecraft.server.level.ChunkMap.class, "entityMap");

    private static Field byType(Class<?> owner, Class<?> type) {
        try {
            for (Field f : owner.getDeclaredFields()) {
                if (f.getType() == type && !java.lang.reflect.Modifier.isStatic(f.getModifiers())) {
                    f.setAccessible(true);
                    return f;
                }
            }
        } catch (Throwable t) {
            NntzMod.LOGGER.warn("[nntz] reflection: cannot read {} ({})", owner.getSimpleName(), t.toString());
        }
        NntzMod.LOGGER.warn("[nntz] reflection: no field of type {} in {}; the strong discard will fall back to a weaker step",
                type.getSimpleName(), owner.getSimpleName());
        return null;
    }

    private static Field byName(Class<?> owner, String name) {
        try {
            Field f = owner.getDeclaredField(name);
            f.setAccessible(true);
            return f;
        } catch (Throwable t) {
            NntzMod.LOGGER.warn("[nntz] reflection: no field {}.{}; the strong discard will fall back to a weaker step",
                    owner.getSimpleName(), name);
            return null;
        }
    }

    // ------------------------------------------------------------------------------------------------ who may be erased

    private static String blacklistRaw = null;
    private static Set<String> blacklist = Set.of();

    private static Set<String> blacklist() {
        String raw = NntzConfig.eraseBlacklist();
        if (!raw.equals(blacklistRaw)) {
            Set<String> out = new HashSet<>();
            for (String s : raw.split(",")) {
                String t = s.trim();
                if (!t.isEmpty()) out.add(t.contains(":") ? t : "minecraft:" + t);
            }
            blacklist = out;
            blacklistRaw = raw;
        }
        return blacklist;
    }

    /** Multi-part entities are erased through their parent. */
    public static Entity resolve(Entity target) {
        if (target instanceof PartEntity<?> part) return part.getParent();
        return target;
    }

    /** Players, every nntz entity and blacklisted types are never erased. */
    public static boolean isProtected(Entity e) {
        if (e instanceof Player || e instanceof NntzEntity || e instanceof NntzEffectEntity) return true;
        return blacklist().contains(String.valueOf(BuiltInRegistries.ENTITY_TYPE.getKey(e.getType())));
    }

    // ------------------------------------------------------------------------------------------------ queue

    private record Job(Entity target, NntzConfig.EraseMode mode, Entity by, boolean escalate) {}

    private static final List<Job> QUEUE = new ArrayList<>();

    /**
     * Asks for {@code target} to be removed. Done at the end of the level tick (not in the middle of an AI / projectile loop), so
     * it never edits the world's entity lists while the game is iterating over them.
     */
    public static void request(Entity target, NntzConfig.EraseMode mode, Entity by) {
        request(target, mode, by, NntzConfig.eraseEscalate());
    }

    /** Same, choosing whether to escalate to ERASE when the chosen mode did not remove it (false = plain discard only). */
    public static void request(Entity target, NntzConfig.EraseMode mode, Entity by, boolean escalate) {
        if (!NntzConfig.biblicalEnabled()) return; // master switch off: nothing is erased
        QUEUE.add(new Job(target, mode, by, escalate));
    }

    /** Runs the requests that belong to {@code level}. Called from {@link NntzGuardian}. */
    static void process(ServerLevel level) {
        if (QUEUE.isEmpty()) return;
        if (!NntzConfig.biblicalEnabled()) { // switched off while requests were waiting: drop them
            QUEUE.clear();
            return;
        }
        List<Job> mine = new ArrayList<>();
        for (Iterator<Job> it = QUEUE.iterator(); it.hasNext(); ) {
            Job j = it.next();
            if (j.target().level() == level) {
                mine.add(j);
                it.remove();
            } else if (j.target().level() instanceof ServerLevel && j.target().isRemoved()) {
                it.remove();
            }
        }
        for (Job j : mine) run(level, j.target(), j.mode(), j.by(), j.escalate());
    }

    static void clear() {
        QUEUE.clear();
    }

    // ------------------------------------------------------------------------------------------------ the three strengths

    /** Removes {@code target} now. Returns true if it is no longer in the world afterwards. */
    public static boolean run(ServerLevel level, Entity target, NntzConfig.EraseMode mode, Entity by) {
        return run(level, target, mode, by, NntzConfig.eraseEscalate());
    }

    public static boolean run(ServerLevel level, Entity target, NntzConfig.EraseMode mode, Entity by, boolean escalate) {
        if (target == null || isProtected(target)) return false;
        if (isGone(level, target)) return true;
        String what = String.valueOf(BuiltInRegistries.ENTITY_TYPE.getKey(target.getType()));
        try {
            switch (mode) {
                case DISCARD -> target.discard();
                case FORCE -> force(level, target);
                case ERASE -> erase(level, target);
            }
        } catch (Throwable t) {
            NntzMod.LOGGER.warn("[nntz] {} on {} failed: {}", mode, what, t.toString());
        }
        boolean gone = isGone(level, target);
        if (!gone && mode != NntzConfig.EraseMode.ERASE && escalate) {
            try {
                erase(level, target);
            } catch (Throwable t) {
                NntzMod.LOGGER.warn("[nntz] ERASE on {} failed: {}", what, t.toString());
            }
            gone = isGone(level, target);
        }
        if (gone) {
            NntzMod.LOGGER.debug("[nntz] {} erased {} ({})", by == null ? "?" : by.getName().getString(), what, mode);
        } else {
            NntzMod.LOGGER.warn("[nntz] could not remove {} ({}): it is still in the world", what, mode);
        }
        return gone;
    }

    private static boolean isGone(ServerLevel level, Entity target) {
        return level.getEntity(target.getUUID()) != target;
    }

    /** STRONG discard: never asks the entity, goes through the world's own storage. */
    public static void force(ServerLevel level, Entity target) {
        force(level, target, Entity.RemovalReason.DISCARDED, false);
    }

    /**
     * Same, with the removal reason to record. {@code overwriteReason} replaces a reason that is already set (an entity that was
     * "removed" by someone but is still registered), so the reason the rest of the game sees is always the one chosen here.
     */
    private static void force(ServerLevel level, Entity target, Entity.RemovalReason reason, boolean overwriteReason) {
        try {
            target.ejectPassengers();
            target.stopRiding();
        } catch (Throwable ignored) {
            // an entity that refuses even this is removed regardless
        }
        // 1. mark it removed without calling remove()/discard()/setRemoved()
        try {
            if (F_REMOVAL != null && (overwriteReason || F_REMOVAL.get(target) == null)) F_REMOVAL.set(target, reason);
        } catch (Throwable t) {
            NntzMod.LOGGER.debug("[nntz] could not set removalReason: {}", t.toString());
        }
        // 2. the world's own "this entity was removed" callback (what setRemoved would have called)
        try {
            if (F_CALLBACK != null) {
                Object cb = F_CALLBACK.get(target);
                if (cb instanceof EntityInLevelCallback callback && callback != EntityInLevelCallback.NULL) {
                    callback.onRemove(reason);
                }
            }
        } catch (Throwable t) {
            NntzMod.LOGGER.debug("[nntz] levelCallback.onRemove failed: {}", t.toString());
        }
        // 3. still registered (the callback was cancelled by someone)? cut it out of the storage by hand
        if (!isGone(level, target)) scrub(level, target);
        broadcastRemoval(level, target);
    }

    /** STRONGEST: client ghost thrown away, FORCE, removal packet, and the type is kept out of the world for a moment. */
    public static void erase(ServerLevel level, Entity target) {
        // The client may refuse the removal packet like the server refused discard(), so first move its copy out of the world.
        // Only the raw position is touched (no section callbacks) and it is put back right away.
        try {
            double x = target.getX(), y = target.getY(), z = target.getZ();
            target.setPosRaw(2.9E7D, y, 2.9E7D);
            broadcast(level, new ClientboundTeleportEntityPacket(target));
            target.setPosRaw(x, y, z);
        } catch (Throwable t) {
            NntzMod.LOGGER.debug("[nntz] ghost teleport failed: {}", t.toString());
        }
        NntzGuardian.suppress(level, target.getType(), NntzConfig.antiRespawnTicks());
        // UNLOADED_WITH_PLAYER is neither "destroy" nor "save": mods that react to a kill / discard (turn the entity back into an item,
        // respawn it, spawn a replacement) see an ordinary unload instead and do nothing. The removal itself is exactly as forced as before.
        force(level, target, Entity.RemovalReason.UNLOADED_WITH_PLAYER, true);
    }

    // ------------------------------------------------------------------------------------------------ storage surgery

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void scrub(ServerLevel level, Entity e) {
        UUID uuid = e.getUUID();
        int id = e.getId();
        Object manager = null;
        try {
            if (F_MANAGER != null) manager = F_MANAGER.get(level);
        } catch (Throwable ignored) {
            // handled below
        }
        if (manager != null) {
            try { // id / uuid lookups
                Object lookup = F_VISIBLE.get(manager);
                ((Map) F_BY_UUID.get(lookup)).remove(uuid);
                ((Map) F_BY_ID.get(lookup)).remove(Integer.valueOf(id));
            } catch (Throwable t) {
                NntzMod.LOGGER.debug("[nntz] scrub lookup: {}", t.toString());
            }
            try { // chunk section
                Object storage = F_SECTIONS.get(manager);
                Object section = call(storage, "getSection", SectionPos.asLong(e.blockPosition()));
                if (section != null) call(section, "remove", e);
            } catch (Throwable t) {
                NntzMod.LOGGER.debug("[nntz] scrub section: {}", t.toString());
            }
            try { // the uuid may be used again
                ((Set) F_KNOWN.get(manager)).remove(uuid);
            } catch (Throwable t) {
                NntzMod.LOGGER.debug("[nntz] scrub uuid: {}", t.toString());
            }
        }
        try { // no more ticking
            if (F_TICK_LIST != null) ((EntityTickList) F_TICK_LIST.get(level)).remove(e);
        } catch (Throwable t) {
            NntzMod.LOGGER.debug("[nntz] scrub tick list: {}", t.toString());
        }
        try {
            if (F_NAVIGATING != null) ((Set) F_NAVIGATING.get(level)).remove(e);
        } catch (Throwable t) {
            NntzMod.LOGGER.debug("[nntz] scrub navigation: {}", t.toString());
        }
        try { // chunk tracker: stops sending updates for it and tells the clients
            if (F_ENTITY_MAP != null) {
                Object chunkMap = level.getChunkSource().chunkMap;
                Object tracked = ((Map) F_ENTITY_MAP.get(chunkMap)).remove(Integer.valueOf(id));
                if (tracked != null) {
                    Method m = tracked.getClass().getMethod("broadcastRemoved");
                    m.setAccessible(true);
                    m.invoke(tracked);
                }
            }
        } catch (Throwable t) {
            NntzMod.LOGGER.debug("[nntz] scrub tracker: {}", t.toString());
        }
        try {
            e.setLevelCallback(EntityInLevelCallback.NULL);
        } catch (Throwable ignored) {
            // not important
        }
    }

    /** Calls a one-argument public method by name (generic parameters are erased, so the exact parameter type is not known here). */
    private static Object call(Object target, String name, Object arg) throws ReflectiveOperationException {
        for (Method m : target.getClass().getMethods()) {
            if (!m.getName().equals(name) || m.getParameterCount() != 1) continue;
            Class<?> p = m.getParameterTypes()[0];
            boolean fits = p.isInstance(arg) || (arg instanceof Long && p == long.class);
            if (!fits) continue;
            m.setAccessible(true);
            return m.invoke(target, arg);
        }
        throw new NoSuchMethodException(target.getClass().getName() + "." + name);
    }

    private static void broadcastRemoval(ServerLevel level, Entity e) {
        broadcast(level, new ClientboundRemoveEntitiesPacket(e.getId()));
    }

    private static void broadcast(ServerLevel level, Packet<?> packet) {
        for (ServerPlayer p : level.players()) {
            try {
                p.connection.send(packet);
            } catch (Throwable ignored) {
                // a player that is disconnecting
            }
        }
    }

    // ------------------------------------------------------------------------------------------------ used by the guardian

    /** Undoes a (forced) removal of one of our own beings so it can be added to the world again. */
    static void clearRemoval(Entity e) {
        try {
            if (F_REMOVAL != null) F_REMOVAL.set(e, null);
        } catch (Throwable t) {
            NntzMod.LOGGER.warn("[nntz] could not clear removalReason: {}", t.toString());
        }
        try {
            e.setLevelCallback(EntityInLevelCallback.NULL);
        } catch (Throwable ignored) {
            // not important
        }
    }

    /** Forgets a uuid the world still thinks is in use (left behind by a forced removal). */
    @SuppressWarnings({"unchecked", "rawtypes"})
    static void forgetUuid(ServerLevel level, UUID uuid) {
        try {
            if (F_MANAGER == null || F_KNOWN == null) return;
            ((Set) F_KNOWN.get(F_MANAGER.get(level))).remove(uuid);
        } catch (Throwable t) {
            NntzMod.LOGGER.debug("[nntz] forgetUuid: {}", t.toString());
        }
    }

    static String describe() {
        return Arrays.asList(F_REMOVAL != null, F_CALLBACK != null, F_MANAGER != null, F_VISIBLE != null,
                F_SECTIONS != null, F_KNOWN != null, F_TICK_LIST != null, F_ENTITY_MAP != null).toString();
    }
}

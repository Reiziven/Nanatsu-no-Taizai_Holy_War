package com.nanatsu.nntz;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Everything the servant and guardian angel systems remember, per player (works for offline players too, survives death and
 * restarts): which servants you are bonded to (level, xp, mode, whether they are out, the entity that is currently out, recovery
 * time) and your guardian angel (creed, devotion, cooldowns). Times are the overworld's game time.
 */
public final class NntzBondData extends SavedData {
    public static final String NAME = "nntz_bonds";

    public static final class Servant {
        public final String id;
        public int level = 1;
        public int xp;
        public String mode = "follow";
        /** The player wants this servant out: it is brought back after dimension changes, deaths and relogs. */
        public boolean want;
        public UUID entity;
        public long fallenUntil;
        public long nextSummon;

        public Servant(String id) {
            this.id = id;
        }
    }

    public static final class Guardian {
        public String creed = "";
        public int devotion;
        public int saves;
        public boolean want;
        public UUID entity;
        public long nextIntervention;
        public long nextPrayer;
    }

    public static final class Owner {
        public final Map<String, Servant> servants = new LinkedHashMap<>();
        public final Guardian guardian = new Guardian();
    }

    private final Map<UUID, Owner> owners = new HashMap<>();

    public static NntzBondData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(NntzBondData::load, NntzBondData::new, NAME);
    }

    /** The record of a player, created when missing. */
    public Owner owner(UUID id) {
        return owners.computeIfAbsent(id, k -> new Owner());
    }

    /** The record of a player or null (never creates one). */
    public Owner peek(UUID id) {
        return owners.get(id);
    }

    // ------------------------------------------------------------------------------------------------ disk

    public static NntzBondData load(CompoundTag root) {
        NntzBondData data = new NntzBondData();
        ListTag list = root.getList("Owners", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag t = list.getCompound(i);
            if (!t.hasUUID("Owner")) continue;
            Owner o = data.owner(t.getUUID("Owner"));
            ListTag servants = t.getList("Servants", Tag.TAG_COMPOUND);
            for (int j = 0; j < servants.size(); j++) {
                CompoundTag st = servants.getCompound(j);
                Servant s = new Servant(st.getString("Id"));
                s.level = Math.max(1, st.getInt("Level"));
                s.xp = st.getInt("Xp");
                s.mode = st.getString("Mode").isEmpty() ? "follow" : st.getString("Mode");
                s.want = st.getBoolean("Want");
                if (st.hasUUID("Entity")) s.entity = st.getUUID("Entity");
                s.fallenUntil = st.getLong("Fallen");
                if (!s.id.isEmpty()) o.servants.put(s.id, s);
            }
            CompoundTag gt = t.getCompound("Guardian");
            Guardian g = o.guardian;
            g.creed = gt.getString("Creed");
            g.devotion = gt.getInt("Devotion");
            g.saves = gt.getInt("Saves");
            g.want = gt.getBoolean("Want");
            if (gt.hasUUID("Entity")) g.entity = gt.getUUID("Entity");
            g.nextIntervention = gt.getLong("NextIntervention");
            g.nextPrayer = gt.getLong("NextPrayer");
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag root) {
        ListTag list = new ListTag();
        for (Map.Entry<UUID, Owner> en : owners.entrySet()) {
            CompoundTag t = new CompoundTag();
            t.putUUID("Owner", en.getKey());
            ListTag servants = new ListTag();
            for (Servant s : en.getValue().servants.values()) {
                CompoundTag st = new CompoundTag();
                st.putString("Id", s.id);
                st.putInt("Level", s.level);
                st.putInt("Xp", s.xp);
                st.putString("Mode", s.mode);
                st.putBoolean("Want", s.want);
                if (s.entity != null) st.putUUID("Entity", s.entity);
                st.putLong("Fallen", s.fallenUntil);
                servants.add(st);
            }
            t.put("Servants", servants);
            Guardian g = en.getValue().guardian;
            CompoundTag gt = new CompoundTag();
            gt.putString("Creed", g.creed);
            gt.putInt("Devotion", g.devotion);
            gt.putInt("Saves", g.saves);
            gt.putBoolean("Want", g.want);
            if (g.entity != null) gt.putUUID("Entity", g.entity);
            gt.putLong("NextIntervention", g.nextIntervention);
            gt.putLong("NextPrayer", g.nextPrayer);
            t.put("Guardian", gt);
            list.add(t);
        }
        root.put("Owners", list);
        return root;
    }
}

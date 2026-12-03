package com.nanatsu.nntz;

import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.server.ServerLifecycleHooks;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Servants: beings that are bonded to a player and can be summoned at any time (commands only for now, see {@link NntzBondCommands}).
 * <ul>
 *   <li><b>Bonding</b>: {@code /servant tame} (an oath next to the wild being: stand still for a few seconds) or {@code /servant contract}.
 *       Only a player in a transformation of the right clan can bond (an archangel form for Furriel, a demon form for Bellion...).</li>
 *   <li><b>Summoning</b>: {@code /servant summon}. A servant that is out is a normal nntz mob with the summoner mechanics of the sword clones
 *       (follows you, defends you, never targets you) plus {@link NntzAllies no friendly fire}. It stays out until dismissed, comes back by
 *       itself after dimension changes, deaths and relogs, and is teleported to you when you run away.</li>
 *   <li><b>Modes</b>: follow, stay, passive (never fights, only supports), aggressive (also hunts hostile mobs near you).</li>
 *   <li><b>Roles</b>: while a servant is near you it supports you (heals, strengthens, shields or speeds you) more the higher its level.</li>
 *   <li><b>Bond levels</b>: kills by you or your servants give bond xp; levels raise health, attack and the strength of the role.</li>
 *   <li><b>Fallen</b>: a servant that can be slain and is slain rests for a while (config) and then can be summoned again. The bond is never lost.</li>
 * </ul>
 * Everything is stored in {@link NntzBondData} (per player, survives death and restarts).
 */
@Mod.EventBusSubscriber(modid = NntzMod.MODID)
public final class NntzServants {
    private NntzServants() {}

    public static final String PD_KIND = "nntz_bond";
    public static final String PD_OWNER = "nntz_bond_owner";
    public static final String PD_MODE = "nntz_bond_mode";
    public static final String PD_LEVEL = "nntz_bond_level";
    public static final List<String> MODES = List.of("follow", "stay", "passive", "aggressive");

    private static final UUID HP_MOD = UUID.fromString("5c1f0d3e-7a41-4b8e-9f6a-0d2c8e5b1a01");
    private static final UUID ATK_MOD = UUID.fromString("5c1f0d3e-7a41-4b8e-9f6a-0d2c8e5b1a02");

    /** Result of a command action: what to tell the player. */
    public record Res(boolean success, String message) {}

    static Res yes(String m) {
        return new Res(true, m);
    }

    static Res no(String m) {
        return new Res(false, m);
    }

    // ------------------------------------------------------------------------------------------------ identification

    public static boolean isBond(Entity e) {
        return e instanceof NntzEntity && e.getPersistentData().contains(PD_KIND);
    }

    public static boolean isServant(Entity e) {
        return isBond(e) && e.getPersistentData().getString(PD_KIND).startsWith("servant:");
    }

    public static boolean isGuardian(Entity e) {
        return isBond(e) && e.getPersistentData().getString(PD_KIND).equals("guardian");
    }

    public static String servantIdOf(Entity e) {
        String k = e.getPersistentData().getString(PD_KIND);
        return k.startsWith("servant:") ? k.substring("servant:".length()) : null;
    }

    public static UUID bondOwner(Entity e) {
        return e.getPersistentData().hasUUID(PD_OWNER) ? e.getPersistentData().getUUID(PD_OWNER) : null;
    }

    public static String modeOf(NntzEntity e) {
        String m = e.getPersistentData().getString(PD_MODE);
        return m.isEmpty() ? "follow" : m;
    }

    /** A servant told to stay: it neither follows nor is teleported to its owner. */
    public static boolean holdsPosition(NntzEntity e) {
        return isBond(e) && "stay".equals(modeOf(e));
    }

    // ------------------------------------------------------------------------------------------------ small helpers

    static long gameTime(MinecraftServer server) {
        return server.overworld().getGameTime();
    }

    static Entity find(MinecraftServer server, UUID id) {
        if (id == null) return null;
        for (ServerLevel l : server.getAllLevels()) {
            Entity e = l.getEntity(id);
            if (e != null) return e;
        }
        return null;
    }

    /** Takes a bonded being out of the world on purpose (anchored beings included). */
    static void remove(Entity e) {
        if (e instanceof NntzEntity n) n.removeInternally();
        else if (e != null) e.discard();
    }

    static void flag(NntzEntity e, UUID owner, String kind, String mode) {
        var pd = e.getPersistentData();
        pd.putString(PD_KIND, kind);
        pd.putUUID(PD_OWNER, owner);
        pd.putString(PD_MODE, mode);
    }

    static Vec3 placeBehind(ServerPlayer p) {
        Vec3 look = p.getLookAngle();
        Vec3 flat = new Vec3(look.x, 0, look.z);
        flat = flat.lengthSqr() < 1.0e-4 ? new Vec3(0, 0, 1) : flat.normalize();
        Vec3 side = new Vec3(-flat.z, 0, flat.x).scale((p.getRandom().nextDouble() - 0.5) * 2.0);
        return p.position().subtract(flat.scale(2.0)).add(side).add(0, 0.1, 0);
    }

    /** Max health and attack grow with the bond level; {@code heal} fills the health bar again (level up, first summon). */
    public static void applyLevelStats(NntzEntity e, int level, boolean heal) {
        double bonus = Math.max(0, level - 1) * NntzBondConfig.LEVEL_BONUS.get();
        setModifier(e.getAttribute(Attributes.MAX_HEALTH), HP_MOD, "nntz_bond_health", bonus);
        setModifier(e.getAttribute(Attributes.ATTACK_DAMAGE), ATK_MOD, "nntz_bond_attack", bonus);
        e.getPersistentData().putInt(PD_LEVEL, level);
        if (heal && e.getHealth() < e.getMaxHealth()) e.setHealth(e.getMaxHealth());
    }

    private static void setModifier(AttributeInstance inst, UUID id, String name, double amount) {
        if (inst == null) return;
        inst.removeModifier(id);
        if (amount > 0.0D) inst.addPermanentModifier(new AttributeModifier(id, name, amount, AttributeModifier.Operation.MULTIPLY_TOTAL));
    }

    /** Creates (without adding to the world) a bonded being of {@code entityName} behind {@code owner}. */
    static NntzEntity create(ServerPlayer owner, String entityName, String kind, int level, String mode) {
        EntityType<NntzEntity> type = NntzMod.mobType(entityName);
        if (type == null) return null;
        NntzEntity e = type.create(owner.serverLevel());
        if (e == null) return null;
        Vec3 at = placeBehind(owner);
        e.moveTo(at.x, at.y, at.z, owner.getYRot(), 0.0F);
        e.setSummoner(owner, -1);
        flag(e, owner.getUUID(), kind, mode);
        e.setPersistenceRequired();
        applyLevelStats(e, level, true);
        return e;
    }

    static void burst(ServerLevel level, Vec3 at, NntzServantDefs.Theme theme) {
        ParticleOptions main;
        SoundEvent sound;
        switch (theme) {
            case DEMON -> {
                main = ParticleTypes.SOUL_FIRE_FLAME;
                sound = SoundEvents.ENDERMAN_TELEPORT;
            }
            case FAIRY -> {
                main = ParticleTypes.HAPPY_VILLAGER;
                sound = SoundEvents.AMETHYST_BLOCK_CHIME;
            }
            case GIANT -> {
                main = ParticleTypes.POOF;
                sound = SoundEvents.IRON_GOLEM_REPAIR;
            }
            default -> {
                main = ParticleTypes.END_ROD;
                sound = SoundEvents.BEACON_ACTIVATE;
            }
        }
        level.sendParticles(main, at.x, at.y + 1.0, at.z, 60, 0.5, 1.0, 0.5, 0.15);
        level.sendParticles(ParticleTypes.CLOUD, at.x, at.y + 0.2, at.z, 12, 0.4, 0.1, 0.4, 0.02);
        level.playSound(null, at.x, at.y, at.z, sound, SoundSource.PLAYERS, 1.5f, 1.0f);
    }

    public static int cleanse(LivingEntity e, boolean all) {
        int n = 0;
        for (MobEffectInstance inst : new ArrayList<>(e.getActiveEffects())) {
            if (inst.getEffect().getCategory() == MobEffectCategory.HARMFUL) {
                e.removeEffect(inst.getEffect());
                n++;
                if (!all) break;
            }
        }
        return n;
    }

    private static int activeCount(NntzBondData.Owner o) {
        int n = 0;
        for (NntzBondData.Servant s : o.servants.values()) if (s.want) n++;
        return n;
    }

    private static void tell(ServerPlayer p, String text, ChatFormatting color) {
        p.sendSystemMessage(Component.literal(text).withStyle(color));
    }

    // ------------------------------------------------------------------------------------------------ bonds (commands)

    /** Forges a bond without any wild being. {@code force} skips the clan check and the config switch (admins). */
    public static Res contract(ServerPlayer p, NntzServantDefs.Def def, boolean force) {
        if (!NntzBondConfig.SERVANTS_ENABLED.get()) return no("The servant system is switched off.");
        if (!force) {
            if (!NntzBondConfig.ALLOW_CONTRACT.get()) return no("Pacts are disabled on this server: find the being and use /servant tame.");
            String why = NntzServantDefs.whyNot(p, def);
            if (why != null) return no(why);
        }
        NntzBondData data = NntzBondData.get(p.getServer());
        NntzBondData.Owner o = data.owner(p.getUUID());
        if (o.servants.containsKey(def.id())) return no("You are already bonded to " + def.name() + ".");
        if (o.servants.size() >= NntzBondConfig.MAX_BONDED.get()) return no("You cannot bond with more than " + NntzBondConfig.MAX_BONDED.get() + " servants (/servant release <name>).");
        o.servants.put(def.id(), new NntzBondData.Servant(def.id()));
        data.setDirty();
        return yes("A pact is sealed with " + def.title() + ". Call her with /servant summon " + def.id() + ".");
    }

    public static Res summon(ServerPlayer p, String id) {
        if (!NntzBondConfig.SERVANTS_ENABLED.get()) return no("The servant system is switched off.");
        MinecraftServer server = p.getServer();
        NntzBondData data = NntzBondData.get(server);
        NntzBondData.Owner o = data.peek(p.getUUID());
        NntzBondData.Servant s = o == null ? null : o.servants.get(id.toLowerCase(Locale.ROOT));
        NntzServantDefs.Def def = s == null ? null : NntzServantDefs.byId(s.id);
        if (def == null) return no("You are not bonded to '" + id + "'. See /servant list.");
        long now = gameTime(server);
        if (now < s.fallenUntil) return no(def.name() + " is recovering from the fall: " + ((s.fallenUntil - now) / 20L + 1L) + "s left.");
        Entity out = find(server, s.entity);
        if (s.want && out != null && out.isAlive()) return no(def.name() + " is already by your side.");
        if (now < s.nextSummon) return no(def.name() + " needs a moment: " + ((s.nextSummon - now) / 20L + 1L) + "s.");
        if (!s.want && activeCount(o) >= NntzBondConfig.MAX_ACTIVE.get()) {
            return no("You can only have " + NntzBondConfig.MAX_ACTIVE.get() + " servants out at once (/servant dismiss <name>).");
        }
        if (out != null) remove(out);
        if (!spawn(p, data, s, def)) return no(def.name() + " could not answer the call here.");
        s.nextSummon = now + NntzBondConfig.SUMMON_COOLDOWN.get() * 20L;
        data.setDirty();
        return yes(def.title() + " answers your call.");
    }

    /** Summons every servant that is not out yet, up to the limit. */
    public static Res summonAll(ServerPlayer p) {
        NntzBondData.Owner o = NntzBondData.get(p.getServer()).peek(p.getUUID());
        if (o == null || o.servants.isEmpty()) return no("You have no servants yet. See /servant list.");
        int ok = 0;
        String last = "";
        for (String id : new ArrayList<>(o.servants.keySet())) {
            Res r = summon(p, id);
            if (r.success()) ok++;
            else last = r.message();
        }
        return ok > 0 ? yes(ok + " servant" + (ok == 1 ? "" : "s") + " answered.") : no(last.isEmpty() ? "Nobody to summon." : last);
    }

    private static boolean spawn(ServerPlayer p, NntzBondData data, NntzBondData.Servant s, NntzServantDefs.Def def) {
        NntzEntity e = create(p, def.entity(), "servant:" + def.id(), s.level, s.mode);
        if (e == null) return false;
        e.setCustomName(Component.literal(def.name()));
        s.entity = e.getUUID(); // registered before it joins the world, see onJoin
        s.want = true;
        boolean ok = p.serverLevel().addFreshEntity(e);
        if (ok) {
            burst(p.serverLevel(), e.position(), def.theme());
        } else {
            s.entity = null;
            s.want = false;
        }
        data.setDirty();
        return ok;
    }

    /** {@code id} = a servant or "all". */
    public static Res dismiss(ServerPlayer p, String id) {
        MinecraftServer server = p.getServer();
        NntzBondData data = NntzBondData.get(server);
        NntzBondData.Owner o = data.peek(p.getUUID());
        if (o == null) return no("You have no servants.");
        int n = 0;
        for (NntzBondData.Servant s : o.servants.values()) {
            if (!id.equalsIgnoreCase("all") && !s.id.equalsIgnoreCase(id)) continue;
            Entity e = find(server, s.entity);
            if (e != null) {
                burst((ServerLevel) e.level(), e.position(), NntzServantDefs.byId(s.id) == null ? NntzServantDefs.Theme.HOLY : NntzServantDefs.byId(s.id).theme());
                remove(e);
            }
            if (s.want || e != null) n++;
            s.want = false;
            s.entity = null;
        }
        data.setDirty();
        return n > 0 ? yes(n == 1 ? "Your servant returns to rest." : n + " servants return to rest.") : no("Nobody to dismiss.");
    }

    /** Breaks a bond for good (the xp and level are lost). */
    public static Res release(ServerPlayer p, String id) {
        MinecraftServer server = p.getServer();
        NntzBondData data = NntzBondData.get(server);
        NntzBondData.Owner o = data.peek(p.getUUID());
        NntzBondData.Servant s = o == null ? null : o.servants.get(id.toLowerCase(Locale.ROOT));
        if (s == null) return no("You are not bonded to '" + id + "'.");
        Entity e = find(server, s.entity);
        if (e != null) remove(e);
        o.servants.remove(s.id);
        data.setDirty();
        NntzServantDefs.Def def = NntzServantDefs.byId(s.id);
        return yes("The bond with " + (def == null ? s.id : def.name()) + " is broken.");
    }

    /** {@code id} = a servant or "all". */
    public static Res setMode(ServerPlayer p, String id, String mode) {
        mode = mode.toLowerCase(Locale.ROOT);
        if (!MODES.contains(mode)) return no("Unknown mode. Use: " + String.join(", ", MODES) + ".");
        MinecraftServer server = p.getServer();
        NntzBondData data = NntzBondData.get(server);
        NntzBondData.Owner o = data.peek(p.getUUID());
        if (o == null || o.servants.isEmpty()) return no("You have no servants.");
        int n = 0;
        for (NntzBondData.Servant s : o.servants.values()) {
            if (!id.equalsIgnoreCase("all") && !s.id.equalsIgnoreCase(id)) continue;
            s.mode = mode;
            n++;
            if (find(server, s.entity) instanceof NntzEntity e) {
                e.getPersistentData().putString(PD_MODE, mode);
                if (mode.equals("stay") || mode.equals("passive")) {
                    e.getNavigation().stop();
                    if (mode.equals("passive")) e.setTarget(null);
                }
            }
        }
        if (n == 0) return no("You are not bonded to '" + id + "'.");
        data.setDirty();
        return yes("Mode set to " + mode + (mode.equals("stay") ? " (they hold their ground)" : mode.equals("passive") ? " (they will not fight)" : mode.equals("aggressive") ? " (they hunt hostile mobs near you)" : "") + ".");
    }

    /** Brings every servant that is out to your side. */
    public static Res rally(ServerPlayer p) {
        MinecraftServer server = p.getServer();
        NntzBondData.Owner o = NntzBondData.get(server).peek(p.getUUID());
        if (o == null) return no("You have no servants.");
        int n = 0;
        for (NntzBondData.Servant s : o.servants.values()) {
            if (!s.want || !(find(server, s.entity) instanceof NntzEntity e) || e.level() != p.level()) continue;
            Vec3 at = placeBehind(p);
            e.moveTo(at.x, at.y, at.z);
            e.getNavigation().stop();
            e.setTarget(null);
            NntzServantDefs.Def def = NntzServantDefs.byId(s.id);
            burst(p.serverLevel(), e.position(), def == null ? NntzServantDefs.Theme.HOLY : def.theme());
            n++;
        }
        return n > 0 ? yes("Your servants gather around you.") : no("None of your servants is out.");
    }

    // ------------------------------------------------------------------------------------------------ taming oath

    private record Ritual(UUID target, String servantId, Vec3 pos, long start, int playerTick, ResourceKey<Level> dim) {}

    private static final Map<UUID, Ritual> RITUALS = new HashMap<>();

    /** Looks at an nntz being and starts the oath: stand still next to it for {@code tameSeconds}. */
    public static Res startTame(ServerPlayer p) {
        if (!NntzBondConfig.SERVANTS_ENABLED.get()) return no("The servant system is switched off.");
        NntzEntity target = lookedAt(p, 12.0D);
        if (target == null) return no("Look at the being you want to bond with (closer than 12 blocks).");
        if (target.hasSummoner() || isBond(target)) return no("That being already serves someone.");
        NntzServantDefs.Def def = NntzServantDefs.byEntity(target.def().name());
        if (def == null) return no("That being does not take servants' oaths.");
        String why = NntzServantDefs.whyNot(p, def);
        if (why != null) return no(why);
        NntzBondData data = NntzBondData.get(p.getServer());
        NntzBondData.Owner o = data.owner(p.getUUID());
        if (o.servants.containsKey(def.id())) return no("You are already bonded to " + def.name() + ".");
        if (o.servants.size() >= NntzBondConfig.MAX_BONDED.get()) return no("You cannot bond with more servants (/servant release <name>).");
        if (target.getTarget() == p) return no(def.name() + " is hostile to you right now and will not swear in the middle of a fight.");
        RITUALS.put(p.getUUID(), new Ritual(target.getUUID(), def.id(), p.position(), gameTime(p.getServer()), p.tickCount, p.level().dimension()));
        return yes("The oath begins. Stand still next to " + def.name() + " for " + NntzBondConfig.TAME_SECONDS.get() + " seconds.");
    }

    private static NntzEntity lookedAt(ServerPlayer p, double range) {
        Vec3 eye = p.getEyePosition();
        Vec3 look = p.getViewVector(1.0F);
        Vec3 end = eye.add(look.scale(range));
        AABB box = p.getBoundingBox().expandTowards(look.scale(range)).inflate(1.0D);
        EntityHitResult hit = ProjectileUtil.getEntityHitResult(p, eye, end, box, e -> e instanceof NntzEntity && !e.isSpectator() && e.isPickable(), range * range);
        return hit != null && hit.getEntity() instanceof NntzEntity n ? n : null;
    }

    private static void tickRituals(MinecraftServer server) {
        if (RITUALS.isEmpty()) return;
        long now = gameTime(server);
        long needed = NntzBondConfig.TAME_SECONDS.get() * 20L;
        for (Iterator<Map.Entry<UUID, Ritual>> it = RITUALS.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, Ritual> en = it.next();
            Ritual r = en.getValue();
            ServerPlayer p = server.getPlayerList().getPlayer(en.getKey());
            if (p == null || !p.isAlive()) {
                it.remove();
                continue;
            }
            NntzServantDefs.Def def = NntzServantDefs.byId(r.servantId());
            Entity found = p.level().dimension() == r.dim() ? p.serverLevel().getEntity(r.target()) : null;
            NntzEntity target = found instanceof NntzEntity n ? n : null;
            String fail = null;
            if (def == null || target == null || !target.isAlive()) fail = "The being is gone, the oath fades.";
            else if (p.distanceToSqr(target) > 10.0D * 10.0D) fail = "You stepped away from " + def.name() + ": the oath is broken.";
            else if (p.position().distanceToSqr(r.pos()) > 2.5D * 2.5D) fail = "You moved: the oath is broken.";
            else if (p.getLastHurtByMobTimestamp() > r.playerTick() || target.getTarget() == p) fail = "The oath was interrupted by violence.";
            else if (target.hasSummoner() || isBond(target)) fail = "Somebody else was faster: that being already serves another.";
            if (fail != null) {
                tell(p, fail, ChatFormatting.RED);
                it.remove();
                continue;
            }
            long elapsed = now - r.start();
            if (elapsed % 5 == 0) {
                ServerLevel level = p.serverLevel();
                double a = elapsed * 0.35D;
                for (int i = 0; i < 2; i++) {
                    double ang = a + i * Math.PI;
                    level.sendParticles(ParticleTypes.END_ROD, target.getX() + Math.cos(ang) * 1.1, target.getY() + (elapsed % 40) / 20.0D, target.getZ() + Math.sin(ang) * 1.1, 1, 0, 0, 0, 0);
                }
            }
            if (elapsed % 20 == 0) {
                p.displayClientMessage(Component.literal("Oath with " + def.name() + ": " + Math.min(100, elapsed * 100L / needed) + "%").withStyle(ChatFormatting.GOLD), true);
            }
            if (elapsed >= needed) {
                it.remove();
                finishTame(p, target, def);
            }
        }
    }

    /** The wild being becomes the player's servant on the spot (same entity, health kept). */
    private static void finishTame(ServerPlayer p, NntzEntity target, NntzServantDefs.Def def) {
        MinecraftServer server = p.getServer();
        NntzBondData data = NntzBondData.get(server);
        NntzBondData.Owner o = data.owner(p.getUUID());
        if (o.servants.containsKey(def.id()) || o.servants.size() >= NntzBondConfig.MAX_BONDED.get()) {
            tell(p, "The oath cannot be sealed any more.", ChatFormatting.RED);
            return;
        }
        NntzBondData.Servant s = new NntzBondData.Servant(def.id());
        o.servants.put(def.id(), s);
        target.setSummoner(p, -1);
        flag(target, p.getUUID(), "servant:" + def.id(), s.mode);
        target.setPersistenceRequired();
        target.setTarget(null);
        target.setCustomName(Component.literal(def.name()));
        applyLevelStats(target, s.level, false);
        s.entity = target.getUUID();
        s.want = true;
        burst(p.serverLevel(), target.position(), def.theme());
        tell(p, def.title() + " swears the oath and is now your servant.", ChatFormatting.GOLD);
        if (activeCount(o) > NntzBondConfig.MAX_ACTIVE.get()) {
            remove(target);
            s.want = false;
            s.entity = null;
            tell(p, "You already have too many servants out: " + def.name() + " waits until you summon her.", ChatFormatting.YELLOW);
        }
        data.setDirty();
    }

    // ------------------------------------------------------------------------------------------------ status

    public static List<Component> describe(ServerPlayer p) {
        List<Component> out = new ArrayList<>();
        MinecraftServer server = p.getServer();
        NntzBondData.Owner o = NntzBondData.get(server).peek(p.getUUID());
        long now = gameTime(server);
        out.add(Component.literal("== Servants ==").withStyle(ChatFormatting.GOLD));
        if (o == null || o.servants.isEmpty()) {
            out.add(Component.literal("You have no servants yet.").withStyle(ChatFormatting.GRAY));
        } else {
            for (NntzBondData.Servant s : o.servants.values()) {
                NntzServantDefs.Def def = NntzServantDefs.byId(s.id);
                if (def == null) continue;
                Entity e = find(server, s.entity);
                String state;
                if (now < s.fallenUntil) state = "recovering (" + ((s.fallenUntil - now) / 20L + 1L) + "s)";
                else if (s.want && e != null && e.isAlive()) state = "out, " + s.mode;
                else if (s.want) state = "arriving";
                else state = "resting";
                int max = NntzBondConfig.MAX_LEVEL.get();
                String lvl = s.level >= max ? "Lv " + s.level + " (max)" : "Lv " + s.level + " (" + s.xp + "/" + xpNeeded(s.level) + " xp)";
                out.add(Component.literal(" " + def.name() + "  " + lvl + "  [" + state + "]  " + def.role().title + ": " + def.role().blurb)
                        .withStyle(s.want ? ChatFormatting.GREEN : ChatFormatting.WHITE));
            }
        }
        List<String> offers = new ArrayList<>();
        for (NntzServantDefs.Def d : NntzServantDefs.eligibleFor(p)) {
            if (o == null || !o.servants.containsKey(d.id())) offers.add(d.id());
        }
        if (offers.isEmpty()) {
            out.add(Component.literal("No pact is open to you right now (a servant bonds only with a being in a transformation of its clan).").withStyle(ChatFormatting.GRAY));
        } else {
            out.add(Component.literal("Open to you: " + String.join(", ", offers)).withStyle(ChatFormatting.AQUA));
        }
        return out;
    }

    // ------------------------------------------------------------------------------------------------ bond xp

    static int xpNeeded(int level) {
        return 60 + 40 * level;
    }

    private static void addXp(MinecraftServer server, NntzBondData data, UUID ownerId, NntzBondData.Servant s, int amount) {
        int max = NntzBondConfig.MAX_LEVEL.get();
        if (s.level >= max || amount <= 0) return;
        s.xp += amount;
        boolean up = false;
        while (s.level < max && s.xp >= xpNeeded(s.level)) {
            s.xp -= xpNeeded(s.level);
            s.level++;
            up = true;
        }
        if (s.level >= max) s.xp = 0;
        data.setDirty();
        if (!up) return;
        NntzServantDefs.Def def = NntzServantDefs.byId(s.id);
        if (find(server, s.entity) instanceof NntzEntity e) {
            applyLevelStats(e, s.level, true);
            if (e.level() instanceof ServerLevel level) level.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, e.getX(), e.getY() + 1.0, e.getZ(), 30, 0.5, 1.0, 0.5, 0.3);
        }
        ServerPlayer owner = server.getPlayerList().getPlayer(ownerId);
        if (owner != null && def != null) tell(owner, def.name() + " reached bond level " + s.level + "!", ChatFormatting.GOLD);
    }

    // ------------------------------------------------------------------------------------------------ roles

    /** Highest level among the servants of {@code roleOf} that are near the player, by role. Refreshed once a second. */
    private static final Map<UUID, int[]> ROLES = new HashMap<>();

    static int roleLevel(ServerPlayer p, NntzServantDefs.Role role) {
        int[] r = ROLES.get(p.getUUID());
        return r == null ? 0 : r[role.ordinal()];
    }

    private static void pulse(ServerPlayer p, int[] roles) {
        int mercy = roles[NntzServantDefs.Role.MERCY.ordinal()];
        if (mercy > 0) {
            float max = p.getMaxHealth();
            if (p.getHealth() < max) {
                p.heal(max * (0.01F + 0.003F * mercy));
                p.serverLevel().sendParticles(ParticleTypes.HEART, p.getX(), p.getY() + 1.6, p.getZ(), 1, 0.3, 0.2, 0.3, 0.0);
            }
            if (p.tickCount % 100 < 20) cleanse(p, false);
        }
        int ward = roles[NntzServantDefs.Role.WARD.ordinal()];
        if (ward > 0 && p.tickCount % 200 < 20) {
            float cap = 2.0F + ward;
            if (p.getAbsorptionAmount() < cap) p.setAbsorptionAmount(cap);
        }
        int vigor = roles[NntzServantDefs.Role.VIGOR.ordinal()];
        if (vigor > 0) p.addEffect(new MobEffectInstance(MobEffects.DIG_SPEED, 60, vigor >= 5 ? 1 : 0, true, false, false));
        int gale = roles[NntzServantDefs.Role.GALE.ordinal()];
        if (gale > 0) {
            p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 60, gale >= 5 ? 1 : 0, true, false, false));
            if (p.fallDistance > 2.0F) p.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 60, 0, true, false, false));
        }
    }

    // ------------------------------------------------------------------------------------------------ per-second upkeep

    /** Keeps the servants that should be out in the world: brings them back after deaths / dimension changes / relogs, teleports stragglers. */
    private static void maintain(ServerPlayer p, NntzBondData data, NntzBondData.Owner o, long now) {
        MinecraftServer server = p.getServer();
        boolean allowed = NntzBondConfig.SERVANTS_ENABLED.get() && p.isAlive() && !p.isSpectator();
        int[] roles = new int[NntzServantDefs.Role.values().length];
        boolean dirty = false;
        for (NntzBondData.Servant s : o.servants.values()) {
            NntzServantDefs.Def def = NntzServantDefs.byId(s.id);
            if (def == null) continue;
            Entity e = find(server, s.entity);
            if (!allowed || !s.want || now < s.fallenUntil) {
                if (e != null) {
                    remove(e);
                    s.entity = null;
                    dirty = true;
                }
                continue;
            }
            if (e != null && (!e.isAlive() || e.level() != p.level())) { // died unnoticed or stayed behind in another dimension
                remove(e);
                e = null;
            }
            if (e == null) {
                if (now >= s.nextSummon) {
                    s.nextSummon = now + 40L; // do not retry every second if it cannot appear
                    spawn(p, data, s, def);
                }
                continue;
            }
            if (!(e instanceof NntzEntity n)) continue;
            if (!s.mode.equals(modeOf(n))) n.getPersistentData().putString(PD_MODE, s.mode);
            if (n.getPersistentData().getInt(PD_LEVEL) != s.level) applyLevelStats(n, s.level, false);
            double d2 = n.distanceToSqr(p);
            if (!s.mode.equals("stay") && d2 > 40.0D * 40.0D) {
                Vec3 at = placeBehind(p);
                n.moveTo(at.x, at.y, at.z);
                n.getNavigation().stop();
                d2 = n.distanceToSqr(p);
            }
            if (d2 < 64.0D * 64.0D) roles[def.role().ordinal()] = Math.max(roles[def.role().ordinal()], s.level);
            if (s.mode.equals("aggressive") && n.getTarget() == null && n.tickCount % 2 == 0) huntNear(p, n);
        }
        if (dirty) data.setDirty();
        ROLES.put(p.getUUID(), roles);
        if (allowed) pulse(p, roles);
    }

    /** Aggressive mode: picks the nearest hostile mob around the owner. */
    private static void huntNear(ServerPlayer owner, NntzEntity servant) {
        AABB box = owner.getBoundingBox().inflate(16.0D);
        Mob best = null;
        double bestD = Double.MAX_VALUE;
        for (Mob m : owner.level().getEntitiesOfClass(Mob.class, box, m -> m.isAlive() && m instanceof Enemy && !NntzAllies.isAlly(servant, m))) {
            double d = m.distanceToSqr(servant);
            if (d < bestD) {
                bestD = d;
                best = m;
            }
        }
        if (best != null) servant.setTarget(best);
    }

    // ------------------------------------------------------------------------------------------------ events

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) return;
        tickRituals(server);
        int tick = server.getTickCount();
        if (tick % 5 != 0) return;
        boolean slow = tick % 20 == 0;
        NntzBondData data = NntzBondData.get(server);
        long now = gameTime(server);
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            NntzBondData.Owner o = data.peek(p.getUUID());
            if (o == null) continue;
            NntzGuardianAngel.fastTick(p, o, now);
            if (slow) {
                maintain(p, data, o, now);
                NntzGuardianAngel.maintain(p, data, o, now);
            }
        }
    }

    /** A bonded being that is not the one the player's record says is out (an old copy saved in a chunk, an owner that is offline) never enters the world. */
    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent event) {
        Entity ent = event.getEntity();
        if (!(event.getLevel() instanceof ServerLevel level) || !isBond(ent)) return;
        MinecraftServer server = level.getServer();
        UUID ownerId = bondOwner(ent);
        NntzBondData.Owner o = ownerId == null ? null : NntzBondData.get(server).peek(ownerId);
        boolean ok = o != null && server.getPlayerList().getPlayer(ownerId) != null;
        if (ok) {
            String id = servantIdOf(ent);
            if (id != null) {
                NntzBondData.Servant s = o.servants.get(id);
                ok = s != null && s.want && ent.getUUID().equals(s.entity);
            } else {
                ok = o.guardian.want && ent.getUUID().equals(o.guardian.entity);
            }
        }
        if (!ok) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || p.getServer() == null) return;
        RITUALS.remove(p.getUUID());
        ROLES.remove(p.getUUID());
        NntzGuardianAngel.forget(p.getUUID());
        NntzBondData data = NntzBondData.get(p.getServer());
        NntzBondData.Owner o = data.peek(p.getUUID());
        if (o == null) return;
        for (NntzBondData.Servant s : o.servants.values()) { // they keep the "want" flag: they are back when the player is
            Entity e = find(p.getServer(), s.entity);
            if (e != null) remove(e);
            s.entity = null;
        }
        Entity angel = find(p.getServer(), o.guardian.entity);
        if (angel != null) remove(angel);
        o.guardian.entity = null;
        data.setDirty();
    }

    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        LivingEntity dead = event.getEntity();
        if (!(dead.level() instanceof ServerLevel level)) return;
        MinecraftServer server = level.getServer();
        NntzBondData data = NntzBondData.get(server);
        if (dead instanceof NntzEntity n && isServant(n)) { // a servant fell: it rests, the bond stays
            UUID ownerId = bondOwner(n);
            NntzBondData.Owner o = ownerId == null ? null : data.peek(ownerId);
            NntzBondData.Servant s = o == null ? null : o.servants.get(servantIdOf(n));
            if (s != null && n.getUUID().equals(s.entity)) {
                s.entity = null;
                s.want = false;
                s.fallenUntil = gameTime(server) + NntzBondConfig.FALLEN_SECONDS.get() * 20L;
                data.setDirty();
                ServerPlayer owner = server.getPlayerList().getPlayer(ownerId);
                NntzServantDefs.Def def = NntzServantDefs.byId(s.id);
                if (owner != null && def != null) tell(owner, def.name() + " has fallen. She can answer again in " + NntzBondConfig.FALLEN_SECONDS.get() + "s.", ChatFormatting.RED);
            }
            return;
        }
        // bond xp for kills of the owner or of a servant
        Entity killer = event.getSource().getEntity();
        if (killer == null || NntzAllies.isAlly(killer, dead) || !(dead instanceof Enemy || dead instanceof NntzEntity) || dead instanceof ServerPlayer) return;
        int xp = (int) Math.max(1.0F, Math.min(40.0F, dead.getMaxHealth() / 10.0F));
        if (killer instanceof ServerPlayer p) {
            NntzBondData.Owner o = data.peek(p.getUUID());
            if (o == null) return;
            for (NntzBondData.Servant s : o.servants.values()) if (s.want) addXp(server, data, p.getUUID(), s, Math.max(1, xp / 2));
        } else if (isServant(killer)) {
            UUID ownerId = bondOwner(killer);
            NntzBondData.Owner o = ownerId == null ? null : data.peek(ownerId);
            NntzBondData.Servant s = o == null ? null : o.servants.get(servantIdOf(killer));
            if (s != null) addXp(server, data, ownerId, s, xp);
        }
    }

    /** Roles in battle: Vigor raises the damage the player deals, Ward lowers the damage the player takes. */
    @SubscribeEvent
    public static void onHurt(LivingHurtEvent event) {
        if (event.getEntity().level().isClientSide) return;
        if (event.getSource().getEntity() instanceof ServerPlayer attacker) {
            int v = roleLevel(attacker, NntzServantDefs.Role.VIGOR);
            if (v > 0) event.setAmount(event.getAmount() * (1.0F + 0.05F + 0.01F * v));
        }
        if (event.getEntity() instanceof ServerPlayer victim && !event.getSource().is(DamageTypeTags.BYPASSES_RESISTANCE)) {
            int w = roleLevel(victim, NntzServantDefs.Role.WARD);
            if (w > 0) event.setAmount(event.getAmount() * (1.0F - Math.min(0.30F, 0.05F + 0.015F * w)));
        }
    }
}

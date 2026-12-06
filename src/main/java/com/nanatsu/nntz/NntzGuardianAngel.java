package com.nanatsu.nntz;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.DamageTypeTags;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * The guardian angel: an angel that watches over a player instead of trailing them like a pet.
 * <ul>
 *   <li><b>Prayer</b> (H menu): the first prayer makes her "watch" you (no entity). Later prayers give blessings (cooldown) and grow the bond.</li>
 *   <li><b>Bond level 0-5</b> ({@link NntzAngelData}): at 0 she only catches you from a blow that would kill you; higher levels make her
 *       step in earlier (crowds, strong monsters, a few hits from death), and from level 2 she takes big hits in your place.</li>
 *   <li><b>Interventions</b>: she teleports next to you (in front of the threat), blesses / heals you, and automatically attacks the
 *       monsters that have you as a target, focusing on the one hurting you. Then she leaves again.</li>
 *   <li><b>Summon / dismiss</b>: a guardian decides whether to come or to leave (she may refuse); a servant always obeys but only acts on
 *       command. The Archangel (furriel_end) is unlocked once at XP level 60 and adds abilities you can pick (Holy Barrier, Judgment Pillar...).</li>
 * </ul>
 * Everything runs on the server; the menu only sends actions ({@link NntzAngelNet}).
 */
@Mod.EventBusSubscriber(modid = NntzMod.MODID)
public final class NntzGuardianAngel {
    private NntzGuardianAngel() {}

    public enum Mode { INTERVENE, SUMMONED }

    /** Server-side, never saved: what is going on with a player's angel right now. */
    private static final class Session {
        UUID angelId;
        Mode mode = Mode.INTERVENE;
        long leaveAt;
        long dangerSeen;
        long nextAppear;
        long summonRetry;
        long nextTeleport;
        long lastHitTick = -1000L;
        long invulUntil;
        float maxHit;
        Vec3 safe;
        ResourceKey<Level> safeDim;
    }

    private static final Map<UUID, Session> SESSIONS = new HashMap<>();

    private static final double[] ACCEPT = {0.15D, 0.40D, 0.70D, 0.85D, 0.95D, 1.0D};
    private static final int[] CRITICAL_HEALTH_PCT = {0, 20, 30, 35, 40, 45};
    private static final int[] CRITICAL_CROWD = {99, 7, 6, 5, 4, 3};
    private static final double[] CRITICAL_HITS = {0.0D, 0.0D, 2.0D, 3.0D, 3.5D, 4.0D};

    // ================================================================================================ helpers
    private static Session session(Player p) {
        return SESSIONS.computeIfAbsent(p.getUUID(), k -> new Session());
    }

    private static long gt(Player p) {
        return p.level().getGameTime();
    }

    private static void msg(ServerPlayer p, String key, Object... args) {
        p.displayClientMessage(Component.translatable("message.nntz." + key, args), true);
    }

    private static NntzEntityDef defOf(String name) {
        for (NntzEntityDef d : NntzEntityDefs.ALL) if (d.name().equals(name)) return d;
        return null;
    }

    /** Whether the angel described by {@code def} has {@code ability}. Only what the entity really has: no ark / barrier for a plain angel. */
    public static boolean has(NntzEntityDef def, NntzAngelData.Ability ability) {
        if (def == null) return false;
        return switch (ability) {
            case HEAL, BLESS -> true;
            case BARRIER, ARK -> def.hasFamily("arcanjo") && NntzConfig.rank(def).atLeast(NntzRank.GREATER);
            case PILLAR -> NntzSkills.MOB_CASTERS.get(NntzSkills.Type.JUDGMENT_PILLAR).contains(def.name());
            case CIRCLE -> NntzLightCircle.canCast(def);
        };
    }

    /** She acts on her own: guardian role, auto switch on, and the player has prayed to her once. */
    private static boolean acts(ServerPlayer p) {
        return NntzAngelConfig.enabled() && NntzAngelData.prayed(p) && NntzAngelData.auto(p) && !NntzAngelData.servant(p);
    }

    private static NntzEntity findAngel(ServerPlayer p, Session s) {
        if (s == null || s.angelId == null) return null;
        Entity e = p.serverLevel().getEntity(s.angelId);
        if (e instanceof NntzEntity n) return n;
        if (p.server != null) {
            for (ServerLevel other : p.server.getAllLevels()) {
                Entity o = other.getEntity(s.angelId);
                if (o instanceof NntzEntity n) return n;
            }
        }
        return null;
    }

    /** Her entity, if she is standing in the player's world right now. */
    private static NntzEntity liveAngel(ServerPlayer p, Session s) {
        NntzEntity a = findAngel(p, s);
        return a != null && a.isAlive() && !a.isRemoved() && a.level() == p.level() ? a : null;
    }

    public static boolean isPresent(ServerPlayer p) {
        return liveAngel(p, SESSIONS.get(p.getUUID())) != null;
    }

    private static int appearCooldown(int bond) {
        return Math.max(300, (int) (NntzAngelConfig.appearCooldownTicks() * (1.0D - 0.15D * bond)));
    }

    private static int fatalCooldown(int bond) {
        return Math.max(600, (int) (NntzAngelConfig.fatalCooldownTicks() * (1.0D - 0.12D * bond)));
    }

    private static int stay(int bond) {
        return NntzAngelConfig.stayTicks() + bond * 100;
    }

    private static int abilityCooldown(NntzAngelData.Ability a, int bond) {
        return Math.max(100, (int) (a.cooldownTicks * (1.0D - 0.08D * bond)));
    }

    private static double acceptChance(ServerPlayer p) {
        double c = ACCEPT[NntzAngelData.level(p)];
        if (inDanger(p)) c += 0.35D;
        return Math.min(1.0D, c);
    }

    private static boolean inDanger(ServerPlayer p) {
        return p.getHealth() < p.getMaxHealth() * 0.5F || !targetingMe(p, 24.0D).isEmpty();
    }

    private static void gainBond(ServerPlayer p, int amount) {
        int before = NntzAngelData.level(p);
        NntzAngelData.addBond(p, amount);
        int after = NntzAngelData.level(p);
        if (after > before) {
            msg(p, "angel_bond_up", after);
            p.serverLevel().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 0.7F, 1.4F);
            p.serverLevel().sendParticles(ParticleTypes.HEART, p.getX(), p.getY() + 1.6D, p.getZ(), 8, 0.4D, 0.3D, 0.4D, 0.02D);
        }
    }

    // ---------------------------------------------------------------- who is a threat
    /** A hostile thing the angel may fight for {@code p}: not a player, not an ally, and either a monster or something that has p as its target. */
    private static boolean isThreat(Player p, LivingEntity e) {
        if (e == p || !e.isAlive() || e instanceof Player) return false;
        if (e instanceof NntzEntity n && (n.isGuardianAngel() || n.isSummonedBy(p))) return false;
        if (e instanceof TamableAnimal t && t.isOwnedBy(p)) return false;
        return e instanceof Enemy || (e instanceof Mob m && m.getTarget() == p);
    }

    private static List<Mob> targetingMe(ServerPlayer p, double radius) {
        return p.level().getEntitiesOfClass(Mob.class, p.getBoundingBox().inflate(radius), m -> m.getTarget() == p && isThreat(p, m));
    }

    private static boolean isStrong(Player p, LivingEntity e) {
        if (e instanceof NntzEntity n && n.rank().atLeast(NntzRank.GREATER)) return true;
        if (e.getMaxHealth() >= 100.0F) return true;
        AttributeInstance atk = e.getAttribute(Attributes.ATTACK_DAMAGE);
        return atk != null && atk.getValue() >= p.getMaxHealth() * 0.4D;
    }

    // ================================================================================================ the menu
    public static NntzAngelNet.State stateOf(ServerPlayer p) {
        long now = gt(p);
        NntzEntityDef def = defOf(NntzAngelData.variant(p));
        int avail = 0;
        int[] cds = new int[NntzAngelData.ABILITIES.length];
        for (NntzAngelData.Ability a : NntzAngelData.ABILITIES) {
            if (has(def, a)) avail |= 1 << a.ordinal();
            long left = NntzAngelData.until(p, NntzAngelData.cooldownKey(a)) - now;
            cds[a.ordinal()] = left > 0 ? (int) Math.ceil(left / 20.0D) : 0;
        }
        long prayLeft = NntzAngelData.until(p, "pray_until") - now;
        return new NntzAngelNet.State(NntzAngelData.bond(p), NntzAngelData.prayed(p), NntzAngelData.archangelUnlocked(p),
                NntzAngelData.FURRIEL_END.equals(NntzAngelData.variant(p)) ? 1 : 0, NntzAngelData.servant(p), NntzAngelData.auto(p),
                isPresent(p), NntzAngelData.autoMask(p), avail, cds, prayLeft > 0 ? (int) Math.ceil(prayLeft / 20.0D) : 0,
                NntzAngelConfig.unlockLevel());
    }

    public static void handleAction(ServerPlayer p, int action, int arg) {
        if (!NntzAngelConfig.enabled()) return;
        switch (action) {
            case NntzAngelNet.A_PRAY -> pray(p);
            case NntzAngelNet.A_SUMMON -> summon(p);
            case NntzAngelNet.A_DISMISS -> dismissRequest(p);
            case NntzAngelNet.A_TOGGLE_AUTO -> NntzAngelData.setAuto(p, !NntzAngelData.auto(p));
            case NntzAngelNet.A_SET_VARIANT -> {
                boolean end = arg == 1;
                if (end && !NntzAngelData.archangelUnlocked(p)) {
                    msg(p, "angel_unlock_need", NntzAngelConfig.unlockLevel());
                } else if (end != NntzAngelData.FURRIEL_END.equals(NntzAngelData.variant(p))) {
                    NntzAngelData.chooseArchangel(p, end);
                    dismissNow(p, true); // the other angel comes when called
                    msg(p, "angel_variant_changed");
                }
            }
            case NntzAngelNet.A_UNLOCK -> unlock(p);
            case NntzAngelNet.A_TOGGLE_ROLE -> {
                if (!p.isCreative()) { // her role is only yours to change in creative
                    msg(p, "angel_role_creative");
                    break;
                }
                boolean servant = !NntzAngelData.servant(p);
                NntzAngelData.setServant(p, servant);
                msg(p, servant ? "angel_role_servant" : "angel_role_guardian");
            }
            case NntzAngelNet.A_TOGGLE_ABILITY -> {
                if (arg >= 0 && arg < NntzAngelData.ABILITIES.length) NntzAngelData.setAutoMask(p, NntzAngelData.autoMask(p) ^ (1 << arg));
            }
            case NntzAngelNet.A_CAST -> {
                if (arg >= 0 && arg < NntzAngelData.ABILITIES.length) castManual(p, NntzAngelData.ABILITIES[arg]);
            }
            default -> { }
        }
        NntzAngelNet.send(p, stateOf(p));
    }

    // ---------------------------------------------------------------- prayer
    private static void pray(ServerPlayer p) {
        long now = gt(p);
        ServerLevel level = p.serverLevel();
        if (!NntzAngelData.prayed(p)) {
            NntzAngelData.setPrayed(p, true);
            NntzAngelData.setUntil(p, "pray_until", now + NntzAngelConfig.prayerCooldownTicks());
            applyBlessing(p, 0, 20 * 30);
            level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 1.0F, 1.5F);
            msg(p, "angel_first_prayer"); // she is not summoned: she is simply watching over you from now on
            banishHorrors(p);
            return;
        }
        long left = NntzAngelData.until(p, "pray_until") - now;
        if (!p.isCreative() && left > 0) {
            msg(p, "angel_pray_wait", (int) Math.ceil(left / 20.0D));
            return;
        }
        int bond = NntzAngelData.level(p);
        applyBlessing(p, bond, 20 * (60 + 30 * bond));
        NntzAngelData.setUntil(p, "pray_until", now + NntzAngelConfig.prayerCooldownTicks());
        level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 1.2F, 1.0F);
        msg(p, "angel_prayer");
        banishHorrors(p);
        gainBond(p, 8);
    }

    /** Biblical mode only: a prayer makes the entities of {@code prayBanishEntities} (horror mobs of other mods) disappear around the player. */
    private static void banishHorrors(ServerPlayer p) {
        if (!NntzConfig.biblicalEnabled() || NntzAngelConfig.prayBanishList().isBlank()) return;
        ServerLevel level = p.serverLevel();
        double r = NntzAngelConfig.prayBanishRadius();
        int count = 0;
        for (Entity e : level.getEntities((Entity) null, p.getBoundingBox().inflate(r), x -> true)) {
            if (e == p || e instanceof Player || e instanceof NntzEntity || e.isRemoved()) continue;
            if (e.distanceToSqr(p) > r * r) continue;
            if (!NntzAngelConfig.banishes(BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).toString())) continue;
            if (NntzErase.isProtected(e)) continue;
            level.sendParticles(ParticleTypes.END_ROD, e.getX(), e.getY() + e.getBbHeight() * 0.5D, e.getZ(), 20, 0.3D, e.getBbHeight() * 0.4D, 0.3D, 0.08D);
            e.discard();
            if (!e.isRemoved()) NntzErase.request(e, NntzConfig.eraseMode(), p); // it refused the plain discard
            count++;
        }
        if (count > 0) {
            level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.BEACON_DEACTIVATE, SoundSource.PLAYERS, 1.0F, 1.6F);
            msg(p, "angel_pray_banish", count);
        }
    }

    private static void unlock(ServerPlayer p) {
        if (NntzAngelData.archangelUnlocked(p)) return;
        int need = NntzAngelConfig.unlockLevel();
        if (!p.isCreative() && p.experienceLevel < need) {
            msg(p, "angel_unlock_need", need);
            return;
        }
        if (!p.isCreative() && NntzAngelConfig.unlockCost() > 0) p.giveExperienceLevels(-NntzAngelConfig.unlockCost());
        NntzAngelData.setArchangelUnlocked(p, true);
        NntzAngelData.chooseArchangel(p, true);
        dismissNow(p, true);
        msg(p, "angel_unlocked");
        p.serverLevel().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.TOTEM_USE, SoundSource.PLAYERS, 1.0F, 1.2F);
        p.serverLevel().sendParticles(ParticleTypes.END_ROD, p.getX(), p.getY() + 1.0D, p.getZ(), 60, 0.6D, 1.0D, 0.6D, 0.2D);
    }

    // ---------------------------------------------------------------- summon / dismiss
    private static void summon(ServerPlayer p) {
        boolean creative = p.isCreative();
        if (!NntzAngelData.prayed(p) && !creative) {
            msg(p, "angel_need_prayer");
            return;
        }
        Session s = session(p);
        NntzEntity here = liveAngel(p, s);
        if (here != null) { // already here: she stays at your side
            s.mode = Mode.SUMMONED;
            here.setGuardianFollow(true);
            setSummonStay(p, s);
            msg(p, "angel_here");
            return;
        }
        long now = gt(p);
        if (!NntzAngelData.servant(p) && NntzAngelConfig.canRefuse() && !creative) {
            if (now < s.summonRetry) {
                msg(p, "angel_not_answering");
                return;
            }
            if (p.getRandom().nextDouble() > acceptChance(p)) { // she does not always come
                s.summonRetry = now + 600L;
                msg(p, "angel_refuses");
                p.serverLevel().sendParticles(ParticleTypes.END_ROD, p.getX(), p.getY() + 2.5D, p.getZ(), 6, 0.3D, 0.2D, 0.3D, 0.01D);
                return;
            }
        }
        NntzEntity a = manifest(p, Mode.SUMMONED, null);
        if (a != null) setSummonStay(p, s);
        msg(p, a == null ? "angel_failed" : "angel_arrives");
    }

    /** She stays for a time that depends on the bond level (config {@code summonStaySeconds}); at level 5 forever, or {@code maxBondStaySeconds}. */
    private static void setSummonStay(ServerPlayer p, Session s) {
        long ticks = NntzAngelConfig.summonStayTicks(NntzAngelData.level(p));
        s.leaveAt = ticks < 0 ? Long.MAX_VALUE : gt(p) + ticks;
    }

    private static void dismissRequest(ServerPlayer p) {
        Session s = session(p);
        if (liveAngel(p, s) == null) {
            msg(p, "angel_not_here");
            return;
        }
        if (!NntzAngelData.servant(p) && NntzAngelConfig.canRefuse() && !p.isCreative() && inDanger(p) && p.getRandom().nextDouble() < 0.8D) {
            msg(p, "angel_stays"); // a guardian does not leave you in danger just because you asked
            return;
        }
        dismissNow(p, false);
        msg(p, "angel_leaves");
    }

    // ================================================================================================ appearing and leaving
    private static NntzEntity manifest(ServerPlayer p, Mode mode, Vec3 threatPos) {
        Session s = session(p);
        ServerLevel level = p.serverLevel();
        NntzEntity angel = liveAngel(p, s);
        if (angel != null) {
            if (mode == Mode.SUMMONED) {
                s.mode = Mode.SUMMONED;
                angel.setGuardianFollow(true);
            }
            if (angel.distanceToSqr(p) > 9.0D) teleportAngel(angel, p, threatPos);
            return angel;
        }
        EntityType<NntzEntity> type = NntzMod.mobType(NntzAngelData.variant(p));
        if (type == null) return null;
        NntzEntity a = type.create(level);
        if (a == null) return null;
        Vec3 spot = arrivalSpot(p, threatPos, type);
        float yaw = yawTo(spot, threatPos != null ? threatPos : p.position());
        a.moveTo(spot.x, spot.y, spot.z, yaw, 0.0F);
        a.setYHeadRot(yaw);
        a.setSummoner(p, -1);
        a.setGuardianAngel(mode == Mode.SUMMONED);
        s.angelId = a.getUUID();
        s.mode = mode;
        s.dangerSeen = gt(p);
        s.leaveAt = gt(p) + stay(NntzAngelData.level(p));
        level.addFreshEntity(a);
        burst(level, spot, a.getBbHeight());
        return a;
    }

    private static void teleportAngel(NntzEntity angel, ServerPlayer p, Vec3 threatPos) {
        if (!(angel.level() instanceof ServerLevel level)) return;
        burst(level, angel.position(), angel.getBbHeight()); // she vanishes from where she was...
        Vec3 spot = arrivalSpot(p, threatPos, angel.getType());
        angel.getNavigation().stop();
        angel.setDeltaMovement(Vec3.ZERO);
        float yaw = yawTo(spot, threatPos != null ? threatPos : p.position());
        angel.moveTo(spot.x, spot.y, spot.z, yaw, 0.0F);
        angel.setYHeadRot(yaw);
        angel.fallDistance = 0.0F;
        burst(level, spot, angel.getBbHeight()); // ...and is suddenly at your side
    }

    private static void dismissNow(ServerPlayer p, boolean silent) {
        Session s = SESSIONS.get(p.getUUID());
        if (s == null || s.angelId == null) return;
        NntzEntity a = findAngel(p, s);
        s.angelId = null;
        if (a != null && !a.isRemoved()) {
            if (!silent && a.level() instanceof ServerLevel l) burst(l, a.position(), a.getBbHeight());
            a.removeInternally();
        }
    }

    /** Called by an angel entity every second: one that no session knows about (loaded from disk, owner gone) is sent home. */
    public static void validate(NntzEntity e) {
        if (!(e.level() instanceof ServerLevel)) return;
        UUID owner = e.summonerUuid();
        Session s = owner == null ? null : SESSIONS.get(owner);
        if (s == null || !e.getUUID().equals(s.angelId)) e.removeInternally();
    }

    private static void burst(ServerLevel level, Vec3 pos, double height) {
        level.sendParticles(ParticleTypes.END_ROD, pos.x, pos.y + height * 0.5D, pos.z, 40, 0.5D, height * 0.5D, 0.5D, 0.15D);
        level.sendParticles(ParticleTypes.FLASH, pos.x, pos.y + height * 0.5D, pos.z, 1, 0.0D, 0.0D, 0.0D, 0.0D);
        level.playSound(null, pos.x, pos.y, pos.z, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 1.6F, 1.3F);
        level.playSound(null, pos.x, pos.y, pos.z, SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 0.8F, 1.7F);
    }

    private static float yawTo(Vec3 from, Vec3 to) {
        return (float) (Mth.atan2(to.z - from.z, to.x - from.x) * 180.0D / Math.PI) - 90.0F;
    }

    /**
     * Where she appears: first choice is right in front of the player on the side of the threat (so she steps between you and it),
     * then around the player. Falls back to the player's own spot when the room is too tight (she can overlap you).
     */
    private static Vec3 arrivalSpot(ServerPlayer p, Vec3 threat, EntityType<?> type) {
        ServerLevel level = p.serverLevel();
        Vec3 base = p.position();
        Vec3 dir = threat != null ? new Vec3(threat.x - base.x, 0.0D, threat.z - base.z) : new Vec3(-Math.sin(Math.toRadians(p.getYRot())), 0.0D, Math.cos(Math.toRadians(p.getYRot())));
        if (dir.lengthSqr() < 1.0E-4D) dir = new Vec3(0.0D, 0.0D, 1.0D);
        dir = dir.normalize();
        EntityDimensions dims = type.getDimensions();
        double hw = dims.width * 0.5D;
        double[] radii = {1.3D, 1.9D, 0.9D};
        for (double r : radii) {
            for (int i = 0; i < 8; i++) {
                double ang = i * Math.PI / 4.0D;
                double rx = dir.x * Math.cos(ang) - dir.z * Math.sin(ang);
                double rz = dir.x * Math.sin(ang) + dir.z * Math.cos(ang);
                double x = base.x + rx * r;
                double z = base.z + rz * r;
                for (int dy : new int[]{0, 1, -1}) {
                    double y = base.y + dy;
                    AABB box = new AABB(x - hw, y, z - hw, x + hw, y + dims.height, z + hw);
                    if (!level.noCollision(box) || level.containsAnyLiquid(box)) continue;
                    if (!level.noCollision(box.move(0.0D, -0.6D, 0.0D)) || type == NntzMod.mobType(NntzAngelData.FURRIEL) || type == NntzMod.mobType(NntzAngelData.FURRIEL_END)) {
                        return new Vec3(x, y, z); // solid ground below, or she is a flyer (both angels are)
                    }
                }
            }
        }
        return base;
    }

    // ================================================================================================ blessings
    static void applyBlessing(ServerPlayer p, int bond, int ticks) {
        p.addEffect(new MobEffectInstance(MobEffects.REGENERATION, ticks, bond >= 3 ? 1 : 0));
        if (bond >= 1) p.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, ticks, bond >= 4 ? 1 : 0));
        if (bond >= 2) {
            p.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, ticks, bond >= 4 ? 1 : 0));
            p.clearFire();
        }
        if (bond >= 4) p.addEffect(new MobEffectInstance(MobEffects.DAMAGE_BOOST, ticks, 0));
        purge(p); // a blessing always cleanses the negative effects
        p.serverLevel().sendParticles(ParticleTypes.END_ROD, p.getX(), p.getY() + 1.0D, p.getZ(), 24, 0.5D, 0.9D, 0.5D, 0.05D);
    }

    private static void purge(ServerPlayer p) {
        for (MobEffectInstance e : new ArrayList<>(p.getActiveEffects())) {
            if (e.getEffect().getCategory() == MobEffectCategory.HARMFUL) p.removeEffect(e.getEffect());
        }
    }

    // ================================================================================================ damage: catching and taking hits
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDamage(LivingDamageEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || p.level().isClientSide) return;
        if (!NntzAngelConfig.enabled() || p.isCreative() || p.isSpectator()) return;
        DamageSource src = event.getSource();
        if (src.is(DamageTypes.GENERIC_KILL) || src.is(DamageTypes.FELL_OUT_OF_WORLD)) return; // /kill and the void (see voidCheck)
        float amt = event.getAmount();
        if (amt <= 0.0F) return;
        Session s = session(p);
        long now = gt(p);
        if (now - s.lastHitTick > 120L) s.maxHit = 0.0F;
        s.maxHit = Math.max(s.maxHit, amt);
        s.lastHitTick = now;
        if (!acts(p)) return;

        int bond = NntzAngelData.level(p);
        float effective = p.getHealth() + p.getAbsorptionAmount();
        Entity attacker = src.getEntity() != null ? src.getEntity() : src.getDirectEntity();
        Vec3 from = attacker != null ? attacker.position() : src.getSourcePosition();

        // bond >= redirectMinBond: she takes redirectPercent of the hit in your place
        if (bond >= NntzAngelConfig.redirectMinBond() && NntzAngelConfig.redirectPercent() > 0
                && attacker instanceof LivingEntity foe && isThreat(p, foe)) {
            NntzEntity angel = liveAngel(p, s);
            if (angel == null && now >= s.nextAppear && (amt >= p.getMaxHealth() * 0.30F || isStrong(p, foe))) {
                angel = manifest(p, Mode.INTERVENE, from); // she was not there: she steps in now (on her own cooldown)
                if (angel != null) {
                    s.nextAppear = now + appearCooldown(bond);
                    s.leaveAt = now + stay(bond);
                    gainBond(p, 2);
                }
            }
            if (angel != null) {
                float portion = amt * NntzAngelConfig.redirectPercent() / 100.0F;
                if (angel.getHealth() > portion) {
                    redirectHit(p, angel, src, foe, portion);
                    amt -= portion;
                    if (amt <= 0.001F) { // everything went to her
                        event.setCanceled(true);
                        return;
                    }
                    event.setAmount(amt);
                    effective = p.getHealth() + p.getAbsorptionAmount();
                }
            }
        }
        if (amt >= effective && now >= NntzAngelData.until(p, "fatal_until")) { // what is left would still kill the player
            catchPlayer(event, p, s, src, attacker, from, amt, bond);
        }
    }

    /** She takes {@code portion} of a hit that was meant for the player. */
    private static void redirectHit(ServerPlayer p, NntzEntity angel, DamageSource src, LivingEntity foe, float portion) {
        angel.invulnerableTime = 0;
        angel.hurt(src, portion);
        angel.setTarget(foe);
        ServerLevel level = p.serverLevel();
        level.sendParticles(ParticleTypes.END_ROD, p.getX(), p.getY() + 1.0D, p.getZ(), 18, 0.4D, 0.7D, 0.4D, 0.12D);
        level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.SHIELD_BLOCK, SoundSource.PLAYERS, 1.0F, 1.4F);
        msg(p, "angel_shields");
    }

    /**
     * Runs before the damage is worked out: (1) nothing hurts the player while the post-save invulnerability lasts, (2) with
     * redirectPercent = 100 and the angel standing next to the player, the hit never lands at all (no damage, no knockback, no hurt
     * animation) and she takes it. Lower percentages are handled in {@link #onDamage}, after armor.
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onAttack(LivingAttackEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || p.level().isClientSide || !NntzAngelConfig.enabled()) return;
        if (p.isCreative() || p.isSpectator()) return;
        DamageSource src = event.getSource();
        if (src.is(DamageTypes.GENERIC_KILL) || src.is(DamageTypes.FELL_OUT_OF_WORLD) || src.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) return;
        Session s = SESSIONS.get(p.getUUID());
        if (s == null) return;
        long now = gt(p);
        if (now < s.invulUntil) {
            event.setCanceled(true);
            return;
        }
        if (NntzAngelConfig.redirectPercent() < 100 || !acts(p) || NntzAngelData.level(p) < NntzAngelConfig.redirectMinBond()) return;
        Entity attacker = src.getEntity() != null ? src.getEntity() : src.getDirectEntity();
        if (!(attacker instanceof LivingEntity foe) || !isThreat(p, foe)) return;
        NntzEntity angel = liveAngel(p, s);
        float amt = event.getAmount();
        if (angel == null || amt <= 0.0F || angel.getHealth() <= amt || attacker == angel) return;
        event.setCanceled(true);
        redirectHit(p, angel, src, foe, amt);
    }

    private static void catchPlayer(LivingDamageEvent event, ServerPlayer p, Session s, DamageSource src, Entity attacker, Vec3 from, float amt, int bond) {
        long now = gt(p);
        ServerLevel level = p.serverLevel();
        boolean wasSummoned = s.mode == Mode.SUMMONED && liveAngel(p, s) != null;
        NntzEntity angel = manifest(p, wasSummoned ? Mode.SUMMONED : Mode.INTERVENE, from); // she teleports to you: she really catches you
        event.setCanceled(true);
        if (angel != null && attacker instanceof LivingEntity foe && isThreat(p, foe)) {
            if (bond >= NntzAngelConfig.redirectMinBond() && angel.getHealth() > amt) {
                angel.invulnerableTime = 0;
                angel.hurt(src, amt); // she takes the blow
            }
            angel.setTarget(foe);
        }
        // the rescue itself
        p.setHealth(Math.max(p.getHealth(), p.getMaxHealth() * (0.25F + 0.05F * bond)));
        p.invulnerableTime = Math.max(p.invulnerableTime, 40);
        p.clearFire();
        p.setAirSupply(p.getMaxAirSupply());
        purge(p);
        if (src.is(DamageTypes.FALL)) {
            p.fallDistance = 0.0F;
            p.setDeltaMovement(Vec3.ZERO);
            p.hurtMarked = true;
        }
        if (src.is(DamageTypes.STARVE)) p.getFoodData().setFoodLevel(Math.max(p.getFoodData().getFoodLevel(), 8));
        applyBlessing(p, bond, 20 * (8 + 2 * bond));
        level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.TOTEM_USE, SoundSource.PLAYERS, 0.9F, 1.3F);
        level.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, p.getX(), p.getY() + 1.0D, p.getZ(), 40, 0.5D, 0.9D, 0.5D, 0.3D);
        NntzAngelData.setUntil(p, "fatal_until", now + fatalCooldown(bond));
        s.invulUntil = now + NntzAngelConfig.saveInvulnerableTicks(); // no more hits for a while (config)
        s.nextAppear = Math.max(s.nextAppear, now + 200L);
        s.leaveAt = Math.max(s.leaveAt, now + stay(bond));
        s.dangerSeen = now;
        gainBond(p, 10);
        msg(p, "angel_caught");
    }

    /** Falling into the void: she catches you and puts you back where you last stood safely. */
    private static void voidCheck(ServerPlayer p, Session s) {
        ServerLevel level = p.serverLevel();
        if (p.getY() >= level.getMinBuildHeight() - 10 || p.isCreative() || p.isSpectator() || !acts(p)) return;
        long now = gt(p);
        if (now < NntzAngelData.until(p, "fatal_until")) return;
        int bond = NntzAngelData.level(p);
        Vec3 to;
        if (s.safe != null && level.dimension().equals(s.safeDim)) {
            to = s.safe;
        } else if (level.dimensionType().hasCeiling()) {
            BlockPos sp = level.getSharedSpawnPos();
            to = new Vec3(sp.getX() + 0.5D, sp.getY(), sp.getZ() + 0.5D);
        } else {
            int x = Mth.floor(p.getX());
            int z = Mth.floor(p.getZ());
            to = new Vec3(x + 0.5D, level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) + 0.2D, z + 0.5D);
        }
        burst(level, p.position(), p.getBbHeight()); // the flash where she grabs you
        p.fallDistance = 0.0F;
        p.setDeltaMovement(Vec3.ZERO);
        p.connection.teleport(to.x, to.y + 0.1D, to.z, p.getYRot(), p.getXRot());
        p.fallDistance = 0.0F;
        boolean wasSummoned = s.mode == Mode.SUMMONED && liveAngel(p, s) != null;
        manifest(p, wasSummoned ? Mode.SUMMONED : Mode.INTERVENE, null);
        applyBlessing(p, bond, 20 * (8 + 2 * bond));
        p.invulnerableTime = Math.max(p.invulnerableTime, 40);
        NntzAngelData.setUntil(p, "fatal_until", now + fatalCooldown(bond));
        s.invulUntil = now + NntzAngelConfig.saveInvulnerableTicks();
        s.leaveAt = Math.max(s.leaveAt, now + stay(bond));
        s.dangerSeen = now;
        gainBond(p, 10);
        msg(p, "angel_caught_void");
    }

    // ================================================================================================ critical moments
    private static void dangerCheck(ServerPlayer p, Session s) {
        if (!acts(p)) return;
        int bond = NntzAngelData.level(p);
        if (bond < 1) return; // level 0: she only ever catches a fatal blow
        long now = gt(p);
        List<Mob> targeting = targetingMe(p, 24.0D);
        float effective = p.getHealth() + p.getAbsorptionAmount();
        boolean strongNear = false;
        for (Mob m : targeting) {
            if (m.distanceToSqr(p) < 16.0D * 16.0D && isStrong(p, m)) {
                strongNear = true;
                break;
            }
        }
        double hitsToDie = (now - s.lastHitTick < 120L && s.maxHit > 0.0F) ? effective / s.maxHit : 99.0D;
        boolean critical = effective <= p.getMaxHealth() * CRITICAL_HEALTH_PCT[bond] / 100.0F
                || targeting.size() >= CRITICAL_CROWD[bond]
                || (CRITICAL_HITS[bond] > 0.0D && hitsToDie <= CRITICAL_HITS[bond])
                || (bond >= 3 && strongNear);
        if (liveAngel(p, s) != null) {
            if (critical || !targeting.isEmpty()) s.dangerSeen = now;
            return;
        }
        if (!critical || now < s.nextAppear) return;
        LivingEntity focus = pickFocus(p, targeting);
        Vec3 from = focus != null ? focus.position() : null;
        NntzEntity a = manifest(p, Mode.INTERVENE, from);
        if (a == null) return;
        s.nextAppear = now + appearCooldown(bond);
        s.leaveAt = now + stay(bond);
        s.dangerSeen = now;
        if (focus != null) a.setTarget(focus);
        p.heal(p.getMaxHealth() * (0.15F + 0.05F * bond));
        applyBlessing(p, bond, 20 * (10 + 3 * bond));
        gainBond(p, 2);
        msg(p, "angel_appears");
    }

    /** Who she attacks first: whatever just hurt the player, else the strongest monster that has the player as its target, else the nearest monster. */
    private static LivingEntity pickFocus(ServerPlayer p, List<Mob> targeting) {
        LivingEntity hurter = p.getLastHurtByMob();
        if (hurter != null && hurter.isAlive() && p.tickCount - p.getLastHurtByMobTimestamp() < 200 && isThreat(p, hurter)) return hurter;
        Mob best = null;
        double bestScore = -Double.MAX_VALUE;
        for (Mob m : targeting) {
            double score = m.getMaxHealth() - m.distanceToSqr(p) * 0.01D;
            if (score > bestScore) {
                bestScore = score;
                best = m;
            }
        }
        if (best != null) return best;
        Mob nearest = null;
        double nd = Double.MAX_VALUE;
        for (Mob m : p.level().getEntitiesOfClass(Mob.class, p.getBoundingBox().inflate(14.0D), m -> m instanceof Enemy && isThreat(p, m))) {
            double d = m.distanceToSqr(p);
            if (d < nd) {
                nd = d;
                nearest = m;
            }
        }
        return nearest;
    }

    // ================================================================================================ per-tick work
    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer p) || !NntzAngelConfig.enabled()) return;
        int t = p.tickCount;
        Session s = SESSIONS.get(p.getUUID());
        if (s == null) {
            if (t % 20 != 0 || !NntzAngelData.prayed(p)) return; // nothing to do for players who never prayed
            s = session(p);
        }
        if (t % 2 == 0) voidCheck(p, s);
        if (t % 20 == 0) trackSafeSpot(p, s);
        if (t % 5 == 0 && s.angelId != null) tickAngel(p, s);
        if (t % 10 == 0) dangerCheck(p, s);
        if (t % 12000 == 0 && NntzAngelData.prayed(p)) gainBond(p, 3); // time spent together
    }

    private static void trackSafeSpot(ServerPlayer p, Session s) {
        ServerLevel level = p.serverLevel();
        if (p.onGround() && !p.isInWater() && !p.isInLava() && !p.isOnFire() && p.getY() > level.getMinBuildHeight() + 2) {
            s.safe = p.position();
            s.safeDim = level.dimension();
        }
    }

    private static void tickAngel(ServerPlayer p, Session s) {
        NntzEntity a = findAngel(p, s);
        if (a == null || a.isRemoved()) {
            s.angelId = null;
            return;
        }
        if (!a.isAlive()) { // she fell protecting you
            s.angelId = null;
            s.nextAppear = gt(p) + 6000L;
            msg(p, "angel_fell");
            return;
        }
        if (a.level() != p.level()) { // you changed dimension
            dismissNow(p, true);
            return;
        }
        long now = gt(p);
        int bond = NntzAngelData.level(p);
        List<Mob> targeting = targetingMe(p, 24.0D);
        boolean danger = !targeting.isEmpty() || p.getHealth() < p.getMaxHealth() * 0.5F;
        if (danger) s.dangerSeen = now;

        // fight: the one that hurts you first, then whatever has you as a target
        LivingEntity focus = pickFocus(p, targeting);
        if (focus != null && a.getTarget() != focus) a.setTarget(focus);

        // she teleports to you when she cannot reach the fight from where she stands (inside a house, far away...)
        double d2 = a.distanceToSqr(p);
        if (now >= s.nextTeleport && ((focus != null && (d2 > 14.0D * 14.0D || (d2 > 36.0D && !a.hasLineOfSight(p))))
                || (s.mode == Mode.INTERVENE && d2 > 20.0D * 20.0D))) {
            s.nextTeleport = now + 40L;
            teleportAngel(a, p, focus != null ? focus.position() : null);
        }

        // her presence soothes you
        if (p.tickCount % 40 == 0 && p.getHealth() < p.getMaxHealth()) p.heal(p.getMaxHealth() * 0.02F * (1 + bond));

        if (!NntzAngelData.servant(p)) useAutoAbilities(p, a, targeting, focus, now, bond);

        // a summoned angel leaves when her time is up (bond level decides), unless you are still in danger
        if (s.mode == Mode.SUMMONED && s.leaveAt != Long.MAX_VALUE && now >= s.leaveAt && now - s.dangerSeen > 100L) {
            dismissNow(p, false);
            msg(p, "angel_leaves");
            return;
        }
        // an intervention ends when the danger is over
        if (s.mode == Mode.INTERVENE) {
            if (danger) s.leaveAt = Math.max(s.leaveAt, now + 100L);
            if (now >= s.leaveAt && now - s.dangerSeen > 100L) dismissNow(p, false);
        }
    }

    // ================================================================================================ abilities
    private static void useAutoAbilities(ServerPlayer p, NntzEntity a, List<Mob> targeting, LivingEntity focus, long now, int bond) {
        if (!NntzAngelData.auto(p)) return;
        int mask = NntzAngelData.autoMask(p);
        float frac = (p.getHealth() + p.getAbsorptionAmount()) / p.getMaxHealth();
        int n = targeting.size();
        boolean strong = focus != null && isStrong(p, focus);
        for (NntzAngelData.Ability ab : NntzAngelData.ABILITIES) {
            if ((mask & (1 << ab.ordinal())) == 0 || bond < ab.minBond || !has(a.def(), ab)) continue;
            if (now < NntzAngelData.until(p, NntzAngelData.cooldownKey(ab))) continue;
            boolean go = switch (ab) {
                case HEAL -> frac < 0.5F;
                case BLESS -> n >= 2 || frac < 0.6F;
                case BARRIER -> n >= 4 || (strong && frac < 0.6F);
                case PILLAR -> focus != null && (strong || n >= 3) && a.distanceToSqr(focus) < 28.0D * 28.0D;
                case CIRCLE -> focus != null && (n >= 6 || (strong && frac < 0.4F)) && a.distanceToSqr(focus) < 30.0D * 30.0D;
                case ARK -> n >= 3 && focus != null && p.distanceToSqr(focus) < 14.0D * 14.0D;
            };
            if (go && execute(p, a, ab, focus)) return; // one ability per pass
        }
    }

    private static void castManual(ServerPlayer p, NntzAngelData.Ability ab) {
        boolean creative = p.isCreative();
        if (!NntzAngelData.prayed(p) && !creative) {
            msg(p, "angel_need_prayer");
            return;
        }
        int bond = NntzAngelData.level(p);
        NntzEntityDef def = defOf(NntzAngelData.variant(p));
        if (!has(def, ab)) return;
        if (bond < ab.minBond && !creative) {
            msg(p, "angel_locked_bond", ab.minBond);
            return;
        }
        long now = gt(p);
        long left = NntzAngelData.until(p, NntzAngelData.cooldownKey(ab)) - now;
        if (left > 0 && !creative) {
            msg(p, "angel_cooldown", (int) Math.ceil(left / 20.0D));
            return;
        }
        Session s = session(p);
        NntzEntity a = liveAngel(p, s);
        if (!ab.remote && a == null) { // she has to come first, and she may not want to
            if (!NntzAngelData.servant(p) && NntzAngelConfig.canRefuse() && !creative && p.getRandom().nextDouble() > acceptChance(p)) {
                msg(p, "angel_refuses");
                return;
            }
            a = manifest(p, Mode.INTERVENE, null);
            if (a == null) {
                msg(p, "angel_failed");
                return;
            }
        }
        LivingEntity focus = a != null ? a.getTarget() : null;
        if (focus == null || !focus.isAlive()) {
            focus = pickFocus(p, targetingMe(p, 24.0D));
        }
        boolean needsTarget = ab == NntzAngelData.Ability.PILLAR || ab == NntzAngelData.Ability.CIRCLE;
        if (needsTarget && focus == null) {
            msg(p, "angel_no_target");
            return;
        }
        if (a != null && focus != null) a.setTarget(focus);
        if (!execute(p, a, ab, focus)) {
            msg(p, "angel_ability_failed");
            return;
        }
        if (a != null && s.mode == Mode.INTERVENE) {
            s.leaveAt = Math.max(s.leaveAt, now + stay(bond));
            s.dangerSeen = now;
        }
        msg(p, "angel_ability_used", Component.translatable("angel.nntz.ability." + ab.id));
    }

    /** Hostile things only: never the player, her allies or tamed pets. */
    private static Predicate<LivingEntity> hostiles(ServerPlayer p, NntzEntity a) {
        return e -> e != p && e != a && isThreat(p, e);
    }

    private static boolean execute(ServerPlayer p, NntzEntity a, NntzAngelData.Ability ab, LivingEntity focus) {
        ServerLevel level = p.serverLevel();
        long now = gt(p);
        int bond = NntzAngelData.level(p);
        float mult = a != null && a.def() != null ? (float) NntzConfig.mult(a.def().name(), NntzConfig.Stat.DAMAGE) : 1.0F;
        boolean ok;
        switch (ab) {
            case HEAL -> {
                p.heal(p.getMaxHealth() * (0.30F + 0.10F * bond));
                level.sendParticles(ParticleTypes.HEART, p.getX(), p.getY() + 1.2D, p.getZ(), 10, 0.5D, 0.6D, 0.5D, 0.02D);
                level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 1.2F, 1.5F);
                ok = true;
            }
            case BLESS -> {
                applyBlessing(p, bond, 20 * (30 + 10 * bond)); // cleanses negative effects too
                level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.BEACON_POWER_SELECT, SoundSource.PLAYERS, 1.0F, 1.4F);
                ok = true;
            }
            case BARRIER -> ok = NntzHolyBarrier.raiseForGuardian(p, NntzAngelConfig.barrierTicks());
            case PILLAR -> {
                ok = a != null && focus != null;
                if (ok) NntzSkills.start(NntzSkills.Type.JUDGMENT_PILLAR, level, a, focus.position(), mult, hostiles(p, a));
            }
            case CIRCLE -> {
                ok = a != null && focus != null;
                if (ok) CIRCLES.add(new Circle(level, p, a.getUUID(), focus.position(), (float) (NntzLightCircle.DAMAGE * mult)));
            }
            case ARK -> {
                ok = a != null;
                if (ok) NntzHolyArk.cast(level, a, p.position(), (float) (NntzHolyArk.PULSE_DAMAGE * mult), hostiles(p, a));
            }
            default -> ok = false;
        }
        if (ok) NntzAngelData.setUntil(p, NntzAngelData.cooldownKey(ab), now + abilityCooldown(ab, bond));
        return ok;
    }

    // ---------------------------------------------------------------- Circle of Light, cast by an angel (the shared one erases everything: this one only hurts hostiles)
    private static final class Circle {
        final ServerLevel level;
        final ServerPlayer owner;
        final UUID angel;
        final Vec3 center;
        final float damage;
        int charge;

        Circle(ServerLevel level, ServerPlayer owner, UUID angel, Vec3 center, float damage) {
            this.level = level;
            this.owner = owner;
            this.angel = angel;
            this.center = center;
            this.damage = damage;
        }
    }

    private static final List<Circle> CIRCLES = new ArrayList<>();

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || CIRCLES.isEmpty()) return;
        for (Iterator<Circle> it = CIRCLES.iterator(); it.hasNext(); ) {
            Circle c = it.next();
            if (c.owner.isRemoved() || !c.owner.isAlive() || c.owner.level() != c.level) {
                it.remove();
                continue;
            }
            c.charge++;
            if (c.charge < NntzLightCircle.CHARGE_TICKS) {
                NntzLightCircle.tick(c.level, c.center, c.charge);
                continue;
            }
            Entity e = c.level.getEntity(c.angel);
            NntzEntity angel = e instanceof NntzEntity n && n.isAlive() ? n : null;
            LivingEntity caster = angel != null ? angel : c.owner;
            NntzLightCircle.strike(c.level, caster, c.center, c.damage, hostiles(c.owner, angel));
            it.remove();
        }
    }

    // ================================================================================================ lifecycle
    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        LivingEntity victim = event.getEntity();
        if (victim.level().isClientSide) return;
        if (victim instanceof ServerPlayer p) {
            dismissNow(p, true);
            SESSIONS.remove(p.getUUID());
            return;
        }
        // a kill by her makes the bond grow a little
        if (event.getSource().getEntity() instanceof NntzEntity n && n.isGuardianAngel() && n.summonerUuid() != null
                && victim.getMaxHealth() >= 20.0F && n.level() instanceof ServerLevel sl
                && sl.getPlayerByUUID(n.summonerUuid()) instanceof ServerPlayer owner) {
            NntzAngelData.addBond(owner, 1);
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            dismissNow(p, true);
            SESSIONS.remove(p.getUUID());
        }
    }

    @SubscribeEvent
    public static void onDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) dismissNow(p, true);
    }

    @SubscribeEvent
    public static void onClone(PlayerEvent.Clone event) {
        NntzAngelData.copy(event.getOriginal(), event.getEntity()); // the bond survives death
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        SESSIONS.clear();
        CIRCLES.clear();
    }
}

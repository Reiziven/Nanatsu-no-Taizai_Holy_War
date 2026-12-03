package com.nanatsu.nntz;

import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingFallEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Guardian angel: a being that protects players who are NOT in a transformation (the powerless are the ones who need her).
 * A transformed player has no use for her: she withdraws when you transform and returns when you change back.
 * <p>
 * Three creeds, each an angel of the pack with its own gifts (all of them share the first five):
 * <ul>
 *   <li><b>Aegis</b>: she absorbs a share of every hit you take.</li>
 *   <li><b>Featherfall</b>: she catches you in long falls.</li>
 *   <li><b>Void Grasping</b>: if you fall out of the world she carries you back to the last solid ground you stood on.</li>
 *   <li><b>Divine Intervention</b>: a blow that would kill you is cancelled (once every ten minutes): you keep a sliver of life, a
 *       shield, regeneration and your attackers are thrown back. Devotion shortens the wait.</li>
 *   <li><b>Mending</b>: out of combat she slowly heals you.</li>
 *   <li><b>Seraph of Mercy</b> (Furriel): double mending, washes away curses, feeds you with manna when you are starving.</li>
 *   <li><b>Cherub of Vigilance</b> (the angel): stronger aegis, retribution against what hits you, senses and reveals hunters.</li>
 *   <li><b>Warden of Valor</b> (the guardian): fights beside you, double retribution, a surge of strength after an intervention.</li>
 * </ul>
 * <b>Devotion</b> grows with the time she watches over you and with every time she saves you; it makes all of the above stronger.
 * {@code /guardian pray} is a once-in-a-while full blessing.
 */
@Mod.EventBusSubscriber(modid = NntzMod.MODID)
public final class NntzGuardianAngel {
    private NntzGuardianAngel() {}

    public enum Creed {
        SERAPH("seraph", "furriel", "Seraph of Mercy", "Mends you twice as fast, cleanses curses and feeds you manna.", 0.00D, 2.0F, 0.70F, 0.0F, true, true, false),
        CHERUB("cherub", "anjo", "Cherub of Vigilance", "Stronger aegis, smites what hits you and senses hunters.", 0.05D, 1.0F, 0.50F, 1.0F, false, false, true),
        WARDEN("warden", "guardiao", "Warden of Valor", "Fights beside you, double retribution and a surge of strength when she saves you.", 0.03D, 1.0F, 0.40F, 2.0F, false, false, false);

        public final String id;
        public final String entity;
        public final String title;
        public final String blurb;
        final double aegisBonus;
        final float mendMult;
        final float interventionHeal;
        final float retribMult;
        final boolean manna;
        final boolean cleansing;
        final boolean watchful;

        Creed(String id, String entity, String title, String blurb, double aegisBonus, float mendMult, float interventionHeal, float retribMult,
              boolean manna, boolean cleansing, boolean watchful) {
            this.id = id;
            this.entity = entity;
            this.title = title;
            this.blurb = blurb;
            this.aegisBonus = aegisBonus;
            this.mendMult = mendMult;
            this.interventionHeal = interventionHeal;
            this.retribMult = retribMult;
            this.manna = manna;
            this.cleansing = cleansing;
            this.watchful = watchful;
        }

        public static Creed byId(String id) {
            if (id == null) return null;
            for (Creed c : values()) if (c.id.equalsIgnoreCase(id)) return c;
            return null;
        }
    }

    private static final int[] THRESHOLDS = {0, 30, 120, 270, 480};
    private static final String[] RANKS = {"Watched over", "Looked after", "Companion", "Confidant", "Soulbound"};

    /** Devotion level 1..5. */
    public static int devotionLevel(int devotion) {
        int lvl = 1;
        for (int i = 1; i < THRESHOLDS.length; i++) if (devotion >= THRESHOLDS[i]) lvl = i + 1;
        return lvl;
    }

    // short-lived state, not saved (it only matters for a few seconds / minutes)
    private record Safe(ResourceKey<Level> dim, Vec3 pos) {}

    private static final Map<UUID, Safe> SAFE = new HashMap<>();
    private static final Map<UUID, Long> LAST_HURT = new HashMap<>();
    private static final Map<UUID, Long> RETRIBUTION = new HashMap<>();
    private static final Map<UUID, Long> VOID_NEXT = new HashMap<>();
    private static final Map<UUID, Long> FALL_NEXT = new HashMap<>();
    private static final Map<UUID, Long> MANNA_NEXT = new HashMap<>();
    private static final Map<UUID, Long> WARN_NEXT = new HashMap<>();
    private static final Set<UUID> WITHDRAWN = new HashSet<>();

    static void forget(UUID id) {
        SAFE.remove(id);
        LAST_HURT.remove(id);
        RETRIBUTION.remove(id);
        VOID_NEXT.remove(id);
        FALL_NEXT.remove(id);
        MANNA_NEXT.remove(id);
        WARN_NEXT.remove(id);
        WITHDRAWN.remove(id);
    }

    // ------------------------------------------------------------------------------------------------ protection context

    /** A player that is protected right now: guardian wanted, not transformed, and the angel is really in their world. */
    private record Ctx(NntzBondData.Guardian g, Creed creed, Entity angel) {}

    private static Ctx ctx(ServerPlayer p) {
        if (p.getServer() == null) return null;
        return ctx(p, NntzBondData.get(p.getServer()).peek(p.getUUID()));
    }

    private static Ctx ctx(ServerPlayer p, NntzBondData.Owner o) {
        if (o == null || !NntzBondConfig.GUARDIAN_ENABLED.get() || !p.isAlive() || NntzForms.current(p) != null || !o.guardian.want) return null;
        Creed c = Creed.byId(o.guardian.creed);
        if (c == null || o.guardian.entity == null) return null;
        Entity angel = p.serverLevel().getEntity(o.guardian.entity);
        if (angel == null || !angel.isAlive()) return null;
        return new Ctx(o.guardian, c, angel);
    }

    // ------------------------------------------------------------------------------------------------ upkeep

    /** Every second: keeps the angel in the world, withdraws her while the player is transformed, and gives the small gifts. */
    static void maintain(ServerPlayer p, NntzBondData data, NntzBondData.Owner o, long now) {
        NntzBondData.Guardian g = o.guardian;
        MinecraftServer server = p.getServer();
        Creed creed = Creed.byId(g.creed);
        Entity angel = NntzServants.find(server, g.entity);
        boolean on = NntzBondConfig.GUARDIAN_ENABLED.get() && creed != null && g.want && p.isAlive() && !p.isSpectator();
        if (!on) {
            if (angel != null) {
                NntzServants.remove(angel);
                g.entity = null;
                data.setDirty();
            }
            return;
        }
        if (NntzForms.current(p) != null) { // a transformed being does not need her
            if (angel != null) {
                NntzServants.remove(angel);
                g.entity = null;
                data.setDirty();
            }
            if (WITHDRAWN.add(p.getUUID())) {
                p.displayClientMessage(Component.literal("Your guardian veils herself: she protects only those without power. She waits for you.").withStyle(ChatFormatting.GRAY), false);
            }
            return;
        }
        if (WITHDRAWN.remove(p.getUUID())) {
            p.displayClientMessage(Component.literal("Your guardian returns to your side.").withStyle(ChatFormatting.GOLD), false);
        }
        if (angel != null && (!angel.isAlive() || angel.level() != p.level())) {
            NntzServants.remove(angel);
            angel = null;
        }
        if (angel == null) {
            spawnAngel(p, data, g, creed);
            return;
        }
        if (angel.distanceToSqr(p) > 24.0D * 24.0D) {
            Vec3 at = NntzServants.placeBehind(p);
            angel.moveTo(at.x, at.y, at.z);
        }
        gifts(p, data, g, creed, now);
    }

    private static void spawnAngel(ServerPlayer p, NntzBondData data, NntzBondData.Guardian g, Creed creed) {
        NntzEntity e = NntzServants.create(p, creed.entity, "guardian", 1, "follow");
        if (e == null) return;
        e.setInvulnerable(true);
        e.setCustomName(Component.literal(creed.title));
        g.entity = e.getUUID(); // registered before it joins the world, see NntzServants.onJoin
        if (p.serverLevel().addFreshEntity(e)) {
            NntzServants.burst(p.serverLevel(), e.position(), NntzServantDefs.Theme.HOLY);
        } else {
            g.entity = null;
        }
        data.setDirty();
    }

    private static void gifts(ServerPlayer p, NntzBondData data, NntzBondData.Guardian g, Creed c, long now) {
        UUID id = p.getUUID();
        int before = devotionLevel(g.devotion);
        if (p.tickCount % 1200 < 20) { // one point per minute under her protection
            g.devotion++;
            data.setDirty();
            if (devotionLevel(g.devotion) > before) {
                p.displayClientMessage(Component.literal("Your devotion deepens: " + RANKS[devotionLevel(g.devotion) - 1] + " (level " + devotionLevel(g.devotion) + ")").withStyle(ChatFormatting.GOLD), false);
            }
        }
        int lvl = devotionLevel(g.devotion);
        // mending: only while nothing hurt you for five seconds
        if (p.tickCount % 40 < 20 && p.getHealth() < p.getMaxHealth() && now - LAST_HURT.getOrDefault(id, -1000L) > 100L) {
            p.heal((0.5F + 0.25F * lvl) * c.mendMult);
        }
        if (c.cleansing && p.tickCount % 200 < 20) NntzServants.cleanse(p, false);
        if (c.manna && p.getFoodData().getFoodLevel() <= 6 && now >= MANNA_NEXT.getOrDefault(id, 0L)) {
            MANNA_NEXT.put(id, now + 6000L);
            p.getFoodData().eat(6, 0.6F);
            p.displayClientMessage(Component.literal("Your guardian feeds you with manna.").withStyle(ChatFormatting.GOLD), true);
        }
        if (c.watchful && p.tickCount % 100 < 20 && now >= WARN_NEXT.getOrDefault(id, 0L)) {
            List<Mob> hunters = p.level().getEntitiesOfClass(Mob.class, p.getBoundingBox().inflate(20.0D), m -> m instanceof Enemy && m.isAlive() && m.getTarget() == p);
            if (!hunters.isEmpty()) {
                WARN_NEXT.put(id, now + 300L);
                for (Mob m : hunters) m.addEffect(new MobEffectInstance(MobEffects.GLOWING, 100, 0, false, false));
                p.displayClientMessage(Component.literal("Your guardian senses " + hunters.size() + " hunter" + (hunters.size() == 1 ? "" : "s") + " near you.").withStyle(ChatFormatting.YELLOW), true);
            }
        }
    }

    /** Every quarter second: remembers solid ground and catches you if you fall out of the world. */
    static void fastTick(ServerPlayer p, NntzBondData.Owner o, long now) {
        Ctx c = ctx(p, o);
        if (c == null) return;
        ServerLevel level = p.serverLevel();
        UUID id = p.getUUID();
        if (p.onGround() && !p.isInWater() && !p.isInLava() && p.getY() > level.getMinBuildHeight() + 2) {
            SAFE.put(id, new Safe(level.dimension(), p.position()));
        }
        if (p.getY() >= level.getMinBuildHeight() - 16 || now < VOID_NEXT.getOrDefault(id, 0L)) return;
        VOID_NEXT.put(id, now + NntzBondConfig.VOID_COOLDOWN.get() * 20L);
        Safe s = SAFE.get(id);
        Vec3 to = s != null && s.dim().equals(level.dimension()) ? s.pos() : Vec3.atBottomCenterOf(level.getSharedSpawnPos()).add(0, 1, 0);
        p.connection.teleport(to.x, to.y, to.z, p.getYRot(), p.getXRot());
        p.fallDistance = 0.0F;
        p.setDeltaMovement(Vec3.ZERO);
        p.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 100, 0));
        p.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 100, 2));
        c.angel().moveTo(to.x + 1.0, to.y, to.z);
        level.sendParticles(ParticleTypes.END_ROD, to.x, to.y + 1.0, to.z, 40, 0.5, 1.0, 0.5, 0.1);
        level.playSound(null, to.x, to.y, to.z, SoundEvents.BEACON_POWER_SELECT, SoundSource.PLAYERS, 1.5F, 1.2F);
        p.displayClientMessage(Component.literal("Your guardian lifts you out of the void.").withStyle(ChatFormatting.GOLD), true);
    }

    // ------------------------------------------------------------------------------------------------ events

    /** Aegis (she takes a share of the hit) and retribution (she smites what hit you). */
    @SubscribeEvent
    public static void onHurt(LivingHurtEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || p.level().isClientSide) return;
        Ctx c = ctx(p);
        if (c == null) return;
        long now = NntzServants.gameTime(p.getServer());
        LAST_HURT.put(p.getUUID(), now);
        DamageSource src = event.getSource();
        if (src.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) return;
        int lvl = devotionLevel(c.g().devotion);
        if (!src.is(DamageTypeTags.BYPASSES_RESISTANCE)) {
            double cut = Math.min(0.45D, NntzBondConfig.GUARDIAN_AEGIS.get() + c.creed().aegisBonus + 0.015D * (lvl - 1));
            event.setAmount(event.getAmount() * (float) (1.0D - cut));
        }
        if (c.creed().retribMult > 0.0F && src.getEntity() instanceof LivingEntity attacker && attacker != p && attacker.isAlive()
                && !(attacker instanceof Player) && !NntzAllies.isAlly(attacker, p) && now - RETRIBUTION.getOrDefault(p.getUUID(), -1000L) >= 30L) {
            RETRIBUTION.put(p.getUUID(), now);
            float damage = (float) (NntzBondConfig.RETRIBUTION_DAMAGE.get() * (1.0D + 0.25D * (lvl - 1)) * c.creed().retribMult);
            attacker.hurt(p.serverLevel().damageSources().indirectMagic(c.angel(), c.angel()), damage);
            p.serverLevel().sendParticles(ParticleTypes.END_ROD, attacker.getX(), attacker.getY() + attacker.getBbHeight() * 0.5, attacker.getZ(), 16, 0.3, 0.5, 0.3, 0.12);
            p.serverLevel().playSound(null, attacker.getX(), attacker.getY(), attacker.getZ(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 1.2F, 0.7F);
        }
    }

    /** Divine Intervention: a blow that would kill the player is cancelled. Void and /kill still go through. */
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onDamage(LivingDamageEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || p.level().isClientSide) return;
        if (event.getSource().is(DamageTypeTags.BYPASSES_INVULNERABILITY) || event.getAmount() < p.getHealth()) return;
        Ctx c = ctx(p);
        if (c == null) return;
        long now = NntzServants.gameTime(p.getServer());
        if (now < c.g().nextIntervention) return;
        event.setCanceled(true);
        intervene(p, c, now);
    }

    /** Featherfall. */
    @SubscribeEvent
    public static void onFall(LivingFallEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || p.level().isClientSide || event.getDistance() <= 4.0F) return;
        Ctx c = ctx(p);
        if (c == null) return;
        long now = NntzServants.gameTime(p.getServer());
        if (now < FALL_NEXT.getOrDefault(p.getUUID(), 0L)) return;
        FALL_NEXT.put(p.getUUID(), now + (c.creed() == Creed.CHERUB ? 60L : 160L));
        event.setCanceled(true);
        p.serverLevel().sendParticles(ParticleTypes.CLOUD, p.getX(), p.getY() + 0.2, p.getZ(), 20, 0.5, 0.1, 0.5, 0.05);
        p.displayClientMessage(Component.literal("Your guardian catches you.").withStyle(ChatFormatting.GRAY), true);
    }

    private static void intervene(ServerPlayer p, Ctx c, long now) {
        MinecraftServer server = p.getServer();
        ServerLevel level = p.serverLevel();
        NntzBondData data = NntzBondData.get(server);
        int lvl = devotionLevel(c.g().devotion);
        p.setHealth(Math.max(1.0F, Math.max(p.getHealth(), p.getMaxHealth() * c.creed().interventionHeal)));
        NntzServants.cleanse(p, true);
        p.clearFire();
        p.setAirSupply(p.getMaxAirSupply());
        p.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 100, 3));
        p.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 160, 1));
        if (c.creed() == Creed.WARDEN) p.addEffect(new MobEffectInstance(MobEffects.DAMAGE_BOOST, 200, 1));
        p.setAbsorptionAmount(Math.max(p.getAbsorptionAmount(), 8.0F));
        p.invulnerableTime = 20;
        c.angel().moveTo(p.getX() + 1.0, p.getY(), p.getZ());
        // the angel's wave of light throws back everything hostile around the player (beings that take no knockback just stand there)
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, p.getBoundingBox().inflate(6.0D),
                e -> e != p && e.isAlive() && e instanceof Enemy && !NntzAllies.isAlly(e, p))) {
            if (!NntzDivine.noKnockback(e)) e.knockback(1.8D, p.getX() - e.getX(), p.getZ() - e.getZ());
        }
        level.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, p.getX(), p.getY() + 1.0, p.getZ(), 80, 0.6, 1.0, 0.6, 0.4);
        level.sendParticles(ParticleTypes.END_ROD, p.getX(), p.getY() + 1.0, p.getZ(), 60, 1.5, 1.0, 1.5, 0.2);
        level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.TOTEM_USE, SoundSource.PLAYERS, 1.5F, 1.0F);
        int cooldown = Math.max(120, NntzBondConfig.INTERVENTION_COOLDOWN.get() - 30 * (lvl - 1));
        c.g().nextIntervention = now + cooldown * 20L;
        c.g().saves++;
        c.g().devotion += 25;
        data.setDirty();
        p.connection.send(new ClientboundSetSubtitleTextPacket(Component.literal("Your guardian shielded you from a fatal blow").withStyle(ChatFormatting.YELLOW)));
        p.connection.send(new ClientboundSetTitleTextPacket(Component.literal("Spared").withStyle(ChatFormatting.GOLD)));
    }

    // ------------------------------------------------------------------------------------------------ commands

    public static NntzServants.Res choose(ServerPlayer p, String creedId) {
        if (!NntzBondConfig.GUARDIAN_ENABLED.get()) return NntzServants.no("The guardian angel system is switched off.");
        Creed c = Creed.byId(creedId);
        if (c == null) return NntzServants.no("Unknown creed. Choose: seraph, cherub or warden.");
        NntzBondData data = NntzBondData.get(p.getServer());
        NntzBondData.Guardian g = data.owner(p.getUUID()).guardian;
        if (c.id.equals(g.creed)) return NntzServants.no("Your guardian is already the " + c.title + ".");
        boolean first = g.creed.isEmpty();
        Entity old = NntzServants.find(p.getServer(), g.entity);
        if (old != null) NntzServants.remove(old);
        g.entity = null;
        g.creed = c.id;
        g.want = true;
        if (!first) g.devotion = 0; // a new guardian has to learn to love you
        data.setDirty();
        String wait = NntzForms.current(p) != null ? " She will join you when you are no longer transformed." : "";
        return NntzServants.yes((first ? "A guardian angel is sent to you: the " : "A new guardian takes the place of the old one (devotion starts over): the ") + c.title + "." + wait);
    }

    public static NntzServants.Res call(ServerPlayer p) {
        if (!NntzBondConfig.GUARDIAN_ENABLED.get()) return NntzServants.no("The guardian angel system is switched off.");
        NntzBondData data = NntzBondData.get(p.getServer());
        NntzBondData.Guardian g = data.owner(p.getUUID()).guardian;
        if (g.creed.isEmpty()) return NntzServants.no("You have no guardian yet: /guardian choose <seraph|cherub|warden>.");
        g.want = true;
        data.setDirty();
        if (NntzForms.current(p) != null) return NntzServants.yes("She will come as soon as you are no longer transformed.");
        return NntzServants.yes("Your guardian is called.");
    }

    public static NntzServants.Res rest(ServerPlayer p) {
        NntzBondData data = NntzBondData.get(p.getServer());
        NntzBondData.Guardian g = data.owner(p.getUUID()).guardian;
        if (g.creed.isEmpty()) return NntzServants.no("You have no guardian.");
        g.want = false;
        Entity e = NntzServants.find(p.getServer(), g.entity);
        if (e != null) NntzServants.remove(e);
        g.entity = null;
        data.setDirty();
        return NntzServants.yes("Your guardian rests. She protects you no more until you call her.");
    }

    /** A full blessing, once every few minutes. */
    public static NntzServants.Res pray(ServerPlayer p) {
        Ctx c = ctx(p);
        if (c == null) return NntzServants.no("Your guardian is not by your side (she only watches over those who are not transformed).");
        MinecraftServer server = p.getServer();
        long now = NntzServants.gameTime(server);
        if (now < c.g().nextPrayer) return NntzServants.no("You prayed not long ago: " + ((c.g().nextPrayer - now) / 20L + 1L) + "s.");
        p.setHealth(p.getMaxHealth());
        NntzServants.cleanse(p, true);
        p.setAbsorptionAmount(Math.max(p.getAbsorptionAmount(), 8.0F));
        p.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 200, 0));
        p.getFoodData().eat(4, 0.5F);
        c.g().nextPrayer = now + NntzBondConfig.PRAYER_COOLDOWN.get() * 20L;
        c.g().devotion += 3;
        NntzBondData.get(server).setDirty();
        ServerLevel level = p.serverLevel();
        level.sendParticles(ParticleTypes.END_ROD, p.getX(), p.getY() + 1.0, p.getZ(), 40, 0.4, 1.0, 0.4, 0.05);
        level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 1.2F, 1.4F);
        return NntzServants.yes("You pray, and she answers: you are healed and blessed.");
    }

    public static List<Component> describe(ServerPlayer p) {
        List<Component> out = new ArrayList<>();
        MinecraftServer server = p.getServer();
        NntzBondData.Owner o = NntzBondData.get(server).peek(p.getUUID());
        out.add(Component.literal("== Guardian angel ==").withStyle(ChatFormatting.GOLD));
        Creed c = o == null ? null : Creed.byId(o.guardian.creed);
        if (c == null) {
            out.add(Component.literal("You have no guardian. She protects whoever is not transformed.").withStyle(ChatFormatting.GRAY));
            for (Creed k : Creed.values()) out.add(Component.literal(" " + k.id + " - " + k.title + ": " + k.blurb).withStyle(ChatFormatting.WHITE));
            out.add(Component.literal("Choose with /guardian choose <seraph|cherub|warden>.").withStyle(ChatFormatting.AQUA));
            return out;
        }
        NntzBondData.Guardian g = o.guardian;
        long now = NntzServants.gameTime(server);
        int lvl = devotionLevel(g.devotion);
        String status;
        if (!g.want) status = "resting";
        else if (NntzForms.current(p) != null) status = "waiting (you are transformed)";
        else if (ctx(p, o) != null) status = "by your side";
        else status = "arriving";
        out.add(Component.literal(" " + c.title + " [" + status + "]").withStyle(ChatFormatting.WHITE));
        String next = lvl >= THRESHOLDS.length ? "max" : g.devotion + "/" + THRESHOLDS[lvl] + " devotion";
        out.add(Component.literal(" " + RANKS[lvl - 1] + " - level " + lvl + " (" + next + "), times she saved you: " + g.saves).withStyle(ChatFormatting.YELLOW));
        double aegis = Math.min(0.45D, NntzBondConfig.GUARDIAN_AEGIS.get() + c.aegisBonus + 0.015D * (lvl - 1));
        out.add(Component.literal(" Aegis: " + Math.round(aegis * 100.0D) + "% less damage. Featherfall. Void grasp. Mending.").withStyle(ChatFormatting.GRAY));
        out.add(Component.literal(" " + c.blurb).withStyle(ChatFormatting.GRAY));
        long wait = g.nextIntervention - now;
        out.add(Component.literal(wait > 0 ? " Divine intervention ready in " + (wait / 20L + 1L) + "s." : " Divine intervention: ready.").withStyle(wait > 0 ? ChatFormatting.RED : ChatFormatting.GREEN));
        long prayer = g.nextPrayer - now;
        out.add(Component.literal(prayer > 0 ? " Prayer ready in " + (prayer / 20L + 1L) + "s." : " Prayer: ready (/guardian pray).").withStyle(prayer > 0 ? ChatFormatting.RED : ChatFormatting.GREEN));
        return out;
    }

    static String creedList() {
        StringBuilder sb = new StringBuilder();
        for (Creed c : Creed.values()) sb.append(sb.length() == 0 ? "" : ", ").append(c.id.toLowerCase(Locale.ROOT));
        return sb.toString();
    }
}

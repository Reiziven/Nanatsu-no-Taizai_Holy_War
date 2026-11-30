package com.nanatsu.nntz;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingFallEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.UUID;

/**
 * Player transformations ("forms"): what the Bedrock helmets (kay:assault, kay:arcanjo, ...) did, without the helmet.
 * The current form lives in the player's persistent data; {@link #set} applies / removes it.
 */
@Mod.EventBusSubscriber(modid = NntzMod.MODID)
public final class NntzForms {
    private NntzForms() {}

    /** Transformations have this many times the health they had originally. */
    public static final double FORM_HEALTH_MULT = 3.0D;

    /** Fraction of incoming damage a player who is NOT transformed takes. */
    public static final double PLAYER_DAMAGE_TAKEN_MULT = 0.6D;

    /** Fraction of damage a transformed player takes (replaces the 0.6 of normal players, no stacking). */
    public static final double FORM_DAMAGE_TAKEN_MULT = 0.75D;

    /** Fraction of damage taken by the stronger transformations (greater / supreme rank): 40% less. */
    public static final double STRONG_FORM_DAMAGE_TAKEN_MULT = 0.6D;

    private static final String KEY = "nntz_form";
    private static final UUID HEALTH_ID = modifierId("form_health");

    /** 1.20.1 attribute modifiers are keyed by a UUID (the ResourceLocation-based API only exists from 1.21 on). */
    private static UUID modifierId(String path) {
        return UUID.nameUUIDFromBytes((NntzMod.MODID + ":" + path).getBytes(StandardCharsets.UTF_8));
    }

    // ------------------------------------------------------------------ state

    /** The form a player is in, or null. Works on both sides (client reads what the server synced). */
    public static NntzFormDefs.Form current(Player player) {
        String id = player.level().isClientSide ? NntzFormSync.clientForm(player) : player.getPersistentData().getString(KEY);
        return id.isEmpty() ? null : NntzFormDefs.BY_ID.get(id);
    }

    /** Transforms {@code player} into {@code form}; null removes the current transformation. */
    public static void set(ServerPlayer player, NntzFormDefs.Form form) {
        NntzFormDefs.Form old = current(player);
        if (old != null) clear(player, old);
        if (form == null) {
            player.getPersistentData().remove(KEY);
        } else {
            player.getPersistentData().putString(KEY, form.id());
            applyAttributes(player, form);
            if (form.health() > 0 || amp(form, "health_boost") >= 0) player.setHealth(player.getMaxHealth());
        }
        NntzFormSync.broadcast(player, form == null ? "" : form.id());
    }

    private static void clear(ServerPlayer player, NntzFormDefs.Form form) {
        for (Stat stat : Stat.values()) {
            AttributeInstance inst = player.getAttribute(stat.attribute);
            if (inst != null) inst.removeModifier(stat.id);
        }
        AttributeInstance hp = player.getAttribute(Attributes.MAX_HEALTH);
        if (hp != null) hp.removeModifier(HEALTH_ID);
        // the only remaining hidden effect (night vision has no stat equivalent)
        MobEffectInstance nv = player.getEffect(MobEffects.NIGHT_VISION);
        if (nv != null && nv.isAmbient()) player.removeEffect(MobEffects.NIGHT_VISION);
        if (form.mark() == 3) setFlight(player, false);
        if (player.getHealth() > player.getMaxHealth()) player.setHealth(player.getMaxHealth());
    }

    // ------------------------------------------------------------------ stats

    /** Attribute-backed stats. The form table lists them as Bedrock effect ids + amplifier; this is what they became. */
    private enum Stat {
        SPEED("speed", Attributes.MOVEMENT_SPEED, AttributeModifier.Operation.MULTIPLY_BASE) {
            double value(int amp) { return Math.min(0.2 * (amp + 1), 2.5); }
        },
        STRENGTH("strength", Attributes.ATTACK_DAMAGE, AttributeModifier.Operation.ADDITION) {
            double value(int amp) { return 28.0 * (amp + 1); } // 2x increased - ~9.4x the original attack
        },
        // jump_boost is not an attribute here: see client/NntzFormClient (hold Space, up to the form's jump height)
        HASTE_SWING("haste", Attributes.ATTACK_SPEED, AttributeModifier.Operation.MULTIPLY_BASE) {
            double value(int amp) { return 0.1 * (amp + 1); }
        },
        HEALTH_BOOST("health_boost", Attributes.MAX_HEALTH, AttributeModifier.Operation.ADDITION) {
            double value(int amp) { return 16.0 * (amp + 1) * FORM_HEALTH_MULT; } // health boost forms also get the 3x
        };

        final String effectId;
        final Attribute attribute;
        final AttributeModifier.Operation op;
        final UUID id;

        Stat(String effectId, Attribute attribute, AttributeModifier.Operation op) {
            this.effectId = effectId;
            this.attribute = attribute;
            this.op = op;
            this.id = modifierId("form_" + name().toLowerCase(java.util.Locale.ROOT));
        }

        abstract double value(int amp);
    }

    /** Amplifier of an entry of the form table, or -1 when the form does not have it. */
    private static int amp(NntzFormDefs.Form form, String id) {
        int best = -1;
        for (NntzFormDefs.Effect e : form.effects()) if (e.id().equals(id)) best = Math.max(best, e.amplifier());
        return best;
    }

    /** Day / night boost of the entity a form copies (sol = mael), or null. Day = the world's daytime, like the entity. */
    private static NntzDayPower.Boost dayBoost(Player player, NntzFormDefs.Form form) {
        NntzEntityDef mob = NntzRegen.matchedMob(form);
        NntzDayPower.Power power = mob == null ? null : NntzDayPower.get(mob.name());
        if (power == null) return null;
        return player.level().isDay() ? power.day() : power.night();
    }

    private static void applyStats(Player player, NntzFormDefs.Form form) {
        for (Stat stat : Stat.values()) {
            int amp = amp(form, stat.effectId);
            if (amp < 0) continue;
            AttributeInstance inst = player.getAttribute(stat.attribute);
            if (inst == null) continue;
            double value = stat.value(amp);
            NntzEntityDef mob = stat == Stat.STRENGTH ? NntzRegen.matchedMob(form) : null;
            if (mob != null && NntzEntity.meleeDamage(mob) > 0) { // mobs with no damage of their own keep the form's strength
                // melee damage of the entity it copies (with the entity damage bonus), a little lower; player base is 1
                NntzDayPower.Boost boost = dayBoost(player, form);
                double dayMult = boost == null ? 1.0D : boost.attackMult();
                value = NntzEntity.meleeDamage(mob) * dayMult * NntzEntity.damageMultFor(mob) * NntzRegen.FORM_MATCH_FACTOR - 1.0D;
            }
            AttributeModifier cur = inst.getModifier(stat.id);
            if (cur != null && cur.getAmount() == value) continue;
            inst.addTransientModifier(new AttributeModifier(stat.id, "nntz_form_" + stat.effectId, value, stat.op));
        }
        if (amp(form, "night_vision") >= 0) {
            player.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, 400, 0, true, false, false));
        }
        if (form.mark() == 3) setFlight(player, true);
    }

    /**
     * Built-in regeneration (NOT the vanilla potion effect: no icon, milk and /effect clear cannot remove it).
     * Every REGEN_INTERVAL ticks the transformed player heals a % of max health: 1% per second at level 0, +0.5% per level.
     */
    private static final int REGEN_INTERVAL = 5;
    private static final double REGEN_BASE_PER_SECOND = 0.01D;
    private static final double REGEN_PER_LEVEL = 0.005D;
    /** Transformation regeneration is scaled down by this factor. */
    public static final double FORM_REGEN_MULT = 0.4D;

    private static void regenerate(Player player, NntzFormDefs.Form form, int level) {
        if (!player.isAlive() || player.getHealth() >= player.getMaxHealth() || player.tickCount % REGEN_INTERVAL != 0) return;
        double perSecond = (REGEN_BASE_PER_SECOND + REGEN_PER_LEVEL * level) * FORM_REGEN_MULT;
        String mob = form == null ? null : NntzRegen.FORM_MOB.get(form.id());
        if (mob != null) {
            double mobSpeed = NntzRegen.mobFractionPerSecond(mob);
            if (mobSpeed >= 0) perSecond = mobSpeed * NntzRegen.FORM_MATCH_FACTOR; // a little slower than the mob
        }
        player.heal((float) (player.getMaxHealth() * perSecond * REGEN_INTERVAL / 20.0D));
    }

    /** Forms with mark_variant 3 ("voar" in the addon) can fly: double-tap jump like creative flight. */
    private static void setFlight(Player player, boolean on) {
        if (player.isCreative() || player.isSpectator()) return;
        var abilities = player.getAbilities();
        if (abilities.mayfly == on) return;
        abilities.mayfly = on;
        abilities.setFlyingSpeed(on ? 0.1F : 0.05F);
        if (!on) abilities.flying = false;
        player.onUpdateAbilities();
    }

    private static void applyAttributes(Player player, NntzFormDefs.Form form) {
        AttributeInstance hp = player.getAttribute(Attributes.MAX_HEALTH);
        NntzEntityDef mob = NntzRegen.matchedMob(form);
        if (hp != null && hp.getModifier(HEALTH_ID) == null && mob != null) {
            // same max health as the entity it copies (player base is 20)
            hp.addTransientModifier(new AttributeModifier(HEALTH_ID, "nntz_form_health", mob.health() - 20.0, AttributeModifier.Operation.ADDITION));
        } else if (hp != null && hp.getModifier(HEALTH_ID) == null && form.health() > 0) {
            hp.addTransientModifier(new AttributeModifier(HEALTH_ID, "nntz_form_health", form.health() * 4.0 * FORM_HEALTH_MULT - 20.0, AttributeModifier.Operation.ADDITION));
        }
        applyStats(player, form);
    }

    // ----------------------------------------------------------------- events

    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Player player = event.player;
        if (player.level().isClientSide) return;
        NntzFormDefs.Form form = current(player);
        if (form == null) return;
        if (player.tickCount % 20 == 0 && dayBoost(player, form) != null) applyStats(player, form); // day <-> night change
        int regen = amp(form, "regeneration");
        if (regen >= 0) regenerate(player, form, regen);
        // conduit power: never runs out of air underwater
        if (amp(form, "conduit_power") >= 0 && player.isEyeInFluid(net.minecraft.tags.FluidTags.WATER)) {
            player.setAirSupply(player.getMaxAirSupply());
        }
        if (player.tickCount % 20 != 0) return;
        applyAttributes(player, form);
        if (form.burns() && player.level().isDay() && player.level().canSeeSky(player.blockPosition()) && !player.isInWaterRainOrBubble()) {
            player.setSecondsOnFire(4);
        }
    }

    /** Resistance / fire resistance as damage reduction (was the potion effects). */
    @SubscribeEvent
    public static void onIncomingDamage(LivingHurtEvent event) {
        if (!(event.getEntity() instanceof Player player) || player.level().isClientSide) return;
        var source = event.getSource();
        NntzFormDefs.Form form = current(player);
        // players who are not transformed take 60% of the damage (void / /kill still go through in full)
        if (form == null) {
            if (!source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
                event.setAmount(event.getAmount() * (float) PLAYER_DAMAGE_TAKEN_MULT);
            }
            return;
        }
        if (amp(form, "fire_resistance") >= 0 && source.is(DamageTypeTags.IS_FIRE)) {
            event.setCanceled(true);
            return;
        }
        // transformed players take 25% less damage (40% less for greater / supreme forms), like the weak / strong entities (replaces the resistance level reduction)
        if (!source.is(DamageTypeTags.BYPASSES_RESISTANCE)) {
            event.setAmount(Math.max(0F, event.getAmount() * (float) (NntzConfig.formRank(form).atLeast(NntzRank.GREATER) ? STRONG_FORM_DAMAGE_TAKEN_MULT : FORM_DAMAGE_TAKEN_MULT)));
        }
        NntzDayPower.Boost boost = dayBoost(player, form); // sol: takes half damage by day like mael
        if (boost != null && !source.is(DamageTypeTags.BYPASSES_RESISTANCE)) {
            event.setAmount(event.getAmount() * boost.damageTaken());
        }
    }

    /** A form's jump level also makes its falls safer (3 blocks per level, like the safe fall distance of 1.21), since it jumps high now. */
    @SubscribeEvent
    public static void onFall(LivingFallEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        NntzFormDefs.Form form = current(player);
        if (form == null) return;
        int amp = amp(form, "jump_boost");
        if (amp < 0) return;
        event.setDistance(Math.max(0.0F, event.getDistance() - (float) (3.0D * (amp + 1))));
    }

    /** Haste: mining speed (1.21 has a block break speed attribute, 1.20.1 does not). Same 0.2 per level. */
    @SubscribeEvent
    public static void onBreakSpeed(PlayerEvent.BreakSpeed event) {
        NntzFormDefs.Form form = current(event.getEntity());
        if (form == null) return;
        int amp = amp(form, "haste");
        if (amp >= 0) event.setNewSpeed(event.getNewSpeed() * (1.0F + 0.2F * (amp + 1)));
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        NntzFormDefs.Form form = current(player);
        if (form != null) {
            applyAttributes(player, form);
            NntzFormSync.broadcast(player, form.id());
        }
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        // dying ends the transformation (the new player object has no form modifiers anyway)
        player.getPersistentData().remove(KEY);
        NntzFormSync.broadcast(player, "");
    }

    /** A player that starts tracking a transformed player needs to learn their form. */
    @SubscribeEvent
    public static void onStartTracking(PlayerEvent.StartTracking event) {
        if (!(event.getEntity() instanceof ServerPlayer receiver) || !(event.getTarget() instanceof ServerPlayer target)) return;
        NntzFormDefs.Form form = current(target);
        if (form != null) NntzFormSync.sendTo(receiver, target, form.id());
    }

    // ---------------------------------------------------------------- command

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("nntz")
                .requires(src -> src.hasPermission(2))
                .then(Commands.literal("transform")
                        .then(Commands.literal("remove")
                                .executes(ctx -> run(ctx, java.util.List.of(ctx.getSource().getPlayerOrException()), null))
                                .then(Commands.argument("targets", EntityArgument.players())
                                        .executes(ctx -> run(ctx, EntityArgument.getPlayers(ctx, "targets"), null))))
                        .then(Commands.argument("form", StringArgumentType.word())
                                .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(NntzFormDefs.ids(), builder))
                                .executes(ctx -> run(ctx, java.util.List.of(ctx.getSource().getPlayerOrException()), StringArgumentType.getString(ctx, "form")))
                                .then(Commands.argument("targets", EntityArgument.players())
                                        .executes(ctx -> run(ctx, EntityArgument.getPlayers(ctx, "targets"), StringArgumentType.getString(ctx, "form")))))));
    }

    private static int run(CommandContext<CommandSourceStack> ctx, Collection<ServerPlayer> targets, String formId) throws CommandSyntaxException {
        NntzFormDefs.Form form = null;
        if (formId != null) {
            form = NntzFormDefs.BY_ID.get(formId);
            if (form == null) {
                ctx.getSource().sendFailure(Component.translatable("commands.nntz.transform.unknown", formId));
                return 0;
            }
        }
        for (ServerPlayer p : targets) set(p, form);
        final NntzFormDefs.Form applied = form;
        ctx.getSource().sendSuccess(() -> applied == null
                ? Component.translatable("commands.nntz.transform.removed")
                : Component.translatable("commands.nntz.transform.set", applied.name()), true);
        return targets.size();
    }
}

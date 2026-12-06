package com.nanatsu.nntz;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.phys.Vec3;


import java.util.ArrayList;
import java.util.List;

/**
 * Active abilities of a player in a transformation (Alt + scroll wheel chooses, Alt + left click uses; see client/NntzAltControls).
 * A form gets the abilities of the mob it copies ({@link NntzRegen#FORM_MOB}): that mob's projectile and, for the Full Counter
 * mobs, the Full Counter. Forms that copy no mob have no abilities. Every ability has its own cooldown: using one never blocks the others,
 * and the same ability always shares the same cooldown (no matter which form it comes from). The Full Counter is the same
 * ability as the swords' Full Counter, so it shares one global cooldown with them (Dark Sphere, Clones... are other abilities and are not affected).
 */
public final class NntzFormAbilities {
    private NntzFormAbilities() {}

    public enum Ability {
        PROJECTILE("ability.nntz.projectile"),
        FULL_COUNTER("ability.nntz.full_counter"),
        WIND_SHIELD("ability.nntz.wind_shield"),
        WIND_MANIPULATION("ability.nntz.wind_manipulation"),
        WATER_REGEN("ability.nntz.water_regen"),
        WATER_FORM("ability.nntz.water_form"),
        WATER_MANIPULATION("ability.nntz.water_manipulation"),
        HOLY_ARK("ability.nntz.holy_ark"),
        DARK_PORTAL("ability.nntz.dark_portal"),
        HOLY_PORTAL("ability.nntz.holy_portal"),
        BLACK_HOLE("ability.nntz.black_hole"),
        SWORD_RAIN("ability.nntz.sword_rain"),
        JUDGMENT_PILLAR("ability.nntz.judgment_pillar"),
        HELLBLAZE_WAVE("ability.nntz.hellblaze_wave"),
        HOLY_BARRIER("ability.nntz.holy_barrier"),
        ETERNAL_LIGHT("ability.nntz.eternal_light");

        final String langKey;

        Ability(String langKey) {
            this.langKey = langKey;
        }
    }

    private static final String SELECTED_KEY = "nntz_form_ability";

    /** A form's projectile waits this many times the mob's average time between shots (a mob shoots every ~2s; a player must not spam it)... */
    private static final float PROJECTILE_COOLDOWN_MULT = 4.0f;
    /** ...and never less than this (6s). */
    private static final int MIN_PROJECTILE_COOLDOWN_TICKS = 6 * 20;

    /** Cooldown key of an ability. The Full Counter has the one key every sword and form uses, so it is global. */
    private static String cooldownKey(Ability ability) {
        return ability == Ability.FULL_COUNTER ? NntzSwordItem.COUNTER_KEY : ability.name().toLowerCase(java.util.Locale.ROOT);
    }

    /** True while this ability (and only this one) is on cooldown. */
    public static boolean onCooldown(ServerPlayer player, Ability ability) {
        return NntzCooldown.active(player, cooldownKey(ability));
    }

    /** Starts the cooldown of one ability; no other ability is affected. */
    public static void applyCooldown(ServerPlayer player, Ability ability, int ticks) {
        startCooldown(player, ability, ticks);
    }

    private static void startCooldown(ServerPlayer player, Ability ability, int ticks) {
        NntzCooldown.start(player, cooldownKey(ability), ticks);
    }

    /** Abilities of {@code form}, in the order the scroll wheel goes through them (empty = none). */
    public static List<Ability> available(NntzFormDefs.Form form) {
        List<Ability> out = new ArrayList<>();
        NntzEntityDef mob = form == null ? null : NntzRegen.matchedMob(form);
        if (mob != null) addMobAbilities(out, form, mob);
        if (NntzHolyArk.hasArk(form)) out.add(Ability.HOLY_ARK); // goddess clan, GREATER and above
        if (NntzPortal.has(NntzPortal.Kind.DARK, form)) out.add(Ability.DARK_PORTAL); // demon clan + hybrids, GREATER and above
        if (NntzPortal.has(NntzPortal.Kind.HOLY, form)) out.add(Ability.HOLY_PORTAL); // goddess clan, GREATER and above (Aether installed, or the holyPortalWithoutAether config option)
        if (NntzHolyBarrier.hasBarrier(form)) out.add(Ability.HOLY_BARRIER); // archangel / supreme deity forms (config holyBarrier.forms)
        if (NntzEternalLight.hasLight(form)) out.add(Ability.ETERNAL_LIGHT); // goddess clan, GREATER and above: toggled light, no cooldown
        if (NntzSkills.hasSkill(NntzSkills.Type.BLACK_HOLE, form)) out.add(Ability.BLACK_HOLE); // demon clan, GREATER and above
        if (NntzSkills.hasSkill(NntzSkills.Type.SWORD_RAIN, form)) out.add(Ability.SWORD_RAIN); // hybrids, GREATER and above
        if (NntzSkills.hasSkill(NntzSkills.Type.HELLBLAZE_WAVE, form)) out.add(Ability.HELLBLAZE_WAVE); // assault / assault2
        if (NntzSkills.hasSkill(NntzSkills.Type.JUDGMENT_PILLAR, form)) out.add(Ability.JUDGMENT_PILLAR); // goddess clan, GREATER and above
        return out;
    }

    private static void addMobAbilities(List<Ability> out, NntzFormDefs.Form form, NntzEntityDef mob) {
        NntzCombat.Ranged ranged = NntzCombat.RANGED.get(mob.name());
        if (ranged != null && NntzCombat.PROJECTILES.containsKey(ranged.projectile())) out.add(Ability.PROJECTILE);
        if (NntzCounter.hasCounter(mob.name())) out.add(Ability.FULL_COUNTER);
        if (NntzWindShield.hasShield(mob.name())) out.add(Ability.WIND_SHIELD);
        if (NntzWindControl.hasControl(mob.name())) out.add(Ability.WIND_MANIPULATION);
        if (NntzWaterRegen.hasRegen(mob.name())) out.add(Ability.WATER_REGEN);
        if (NntzWaterForm.hasForm(mob.name())) out.add(Ability.WATER_FORM);
        if (NntzWaterControl.hasControl(form)) out.add(Ability.WATER_MANIPULATION); // Oceano only
    }

    private static int selectedIndex(ServerPlayer player, int size) {
        return Math.floorMod(player.getPersistentData().getInt(SELECTED_KEY), size);
    }

    /** Alt + scroll: moves the selection by {@code step} (+1 / -1) and shows the new ability above the hotbar. */
    public static void select(ServerPlayer player, int step) {
        NntzWindControl.stop(player); // changing ability lets go of the tornado
        NntzWaterControl.stop(player); // ...and of the water
        NntzSkills.stopHeld(player); // ...and of the Hellblaze
        List<Ability> list = available(NntzForms.current(player));
        if (list.isEmpty()) {
            player.displayClientMessage(Component.translatable("message.nntz.form_no_abilities"), true);
            return;
        }
        int next = Math.floorMod(selectedIndex(player, list.size()) + (step >= 0 ? 1 : -1), list.size());
        player.getPersistentData().putInt(SELECTED_KEY, next);
        player.displayClientMessage(Component.translatable(list.get(next).langKey), true);
    }

    /** Alt + left click: uses the selected ability. */
    public static void use(ServerPlayer player) {
        NntzFormDefs.Form form = NntzForms.current(player);
        List<Ability> list = available(form);
        if (list.isEmpty()) {
            player.displayClientMessage(Component.translatable("message.nntz.form_no_abilities"), true);
            return;
        }
        Ability ability = list.get(selectedIndex(player, list.size()));
        if (ability == Ability.HOLY_BARRIER && NntzHolyBarrier.isActive(player)) { // lowering the barrier is never blocked by a cooldown
            NntzHolyBarrier.toggle(player);
            player.swing(InteractionHand.MAIN_HAND, true);
            return;
        }
        if (ability == Ability.ETERNAL_LIGHT) { // a toggle: never blocked by, and never starts, a cooldown
            NntzEternalLight.toggle(player);
            player.swing(InteractionHand.MAIN_HAND, true);
            return;
        }
        if (onCooldown(player, ability)) { // this same ability was used a moment ago
            player.displayClientMessage(Component.translatable(ability == Ability.FULL_COUNTER
                    ? "message.nntz.ability_cooldown_shared" : "message.nntz.ability_cooldown"), true);
            return;
        }
        int cooldown;
        if (ability == Ability.FULL_COUNTER) {
            // same ability as the swords' Full Counter: one global cooldown (checked above), shared with every sword and form
            NntzCounter.activate(player);
            cooldown = NntzCounter.COOLDOWN_TICKS;
        } else if (ability == Ability.BLACK_HOLE || ability == Ability.SWORD_RAIN || ability == Ability.JUDGMENT_PILLAR || ability == Ability.HELLBLAZE_WAVE) {
            NntzSkills.Type skill = ability == Ability.BLACK_HOLE ? NntzSkills.Type.BLACK_HOLE
                    : ability == Ability.SWORD_RAIN ? NntzSkills.Type.SWORD_RAIN
                    : ability == Ability.HELLBLAZE_WAVE ? NntzSkills.Type.HELLBLAZE_WAVE : NntzSkills.Type.JUDGMENT_PILLAR;
            NntzSkills.castByPlayer(skill, player);
            if (skill == NntzSkills.Type.HELLBLAZE_WAVE) { // held ability: burns while Alt + left click stay down; the cooldown starts when it ends
                player.swing(InteractionHand.MAIN_HAND, true);
                return;
            }
            cooldown = skill.cooldownSeconds * 20;
        } else if (ability == Ability.HOLY_BARRIER) {
            // lasts until it expires or is lowered (use it again); the cooldown starts when it ends
            NntzHolyBarrier.toggle(player);
            player.swing(InteractionHand.MAIN_HAND, true);
            return;
        } else if (ability == Ability.HOLY_ARK) {
            NntzHolyArk.castByPlayer(player);
            cooldown = NntzHolyArk.COOLDOWN_SECONDS * 20;
        } else if (ability == Ability.DARK_PORTAL || ability == Ability.HOLY_PORTAL) {
            if (!NntzPortal.castByPlayer(player, ability == Ability.DARK_PORTAL ? NntzPortal.Kind.DARK : NntzPortal.Kind.HOLY)) return;
            cooldown = NntzPortal.COOLDOWN_SECONDS * 20;
        } else if (ability == Ability.WIND_MANIPULATION) {
            // held ability: it lasts while Alt + left click stay down (the client sends the release); the cooldown starts when it ends
            NntzWindControl.start(player);
            player.swing(InteractionHand.MAIN_HAND, true);
            return;
        } else if (ability == Ability.WATER_MANIPULATION) {
            // held ability, like Wind Manipulation: lasts while Alt + left click stay down; the cooldown starts when it ends
            NntzWaterControl.start(player);
            player.swing(InteractionHand.MAIN_HAND, true);
            return;
        } else if (ability == Ability.WATER_FORM) {
            if (NntzWaterForm.active(player)) return; // already water
            NntzWaterForm.activate(player);
            cooldown = NntzWaterForm.COOLDOWN_SECONDS * 20;
        } else if (ability == Ability.WATER_REGEN) {
            if (NntzWaterRegen.active(player)) return; // already healing
            if (player.getHealth() >= player.getMaxHealth()) {
                player.displayClientMessage(Component.translatable("message.nntz.water_regen_full"), true);
                return;
            }
            NntzWaterRegen.activate(player);
            cooldown = NntzWaterRegen.COOLDOWN_SECONDS * 20;
        } else if (ability == Ability.WIND_SHIELD) {
            if (NntzWindShield.active(player)) return; // already up
            NntzWindShield.activate(player);
            cooldown = NntzWindShield.COOLDOWN_SECONDS * 20;
        } else {
            cooldown = shoot(player, form);
            if (cooldown < 0) return;
        }
        startCooldown(player, ability, cooldown);
        player.swing(InteractionHand.MAIN_HAND, true);
    }

    /** Fires the projectile of the mob the form copies, like that mob would (day boost included). Returns the cooldown in ticks, or -1 on failure. */
    private static int shoot(ServerPlayer player, NntzFormDefs.Form form) {
        NntzEntityDef mob = NntzRegen.matchedMob(form);
        NntzCombat.Ranged ranged = NntzCombat.RANGED.get(mob.name());
        NntzCombat.Proj base = NntzCombat.PROJECTILES.get(ranged.projectile());
        NntzDayPower.Power power = NntzDayPower.get(mob.name());
        NntzDayPower.Boost boost = power == null ? null : (player.level().isDay() ? power.day() : power.night());
        double damage = base.damage() * (boost == null ? 1.0D : boost.projectileMult())
                * NntzEntity.damageMultFor(mob) * NntzRegen.FORM_MATCH_FACTOR;
        NntzCombat.Proj proj = new NntzCombat.Proj(base.visual(), (float) damage, base.speed(), base.gravity(), base.explosion(), base.fire());
        EntityType<NntzEffectEntity> type = NntzMod.effectType(proj.visual());
        if (type == null) return -1;
        NntzEffectEntity shot = type.create(player.level());
        if (shot == null) return -1;
        Vec3 aim = player.getLookAngle().normalize();
        Vec3 start = player.getEyePosition().add(aim.scale(1.2)).add(0, -0.25, 0);
        shot.setPos(start.x, start.y, start.z);
        shot.launch(player, aim.scale(Math.max(0.4, proj.speed() * 1.2)), proj);
        player.level().addFreshEntity(shot);
        player.level().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.BLAZE_SHOOT, SoundSource.PLAYERS, 1.0f, 1.0f);
        return Math.max(MIN_PROJECTILE_COOLDOWN_TICKS, Math.round((ranged.minSec() + ranged.maxSec()) * 0.5f * PROJECTILE_COOLDOWN_MULT * 20.0f));
    }
}

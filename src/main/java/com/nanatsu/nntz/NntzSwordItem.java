package com.nanatsu.nntz;

import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.UseAnim;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import com.google.common.collect.ImmutableMultimap;
import com.google.common.collect.Multimap;

import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraftforge.client.extensions.common.IClientItemExtensions;
import software.bernie.geckolib.animatable.GeoItem;
import software.bernie.geckolib.core.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.core.animation.AnimatableManager;
import software.bernie.geckolib.util.GeckoLibUtil;

import java.util.List;
import java.util.function.Consumer;

/** A sword from the Bedrock addon: melee weapon, optionally with a right-click power (projectile or clones). */
public class NntzSwordItem extends Item implements GeoItem {
    private final NntzSwords.Def def;
    private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);

    public NntzSwordItem(NntzSwords.Def def) {
        super(properties(def));
        this.def = def;
    }

    /** Registry name of the sword, used to find its geo model and texture. */
    public String swordName() {
        return def.name();
    }

    // ---------------------------------------------------------------- 3D rendering (GeckoLib item renderer)
    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        // static model, no animations
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return geoCache;
    }

    @Override
    public void initializeClient(Consumer<IClientItemExtensions> consumer) {
        consumer.accept(new IClientItemExtensions() {
            private com.nanatsu.nntz.client.NntzSwordRenderer renderer;

            @Override
            public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                if (renderer == null) renderer = new com.nanatsu.nntz.client.NntzSwordRenderer();
                return renderer;
            }
        });
    }

    /** Stack size 1, durability and the melee attributes of the addon's "minecraft:damage". */
    private static Item.Properties properties(NntzSwords.Def def) {
        Item.Properties p = new Item.Properties().stacksTo(1);
        if (def.durability() > 0) p.durability(def.durability());
        return p;
    }

    /** The melee attributes of the addon's "minecraft:damage" and the standard sword attack speed. */
    @Override
    public Multimap<Attribute, AttributeModifier> getDefaultAttributeModifiers(EquipmentSlot slot) {
        Multimap<Attribute, AttributeModifier> base = super.getDefaultAttributeModifiers(slot);
        if (slot != EquipmentSlot.MAINHAND) return base;
        ImmutableMultimap.Builder<Attribute, AttributeModifier> builder = ImmutableMultimap.builder();
        builder.putAll(base);
        // the player already has 1 base attack damage, so the modifier is "damage - 1"
        builder.put(Attributes.ATTACK_DAMAGE,
                new AttributeModifier(BASE_ATTACK_DAMAGE_UUID, "Weapon modifier", def.damage() - 1.0, AttributeModifier.Operation.ADDITION));
        builder.put(Attributes.ATTACK_SPEED,
                new AttributeModifier(BASE_ATTACK_SPEED_UUID, "Weapon modifier", -2.4, AttributeModifier.Operation.ADDITION));
        return builder.build();
    }

    // ---------------------------------------------------------------- melee
    @Override
    public boolean hurtEnemy(ItemStack stack, LivingEntity target, LivingEntity attacker) {
        stack.hurtAndBreak(1, attacker, p -> p.broadcastBreakEvent(EquipmentSlot.MAINHAND));
        return true;
    }

    @Override
    public boolean canAttackBlock(BlockState state, Level level, BlockPos pos, Player player) {
        return !player.isCreative();
    }

    // ---------------------------------------------------------------- power
    private static final int USE_DURATION = 72000;

    /** Ability modes of a NEBULA sword: 0 = Omnius Nebula (hold / release), 1 = dark projectile. */
    public static final int MODES = 2;

    public static int mode(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        return Math.floorMod(tag != null ? tag.getInt("nntz_mode") : 0, MODES);
    }

    /** Swords with two abilities the Up/Down keys switch between: curta (nebula / dark slash) and lostvayne (clones / full counter). */
    private boolean hasModes() {
        return def.ability() == NntzSwords.Ability.NEBULA || isLostvayne() || isLightSword() || isRebellion();
    }

    /** Rebellion: Full Counter / Dark Sphere. */
    private boolean isRebellion() {
        return def.name().equals("rebellion");
    }

    private boolean isLostvayne() {
        return def.name().equals("lostvayne") || def.name().equals("lostvayne_assault");
    }

    /** Alada and Rhitta: projectile / Circle of Light. */
    private boolean isLightSword() {
        return def.name().equals("alada") || def.name().equals("rhitta");
    }

    // Every ability has its own cooldown (NntzCooldown); only the SAME ability shares one. The Full Counter is global: every sword and
    // every transformation uses this key. Clones, Dark Sphere, Circle of Light, Nebula and the projectiles are separate abilities.
    public static final String COUNTER_KEY = "full_counter";

    /** True while the Full Counter (of any sword or transformation) is on cooldown. */
    public static boolean counterOnCooldown(Player player) {
        return NntzCooldown.active(player, COUNTER_KEY);
    }

    /** Starts the global Full Counter cooldown (used by the swords and by a transformation's Full Counter). */
    public static void startCounterCooldown(Player player, int ticks) {
        NntzCooldown.start(player, COUNTER_KEY, ticks);
    }

    /** Cooldown key of the shot of this sword: every projectile shares one (swords and transformations), the curta's dark projectile is its own ability. */
    private String projectileKey() {
        return def.ability() == NntzSwords.Ability.NEBULA ? "nebula_shot" : "projectile";
    }

    /** True when {@code key} is on cooldown; tells the player (server side) so the click is not silently ignored. */
    private static boolean onCooldown(Player player, String key) {
        if (!NntzCooldown.active(player, key)) return false;
        if (!player.level().isClientSide) {
            player.displayClientMessage(Component.translatable(COUNTER_KEY.equals(key)
                    ? "message.nntz.ability_cooldown_shared" : "message.nntz.ability_cooldown"), true);
        }
        return true;
    }

    /** True when right-click on this stack opens the Full Counter: Rebellion always, the Lostvayne swords in their second mode. */
    private boolean usesCounter(ItemStack stack) {
        return (isRebellion() && mode(stack) == 0) || (isLostvayne() && mode(stack) == 1);
    }

    /** True for the abilities locked behind GREATER rank: Clones, Omnius Nebula and Circle of Light. Projectiles and Full Counter are free. */
    private boolean needsGreaterRank(ItemStack stack) {
        if (usesCounter(stack)) return false;
        if (isRebellion()) return true; // Dark Sphere
        if (isLightSword()) return mode(stack) == 1;
        return def.ability() == NntzSwords.Ability.CLONES || isNebula(stack);
    }

    /** Lang key of the ability the stack is currently set to (null if it has no modes). */
    public static String abilityKey(ItemStack stack) {
        if (!(stack.getItem() instanceof NntzSwordItem item) || !item.hasModes()) return null;
        boolean first = mode(stack) == 0;
        if (item.isLightSword()) return first ? "ability.nntz.projectile" : "ability.nntz.light_circle";
        if (item.isRebellion()) return first ? "ability.nntz.full_counter" : "ability.nntz.dark_sphere";
        if (item.isLostvayne()) return first ? "ability.nntz.clones" : "ability.nntz.full_counter";
        return first ? "ability.nntz.nebula" : "ability.nntz.nebula_shot";
    }

    /** Switches the ability of a sword with modes by {@code step} (+1 / -1) and returns the new mode, or -1 if the stack has no modes. */
    public static int cycleMode(ItemStack stack, int step) {
        if (!(stack.getItem() instanceof NntzSwordItem item) || !item.hasModes()) return -1;
        int next = Math.floorMod(mode(stack) + step, MODES);
        stack.getOrCreateTag().putInt("nntz_mode", next);
        return next;
    }

    /** True while this stack is in Omnius Nebula mode. */
    private boolean isNebula(ItemStack stack) {
        return def.ability() == NntzSwords.Ability.NEBULA && mode(stack) == 0;
    }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        return isNebula(stack) ? UseAnim.BOW : UseAnim.NONE;
    }

    // no @Override on purpose: the signature differs between versions, defining both is always safe
    public int getUseDuration(ItemStack stack) {
        return isNebula(stack) ? USE_DURATION : 0;
    }

    public int getUseDuration(ItemStack stack, LivingEntity entity) {
        return isNebula(stack) ? USE_DURATION : 0;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        // clan lock: dark swords = demon clan, holy swords = goddess clan, hybrids use both
        if (!NntzClan.canWield(player, def.name())) {
            NntzClan.tell(player, NntzClan.SWORD_CLAN.get(def.name()) == NntzClan.Clan.DEMON
                    ? "message.nntz.sword_demon_only" : "message.nntz.sword_holy_only");
            return InteractionResultHolder.fail(stack);
        }
        // everything except the plain projectile and the Full Counter needs GREATER rank or above
        if (needsGreaterRank(stack) && !NntzClan.canUseAbilities(player)) {
            NntzClan.tell(player, "message.nntz.ability_greater_only");
            return InteractionResultHolder.fail(stack);
        }
        if (usesCounter(stack)) {
            // Full Counter: open the counter window, the hit is reflected in NntzCounter
            if (onCooldown(player, COUNTER_KEY)) return InteractionResultHolder.fail(stack);
            if (!level.isClientSide && player instanceof net.minecraft.server.level.ServerPlayer sp) {
                NntzCounter.activate(sp);
                startCounterCooldown(player, NntzCounter.COOLDOWN_TICKS);
            }
            player.swing(hand);
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
        }
        if (isRebellion()) {
            // Dark Sphere (second mode): a huge sphere of darkness around the player that hurts enemies inside over time
            if (onCooldown(player, "dark_sphere")) return InteractionResultHolder.fail(stack);
            if (!level.isClientSide && player instanceof net.minecraft.server.level.ServerPlayer sp) {
                NntzDarkSphere.castByPlayer(sp);
                NntzCooldown.start(player, "dark_sphere", NntzDarkSphere.COOLDOWN_SECONDS * 20);
                stack.hurtAndBreak(1, player, p -> p.broadcastBreakEvent(hand));
            }
            player.swing(hand);
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
        }
        if (def.ability() == NntzSwords.Ability.NONE) return InteractionResultHolder.pass(stack);
        if (isLightSword() && mode(stack) == 1) {
            if (onCooldown(player, "light_circle")) return InteractionResultHolder.fail(stack);
            // Circle of Light (sphere): drawn where the player looks, goes off 2.5s later (NntzLightCircle)
            if (!level.isClientSide && player instanceof net.minecraft.server.level.ServerPlayer sp) {
                NntzLightCircle.castByPlayer(sp, aimPoint(player));
                NntzCooldown.start(player, "light_circle", NntzLightCircle.COOLDOWN_SECONDS * 20);
                stack.hurtAndBreak(1, player, p -> p.broadcastBreakEvent(hand));
            }
            player.swing(hand);
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
        }
        if (isNebula(stack)) {
            // Omnius Nebula: start charging, the work happens in onUseTick / releaseUsing
            if (onCooldown(player, "nebula")) return InteractionResultHolder.fail(stack);
            player.startUsingItem(hand);
            return InteractionResultHolder.consume(stack);
        }
        if (def.shot() == null) return InteractionResultHolder.pass(stack);
        String key = def.ability() == NntzSwords.Ability.CLONES ? "clones" : projectileKey(); // every Clones sword shares one cooldown
        if (onCooldown(player, key)) return InteractionResultHolder.fail(stack);
        if (!level.isClientSide) {
            boolean cast = def.ability() == NntzSwords.Ability.CLONES ? summonClones(level, player) : shoot(level, player);
            if (!cast) return InteractionResultHolder.fail(stack);
            level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.BLAZE_SHOOT, SoundSource.PLAYERS, 1.0f, 1.0f);
            if (def.cooldownSec() > 0) NntzCooldown.start(player, key, Mth.ceil(def.cooldownSec() * 20.0f));
        }
        player.swing(hand);
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    @Override
    public void onUseTick(Level level, LivingEntity user, ItemStack stack, int remainingUseDuration) {
        if (!isNebula(stack) || !(level instanceof ServerLevel server) || !(user instanceof Player player)) return;
        NntzNebula.tick(server, player, USE_DURATION - remainingUseDuration);
    }

    @Override
    public void releaseUsing(ItemStack stack, Level level, LivingEntity user, int timeLeft) {
        if (!isNebula(stack) || !(level instanceof ServerLevel server) || !(user instanceof Player player)) return;
        int charge = USE_DURATION - timeLeft;
        if (charge < NntzNebula.MIN_CHARGE_TICKS) return; // tapped: cancelled, no cost
        int thrown = NntzNebula.release(server, player, charge);
        NntzCooldown.start(player, "nebula", thrown > 0 ? NntzNebula.COOLDOWN_TICKS : NntzNebula.EMPTY_COOLDOWN_TICKS);
        if (thrown > 0) stack.hurtAndBreak(1, player, p -> p.broadcastBreakEvent(user.getUsedItemHand()));
    }

    /** Where the player is aiming (up to 64 blocks): the living thing they look at, else the block / point they look at. */
    private static Vec3 aimPoint(Player player) {
        Vec3 eye = player.getEyePosition();
        Vec3 end = eye.add(player.getLookAngle().scale(64.0));
        var hit = net.minecraft.world.entity.projectile.ProjectileUtil.getEntityHitResult(player.level(), player, eye, end,
                player.getBoundingBox().expandTowards(player.getLookAngle().scale(64.0)).inflate(1.0),
                en -> en instanceof LivingEntity le && NntzNebula.canTarget(player, le));
        double blockDist = player.pick(64.0, 1.0f, false).getLocation().distanceTo(eye);
        if (hit != null && eye.distanceTo(hit.getLocation()) <= blockDist + 0.5) return hit.getEntity().position();
        return player.pick(64.0, 1.0f, false).getLocation();
    }

    private boolean shoot(Level level, Player player) {
        NntzCombat.Proj p = def.shot();
        EntityType<NntzEffectEntity> type = NntzMod.effectType(p.visual());
        if (type == null) return false;
        Vec3 eye = player.getEyePosition();
        for (float angle : def.angles()) {
            NntzEffectEntity shot = type.create(level);
            if (shot == null) continue;
            Vec3 aim = player.getLookAngle().yRot(-angle * Mth.DEG_TO_RAD).normalize();
            Vec3 start = eye.add(aim.scale(1.2)).add(0, -0.25, 0);
            shot.setPos(start.x, start.y, start.z);
            shot.launch(player, aim.scale(Math.max(0.4, p.speed() * 1.2)), p);
            level.addFreshEntity(shot);
        }
        return true;
    }

    private boolean summonClones(Level level, Player player) {
        EntityType<NntzEntity> type = NntzMod.mobType(def.shot().visual());
        if (type == null) return false;
        Vec3 look = player.getLookAngle();
        Vec3 flat = new Vec3(look.x, 0, look.z);
        flat = flat.lengthSqr() < 1.0e-4 ? new Vec3(0, 0, 1) : flat.normalize();
        for (float angle : def.angles()) {
            NntzEntity clone = type.create(level);
            if (clone == null) continue;
            Vec3 dir = flat.yRot(-angle * Mth.DEG_TO_RAD);
            clone.moveTo(player.getX() + dir.x * 2.5, player.getY(), player.getZ() + dir.z * 2.5, player.getYRot(), 0.0f);
            if (!level.noCollision(clone)) clone.moveTo(player.getX(), player.getY(), player.getZ(), player.getYRot(), 0.0f);
            clone.setSummoner(player, NntzSwords.CLONE_LIFETIME_SECONDS * 20);
            level.addFreshEntity(clone);
        }
        return true;
    }

    @Override
    public void appendHoverText(ItemStack stack, Level level, List<Component> tooltip, TooltipFlag flag) {
        NntzClan.Clan clan = NntzClan.SWORD_CLAN.get(def.name());
        if (clan != null) tooltip.add(Component.translatable(clan == NntzClan.Clan.DEMON ? "tooltip.nntz.sword_demon_only" : "tooltip.nntz.sword_holy_only"));
        if (needsGreaterRank(stack)) tooltip.add(Component.translatable("tooltip.nntz.ability_greater_only"));
        if (def.name().equals("rebellion")) {
            tooltip.add(Component.translatable(mode(stack) == 0 ? "tooltip.nntz.ability.full_counter" : "tooltip.nntz.ability.dark_sphere"));
            tooltip.add(Component.translatable("tooltip.nntz.ability.nebula_switch"));
            return;
        }
        switch (def.ability()) {
            case PROJECTILE -> {
                if (hasModes()) {
                    tooltip.add(Component.translatable(mode(stack) == 0 ? "tooltip.nntz.ability.projectile" : "tooltip.nntz.ability.light_circle"));
                    tooltip.add(Component.translatable("tooltip.nntz.ability.nebula_switch"));
                } else {
                    tooltip.add(Component.translatable("tooltip.nntz.ability.projectile"));
                }
            }
            case CLONES -> {
                if (hasModes()) {
                    tooltip.add(Component.translatable(mode(stack) == 0 ? "tooltip.nntz.ability.clones" : "tooltip.nntz.ability.full_counter"));
                    tooltip.add(Component.translatable("tooltip.nntz.ability.nebula_switch"));
                } else {
                    tooltip.add(Component.translatable("tooltip.nntz.ability.clones"));
                }
            }
            case NEBULA -> {
                tooltip.add(Component.translatable(mode(stack) == 0 ? "tooltip.nntz.ability.nebula" : "tooltip.nntz.ability.nebula_shot"));
                tooltip.add(Component.translatable("tooltip.nntz.ability.nebula_switch"));
            }
            default -> {
            }
        }
    }

    /** Indestructible: using or wearing it never costs durability (Forge's damage hook). */
    @Override
    public <T extends LivingEntity> int damageItem(ItemStack stack, int amount, T entity, Consumer<T> onBroken) {
        return 0;
    }
}

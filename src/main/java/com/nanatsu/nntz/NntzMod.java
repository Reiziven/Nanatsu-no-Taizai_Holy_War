package com.nanatsu.nntz;

import com.mojang.serialization.Codec;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraftforge.common.ForgeSpawnEggItem;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.crafting.CraftingHelper;
import net.minecraftforge.common.world.BiomeModifier;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegisterEvent;
import net.minecraftforge.registries.RegistryObject;

import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

@Mod(NntzMod.MODID)
public class NntzMod {
    public static final String MODID = "nntz";
    public static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();

    public static final DeferredRegister<EntityType<?>> ENTITIES = DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, MODID);
    public static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, MODID);
    public static final DeferredRegister<Block> BLOCKS = DeferredRegister.create(ForgeRegistries.BLOCKS, MODID);
    public static final DeferredRegister<RecipeType<?>> RECIPE_TYPES = DeferredRegister.create(Registries.RECIPE_TYPE, MODID);
    public static final DeferredRegister<RecipeSerializer<?>> RECIPE_SERIALIZERS = DeferredRegister.create(Registries.RECIPE_SERIALIZER, MODID);
    public static final DeferredRegister<Codec<? extends BiomeModifier>> BIOME_MODIFIERS = DeferredRegister.create(ForgeRegistries.Keys.BIOME_MODIFIER_SERIALIZERS, MODID);
    public static final RegistryObject<Codec<NntzSpawnModifier>> SPAWN_MODIFIER =
            BIOME_MODIFIERS.register("natural_spawns", () -> NntzSpawnModifier.CODEC);
    public static final DeferredRegister<CreativeModeTab> TABS = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, MODID);

    /** A registered entity type together with the definition it was built from. */
    public record Registered<T extends Entity>(NntzEntityDef def, Supplier<EntityType<T>> type) {
    }


    // ------------------------------------------------------------------ port of the addon's mana / clothes / crafts

    public static final RegistryObject<RecipeType<TableRecipe>> MAGIC_TYPE =
            RECIPE_TYPES.register("magic_table", () -> RecipeType.<TableRecipe>simple(new ResourceLocation(MODID, "magic_table")));
    public static final RegistryObject<RecipeType<TableRecipe>> HOLY_TYPE =
            RECIPE_TYPES.register("holy_table", () -> RecipeType.<TableRecipe>simple(new ResourceLocation(MODID, "holy_table")));
    public static final RegistryObject<TableRecipe.Serializer> MAGIC_SERIALIZER =
            RECIPE_SERIALIZERS.register("magic_table", () -> new TableRecipe.Serializer(TableRecipe.Kind.MAGIC));
    public static final RegistryObject<TableRecipe.Serializer> HOLY_SERIALIZER =
            RECIPE_SERIALIZERS.register("holy_table", () -> new TableRecipe.Serializer(TableRecipe.Kind.HOLY));

    public static final RegistryObject<Block> MANA_ORE = BLOCKS.register("mana_ore",
            () -> new ManaOreBlock(BlockBehaviour.Properties.of().mapColor(MapColor.STONE).strength(1.5F, 6.0F).sound(SoundType.STONE)));
    public static final RegistryObject<Block> MAGIC_TABLE = BLOCKS.register("magic_table",
            () -> new NntzTableBlock(BlockBehaviour.Properties.of().mapColor(MapColor.WOOD).strength(2.5F).sound(SoundType.WOOD), TableRecipe.Kind.MAGIC));
    public static final RegistryObject<Block> HOLY_TABLE = BLOCKS.register("holy_table",
            () -> new NntzTableBlock(BlockBehaviour.Properties.of().mapColor(MapColor.WOOD).strength(2.5F).sound(SoundType.WOOD), TableRecipe.Kind.HOLY));

    /** Clothes: chest armor, defense 20 and 450 uses like the addon. No vanilla armor layer: the model is drawn by NntzFormRenderer. */
    public static final net.minecraft.world.item.ArmorMaterial CLOTHES_MATERIAL = NntzClothesItem.CLOTHES_MATERIAL;

    private static final List<Supplier<Item>> PORTED = new ArrayList<>();

    static {
        for (String id : NntzPortDefs.MANA_ITEMS) PORTED.add(ITEMS.register(id, () -> new Item(new Item.Properties()))::get);
        for (String id : NntzPortDefs.FABRICS) PORTED.add(ITEMS.register(id, () -> new Item(new Item.Properties()))::get);
        for (String id : NntzPortDefs.FRAGMENTS) PORTED.add(ITEMS.register(id, () -> new Item(new Item.Properties()))::get);
        PORTED.add(ITEMS.register("mana_ore", () -> new BlockItem(MANA_ORE.get(), new Item.Properties()))::get);
        PORTED.add(ITEMS.register("magic_table", () -> new BlockItem(MAGIC_TABLE.get(), new Item.Properties()))::get);
        PORTED.add(ITEMS.register("holy_table", () -> new BlockItem(HOLY_TABLE.get(), new Item.Properties()))::get);
        for (NntzPortDefs.Cloth c : NntzPortDefs.CLOTHES) {
            PORTED.add(ITEMS.register(c.id(), () -> new NntzClothesItem(CLOTHES_MATERIAL, ArmorItem.Type.CHESTPLATE,
                    new Item.Properties().stacksTo(1).durability(450)))::get);
        }
        for (String id : NntzPortDefs.LEGGINGS) {
            PORTED.add(ITEMS.register(id, () -> new NntzClothesItem(CLOTHES_MATERIAL, ArmorItem.Type.LEGGINGS,
                    new Item.Properties().stacksTo(1).durability(358)))::get);
        }
    }

    public static final List<Registered<NntzEntity>> MOBS = new ArrayList<>();
    public static final List<Registered<NntzEffectEntity>> EFFECTS = new ArrayList<>();
    private static final List<Supplier<Item>> EGGS = new ArrayList<>();
    private static final List<Supplier<Item>> SWORDS = new ArrayList<>();
    private static final List<Supplier<Item>> FORM_ITEMS = new ArrayList<>();

    static {
        for (NntzEntityDef def : NntzEntityDefs.ALL) {
            float w = def.width() * def.scale();
            float h = def.height() * def.scale();
            if (def.kind() == NntzEntityDef.Kind.EFFECT) {
                RegistryObject<EntityType<NntzEffectEntity>> holder = ENTITIES.register(def.name(),
                        () -> EntityType.Builder.<NntzEffectEntity>of((t, l) -> new NntzEffectEntity(t, l, def), MobCategory.MISC)
                                .sized(w, h).clientTrackingRange(10).build(def.name()));
                EFFECTS.add(new Registered<>(def, holder));
            } else {
                RegistryObject<EntityType<NntzEntity>> holder = ENTITIES.register(def.name(),
                        () -> EntityType.Builder.<NntzEntity>of((t, l) -> new NntzEntity(t, l, def), NntzSpawns.spawnable(def) ? NntzSpawns.category(def) : MobCategory.CREATURE)
                                .sized(w, h).clientTrackingRange(10).build(def.name()));
                MOBS.add(new Registered<>(def, holder));
                // Nether / End variants only exist because Bedrock needs one entity per dimension; Java doesn't, so no egg.
                // (The entities are still registered, /summon nntz:<name>_nether works.)
                if ((!def.group().equals("nether") && !def.group().equals("end")) || def.name().equals("furriel_end")) { // furriel_end (Furriel Archangel) is the exception
                    RegistryObject<Item> egg = ITEMS.register(def.name() + "_spawn_egg",
                            () -> new ForgeSpawnEggItem(holder, def.eggPrimary(), def.eggSecondary(), new Item.Properties()));
                    EGGS.add(egg::get);
                }
            }
        }
        for (NntzSwords.Def sword : NntzSwords.ALL) {
            RegistryObject<Item> item = ITEMS.register(sword.name(), () -> new NntzSwordItem(sword));
            SWORDS.add(item::get);
        }
        // Player transformations (were helmets in the Bedrock addon): right-click to transform / revert.
        for (NntzFormDefs.Form form : NntzFormDefs.ALL) {
            RegistryObject<Item> item = ITEMS.register("transform_" + form.id(), () -> new NntzTransformItem(form));
            FORM_ITEMS.add(item::get);
        }
        RegistryObject<Item> removeItem = ITEMS.register("transform_remove", () -> new NntzTransformItem(null));
        FORM_ITEMS.add(removeItem::get);
        TABS.register("main", () -> CreativeModeTab.builder()
                .title(Component.translatable("itemGroup." + MODID + ".main"))
                .icon(() -> new ItemStack(Items.NETHER_STAR))
                .displayItems((params, output) -> {
                    SWORDS.forEach(sword -> output.accept(sword.get()));
                    PORTED.forEach(item -> output.accept(item.get()));
                    FORM_ITEMS.forEach(form -> output.accept(form.get()));
                    EGGS.forEach(egg -> output.accept(egg.get()));
                })
                .build());
    }

    /** Entity type of an effect/projectile entity by registry name, or null. */
    public static EntityType<NntzEffectEntity> effectType(String name) {
        for (Registered<NntzEffectEntity> r : EFFECTS) {
            if (r.def().name().equals(name)) return r.type().get();
        }
        return null;
    }

    /** Entity type of a walking mob by registry name, or null. */
    public static EntityType<NntzEntity> mobType(String name) {
        for (Registered<NntzEntity> r : MOBS) {
            if (r.def().name().equals(name)) return r.type().get();
        }
        return null;
    }

    public NntzMod() {
        IEventBus modBus = FMLJavaModLoadingContext.get().getModEventBus();
        NntzHealthCap.lift(); // vanilla clamps max_health to 1024; must happen before attributes are built
        ModLoadingContext.get().registerConfig(ModConfig.Type.COMMON, NntzConfig.SPEC);
        ModLoadingContext.get().registerConfig(ModConfig.Type.CLIENT, NntzClientConfig.SPEC); // nntz-client.toml (aura options)
        ModLoadingContext.get().registerConfig(ModConfig.Type.COMMON, NntzBondConfig.SPEC, "nntz-bonds.toml"); // servants + guardian angel
        ENTITIES.register(modBus);
        BLOCKS.register(modBus);
        RECIPE_TYPES.register(modBus);
        RECIPE_SERIALIZERS.register(modBus);
        BIOME_MODIFIERS.register(modBus);
        ITEMS.register(modBus);
        TABS.register(modBus);
        NntzParticles.PARTICLES.register(modBus);
        NntzFormSync.setup();
        modBus.addListener(NntzMod::registerAttributes);
        modBus.addListener(NntzSpawns::registerPlacements);
        modBus.addListener(NntzMod::registerConditions);
        MinecraftForge.EVENT_BUS.addListener(NntzDimensionSpawner::onLevelTick);
    }

    private static void registerAttributes(EntityAttributeCreationEvent event) {
        for (Registered<NntzEntity> r : MOBS) {
            event.put(r.type().get(), NntzEntity.createAttributes(r.def()).build());
        }
    }

    private static void registerConditions(RegisterEvent event) {
        if (event.getRegistryKey().equals(ForgeRegistries.Keys.RECIPE_SERIALIZERS)) {
            CraftingHelper.register(CraftsEnabledCondition.Serializer.INSTANCE);
        }
    }
}

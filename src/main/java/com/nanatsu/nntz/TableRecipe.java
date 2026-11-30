package com.nanatsu.nntz;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.HolderLookup;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.ShapedRecipePattern;
import net.minecraft.world.level.Level;

/**
 * A shaped 3x3 recipe that can only be crafted at one of the addon's tables (the Bedrock "magic_table" / "holy_table"
 * crafting tags). Same json as {@code minecraft:crafting_shaped} (pattern, key, result) with type
 * {@code nntz:magic_table} or {@code nntz:holy_table}. Empty pattern slots are spaces.
 */
public class TableRecipe implements Recipe<CraftingInput> {
    public enum Kind { MAGIC, HOLY }

    final Kind kind;
    final String group;
    final ShapedRecipePattern pattern;
    final ItemStack result;

    public TableRecipe(Kind kind, String group, ShapedRecipePattern pattern, ItemStack result) {
        this.kind = kind;
        this.group = group;
        this.pattern = pattern;
        this.result = result;
    }

    @Override
    public boolean matches(CraftingInput input, Level level) {
        return pattern.matches(input);
    }

    @Override
    public ItemStack assemble(CraftingInput input, HolderLookup.Provider registries) {
        return result.copy();
    }

    @Override
    public boolean canCraftInDimensions(int width, int height) {
        return width >= pattern.width() && height >= pattern.height();
    }

    @Override
    public ItemStack getResultItem(HolderLookup.Provider registries) {
        return result;
    }

    @Override
    public String getGroup() {
        return group;
    }

    /** Hidden from the vanilla recipe book (it only knows the normal crafting grid). */
    @Override
    public boolean isSpecial() {
        return true;
    }

    @Override
    public RecipeSerializer<?> getSerializer() {
        return kind == Kind.MAGIC ? NntzMod.MAGIC_SERIALIZER.get() : NntzMod.HOLY_SERIALIZER.get();
    }

    @Override
    public RecipeType<?> getType() {
        return type(kind);
    }

    public static RecipeType<TableRecipe> type(Kind kind) {
        return kind == Kind.MAGIC ? NntzMod.MAGIC_TYPE.get() : NntzMod.HOLY_TYPE.get();
    }

    public static class Serializer implements RecipeSerializer<TableRecipe> {
        private final MapCodec<TableRecipe> codec;
        private final StreamCodec<RegistryFriendlyByteBuf, TableRecipe> stream;

        public Serializer(Kind kind) {
            this.codec = RecordCodecBuilder.mapCodec(i -> i.group(
                    Codec.STRING.optionalFieldOf("group", "").forGetter(r -> r.group),
                    ShapedRecipePattern.MAP_CODEC.forGetter(r -> r.pattern),
                    ItemStack.STRICT_CODEC.fieldOf("result").forGetter(r -> r.result)
            ).apply(i, (group, pattern, result) -> new TableRecipe(kind, group, pattern, result)));
            this.stream = StreamCodec.composite(
                    ByteBufCodecs.STRING_UTF8, r -> r.group,
                    ShapedRecipePattern.STREAM_CODEC, r -> r.pattern,
                    ItemStack.STREAM_CODEC, r -> r.result,
                    (group, pattern, result) -> new TableRecipe(kind, group, pattern, result));
        }

        @Override
        public MapCodec<TableRecipe> codec() {
            return codec;
        }

        @Override
        public StreamCodec<RegistryFriendlyByteBuf, TableRecipe> streamCodec() {
            return stream;
        }
    }
}

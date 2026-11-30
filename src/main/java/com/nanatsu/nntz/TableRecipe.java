package com.nanatsu.nntz;

import com.google.gson.JsonObject;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.level.Level;

/**
 * A shaped 3x3 recipe that can only be crafted at one of the addon's tables (the Bedrock "magic_table" / "holy_table"
 * crafting tags). Same json as {@code minecraft:crafting_shaped} (pattern, key, result) with type
 * {@code nntz:magic_table} or {@code nntz:holy_table}. Empty pattern slots are spaces.
 * <p>
 * On 1.20.1 there is no {@code ShapedRecipePattern}, so the pattern is held by a vanilla {@link ShapedRecipe} used as a
 * delegate for matching and for both the json and network serialization.
 */
public class TableRecipe implements Recipe<CraftingContainer> {
    public enum Kind { MAGIC, HOLY }

    final Kind kind;
    final String group;
    final ShapedRecipe pattern;
    final ItemStack result;

    public TableRecipe(Kind kind, String group, ShapedRecipe pattern, ItemStack result) {
        this.kind = kind;
        this.group = group;
        this.pattern = pattern;
        this.result = result;
    }

    @Override
    public boolean matches(CraftingContainer input, Level level) {
        return pattern.matches(input, level);
    }

    @Override
    public ItemStack assemble(CraftingContainer input, RegistryAccess registries) {
        return result.copy();
    }

    @Override
    public boolean canCraftInDimensions(int width, int height) {
        return pattern.canCraftInDimensions(width, height);
    }

    @Override
    public ItemStack getResultItem(RegistryAccess registries) {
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
    public ResourceLocation getId() {
        return pattern.getId();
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

    /**
     * Same json / network format as {@code minecraft:crafting_shaped}; the actual pattern / key / result parsing is
     * delegated to the vanilla {@link ShapedRecipe.Serializer}, reused for both reading and writing.
     */
    public static class Serializer implements RecipeSerializer<TableRecipe> {
        private final Kind kind;
        private final ShapedRecipe.Serializer delegate = new ShapedRecipe.Serializer();

        public Serializer(Kind kind) {
            this.kind = kind;
        }

        @Override
        public TableRecipe fromJson(ResourceLocation id, JsonObject json) {
            ShapedRecipe shaped = delegate.fromJson(id, json);
            return new TableRecipe(kind, shaped.getGroup(), shaped, shaped.getResultItem(RegistryAccess.EMPTY));
        }

        @Override
        public TableRecipe fromNetwork(ResourceLocation id, FriendlyByteBuf buffer) {
            ShapedRecipe shaped = delegate.fromNetwork(id, buffer);
            return new TableRecipe(kind, shaped.getGroup(), shaped, shaped.getResultItem(RegistryAccess.EMPTY));
        }

        @Override
        public void toNetwork(FriendlyByteBuf buffer, TableRecipe recipe) {
            delegate.toNetwork(buffer, recipe.pattern);
        }
    }
}

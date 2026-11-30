package com.nanatsu.nntz;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.MobSpawnSettings;
import net.neoforged.neoforge.common.world.BiomeModifier;
import net.neoforged.neoforge.common.world.MobSpawnSettingsBuilder;
import net.neoforged.neoforge.common.world.ModifiableBiomeInfo;

/** Adds every spawnable nntz mob to the biomes its {@link NntzSpawns.Rule} matches (taiga, desert, land, Nether, Aether). */
public record NntzSpawnModifier() implements BiomeModifier {
    public static final MapCodec<NntzSpawnModifier> CODEC = MapCodec.unit(NntzSpawnModifier::new);

    @Override
    public void modify(Holder<Biome> biome, Phase phase, ModifiableBiomeInfo.BiomeInfo.Builder builder) {
        if (phase != Phase.ADD) return;
        MobSpawnSettingsBuilder spawns = builder.getMobSpawnSettings();
        for (NntzMod.Registered<NntzEntity> r : NntzMod.MOBS) {
            NntzEntityDef d = r.def();
            if (!NntzSpawns.spawnable(d)) continue;
            NntzSpawns.Rule rule = NntzSpawns.ruleFor(d, biome);
            if (rule == null) continue;
            spawns.addSpawn(NntzSpawns.category(d),
                    new MobSpawnSettings.SpawnerData(r.type().get(), NntzSpawns.weight(d, rule), rule.min(), rule.max()));
        }
    }

    @Override
    public MapCodec<? extends BiomeModifier> codec() {
        return CODEC;
    }
}

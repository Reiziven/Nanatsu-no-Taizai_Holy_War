package com.nanatsu.nntz;

import com.mojang.serialization.Codec;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.MobSpawnSettings;
import net.minecraftforge.common.world.BiomeModifier;
import net.minecraftforge.common.world.ModifiableBiomeInfo;

/** Adds every spawnable nntz mob to the biomes its {@link NntzSpawns.Rule} matches (taiga, desert, land, Nether, Aether). */
public record NntzSpawnModifier() implements BiomeModifier {
    public static final Codec<NntzSpawnModifier> CODEC = Codec.unit(NntzSpawnModifier::new);

    @Override
    public void modify(Holder<Biome> biome, Phase phase, ModifiableBiomeInfo.BiomeInfo.Builder builder) {
        if (phase != Phase.ADD) return;
        for (NntzMod.Registered<NntzEntity> r : NntzMod.MOBS) {
            NntzEntityDef d = r.def();
            if (!NntzSpawns.spawnable(d)) continue;
            NntzSpawns.Rule rule = NntzSpawns.ruleFor(d, biome);
            if (rule == null) continue;
            builder.getMobSpawnSettings().addSpawn(NntzSpawns.category(d),
                    new MobSpawnSettings.SpawnerData(r.type().get(), NntzSpawns.weight(d, rule), rule.min(), rule.max()));
        }
    }

    @Override
    public Codec<? extends BiomeModifier> codec() {
        return CODEC;
    }
}

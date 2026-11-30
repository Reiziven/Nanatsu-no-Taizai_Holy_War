package com.nanatsu.nntz;

import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/** Particle types added by the mod. The sprite and the behaviour live on the client (see NntzTwinkleParticle). */
public final class NntzParticles {
    private NntzParticles() {
    }

    public static final DeferredRegister<ParticleType<?>> PARTICLES = DeferredRegister.create(ForgeRegistries.PARTICLE_TYPES, NntzMod.MODID);

    /**
     * Slow blinking star. Parameters are packed in the "speed" arguments of addParticle:
     * x = RGB colour (0xRRGGBB), y = size, z = motion (NntzAura.RISE / DRIFT / FALL / STILL).
     */
    public static final RegistryObject<SimpleParticleType> TWINKLE =
            PARTICLES.register("twinkle", () -> new SimpleParticleType(false));
}

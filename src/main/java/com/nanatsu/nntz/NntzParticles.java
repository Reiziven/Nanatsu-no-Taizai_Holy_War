package com.nanatsu.nntz;

import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.Registries;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Particle types added by the mod. The sprite and the behaviour live on the client (see NntzTwinkleParticle). */
public final class NntzParticles {
    private NntzParticles() {
    }

    public static final DeferredRegister<ParticleType<?>> PARTICLES = DeferredRegister.create(Registries.PARTICLE_TYPE, NntzMod.MODID);

    /**
     * Slow blinking star. Parameters are packed in the "speed" arguments of addParticle:
     * x = RGB colour (0xRRGGBB), y = size, z = motion (NntzAura.RISE / DRIFT / FALL / STILL).
     */
    public static final DeferredHolder<ParticleType<?>, SimpleParticleType> TWINKLE =
            PARTICLES.register("twinkle", () -> new SimpleParticleType(false));
}

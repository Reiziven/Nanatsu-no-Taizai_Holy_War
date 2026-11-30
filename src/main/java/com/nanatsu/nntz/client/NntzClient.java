package com.nanatsu.nntz.client;

import com.nanatsu.nntz.NntzEffectEntity;
import com.nanatsu.nntz.NntzEntity;
import com.nanatsu.nntz.NntzMod;
import com.nanatsu.nntz.NntzParticles;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterParticleProvidersEvent;

@EventBusSubscriber(modid = NntzMod.MODID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class NntzClient {
    private NntzClient() {
    }

    @SubscribeEvent
    public static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        for (NntzMod.Registered<NntzEntity> r : NntzMod.MOBS) {
            event.registerEntityRenderer(r.type().get(), ctx -> new NntzRenderer<NntzEntity>(ctx, r.def()));
        }
        for (NntzMod.Registered<NntzEffectEntity> r : NntzMod.EFFECTS) {
            event.registerEntityRenderer(r.type().get(), ctx -> new NntzRenderer<NntzEffectEntity>(ctx, r.def()));
        }
    }

    @SubscribeEvent
    public static void registerParticles(RegisterParticleProvidersEvent event) {
        event.registerSpriteSet(NntzParticles.TWINKLE.get(), NntzTwinkleParticle.Provider::new);
    }
}

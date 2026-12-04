package com.nanatsu.nntz.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.nanatsu.nntz.NntzAngelNet;
import com.nanatsu.nntz.NntzMod;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/** H (rebindable in Controls) opens the guardian angel menu: pray, summon, dismiss, abilities. */
public final class NntzAngelKeys {
    private NntzAngelKeys() {}

    public static final KeyMapping OPEN = new KeyMapping("key.nntz.angel_menu", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_H, "key.categories.nntz");

    @EventBusSubscriber(modid = NntzMod.MODID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static final class Register {
        @SubscribeEvent
        public static void keys(RegisterKeyMappingsEvent event) {
            event.register(OPEN);
        }
    }

    @EventBusSubscriber(modid = NntzMod.MODID, value = Dist.CLIENT)
    public static final class Tick {
        @SubscribeEvent
        public static void onTick(ClientTickEvent.Post event) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null) return;
            while (OPEN.consumeClick()) {
                if (mc.screen != null) continue; // never over chat, inventory or another menu
                PacketDistributor.sendToServer(new NntzAngelNet.ActionPayload(NntzAngelNet.A_REFRESH, 0));
                mc.setScreen(new NntzAngelScreen());
            }
        }
    }
}

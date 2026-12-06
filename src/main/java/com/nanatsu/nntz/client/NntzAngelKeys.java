package com.nanatsu.nntz.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.nanatsu.nntz.NntzAngelNet;
import com.nanatsu.nntz.NntzFormSync;
import com.nanatsu.nntz.NntzMod;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

/** H (rebindable in Controls) opens the guardian angel menu: pray, summon, dismiss, abilities. */
public final class NntzAngelKeys {
    private NntzAngelKeys() {}

    public static final KeyMapping OPEN = new KeyMapping("key.nntz.angel_menu", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_H, "key.categories.nntz");

    @Mod.EventBusSubscriber(modid = NntzMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static final class Register {
        @SubscribeEvent
        public static void keys(RegisterKeyMappingsEvent event) {
            event.register(OPEN);
        }
    }

    @Mod.EventBusSubscriber(modid = NntzMod.MODID, value = Dist.CLIENT)
    public static final class Tick {
        @SubscribeEvent
        public static void onTick(TickEvent.ClientTickEvent event) {
            if (event.phase != TickEvent.Phase.END) return;
            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null) return;
            while (OPEN.consumeClick()) {
                if (mc.screen != null) continue; // never over chat, inventory or another menu
                NntzFormSync.CHANNEL.sendToServer(new NntzAngelNet.ActionMessage(NntzAngelNet.A_REFRESH, 0));
                mc.setScreen(new NntzAngelScreen());
            }
        }
    }
}

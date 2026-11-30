package com.nanatsu.nntz.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.nanatsu.nntz.NntzAbilitySwitch;
import com.nanatsu.nntz.NntzFormSync;
import com.nanatsu.nntz.NntzMod;
import com.nanatsu.nntz.NntzSwordItem;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

/** Up / Down arrow (rebindable in Controls) switch the ability of the sword in hand. */
public final class NntzAbilityKeys {
    private NntzAbilityKeys() {}

    private static final String CATEGORY = "key.categories.nntz";
    public static final KeyMapping NEXT = new KeyMapping("key.nntz.ability_next", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_UP, CATEGORY);
    public static final KeyMapping PREV = new KeyMapping("key.nntz.ability_prev", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_DOWN, CATEGORY);

    @Mod.EventBusSubscriber(modid = NntzMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static final class Register {
        @SubscribeEvent
        public static void keys(RegisterKeyMappingsEvent event) {
            event.register(NEXT);
            event.register(PREV);
        }
    }

    @Mod.EventBusSubscriber(modid = NntzMod.MODID, value = Dist.CLIENT)
    public static final class Tick {
        @SubscribeEvent
        public static void onTick(TickEvent.ClientTickEvent event) {
            if (event.phase != TickEvent.Phase.END) return;
            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null || mc.screen != null) return;
            boolean holding = mc.player.getMainHandItem().getItem() instanceof NntzSwordItem
                    || mc.player.getOffhandItem().getItem() instanceof NntzSwordItem;
            while (NEXT.consumeClick()) {
                if (holding) NntzFormSync.CHANNEL.sendToServer(new NntzAbilitySwitch.SwitchMessage(1));
            }
            while (PREV.consumeClick()) {
                if (holding) NntzFormSync.CHANNEL.sendToServer(new NntzAbilitySwitch.SwitchMessage(-1));
            }
        }
    }
}
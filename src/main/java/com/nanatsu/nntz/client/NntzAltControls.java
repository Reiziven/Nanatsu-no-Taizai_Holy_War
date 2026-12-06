package com.nanatsu.nntz.client;

import com.nanatsu.nntz.NntzAbilitySwitch;
import com.nanatsu.nntz.NntzForms;
import com.nanatsu.nntz.NntzFormSync;
import com.nanatsu.nntz.NntzMod;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

/**
 * Alt controls while transformed: hold the modifier key (Alt by default, rebindable) and scroll the mouse wheel to choose the ability (the hotbar does not scroll),
 * hold it and press the left button to use it (no attack). The abilities themselves live in NntzFormAbilities (server side).
 */
@Mod.EventBusSubscriber(modid = NntzMod.MODID, value = Dist.CLIENT)
public final class NntzAltControls {
    private NntzAltControls() {}

    /** True between an Alt + left click press and its release (held abilities such as Wind Manipulation). */
    private static boolean holding = false;

    /** Modifier key (default Left Alt), rebindable in Controls, so it does not clash with other mods. */
    public static final KeyMapping MODIFIER = new KeyMapping("key.nntz.alt_modifier", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_LEFT_ALT, "key.categories.nntz");

    @Mod.EventBusSubscriber(modid = NntzMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static final class Register {
        @SubscribeEvent
        public static void keys(RegisterKeyMappingsEvent event) {
            event.register(MODIFIER);
        }
    }

    /** True while the configured modifier key is held. */
    private static boolean modDown(Minecraft mc) {
        InputConstants.Key k = MODIFIER.getKey();
        if (k.getType() == InputConstants.Type.MOUSE) return GLFW.glfwGetMouseButton(mc.getWindow().getWindow(), k.getValue()) == GLFW.GLFW_PRESS;
        return k.getValue() != GLFW.GLFW_KEY_UNKNOWN && InputConstants.isKeyDown(mc.getWindow().getWindow(), k.getValue());
    }

    private static boolean active(Minecraft mc) {
        return mc.player != null && mc.screen == null && mc.mouseHandler.isMouseGrabbed() && NntzForms.current(mc.player) != null;
    }

    @SubscribeEvent
    public static void onScroll(InputEvent.MouseScrollingEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (!modDown(mc) || !active(mc)) return;
        double delta = event.getScrollDelta();
        if (delta == 0) return;
        event.setCanceled(true);
        NntzFormSync.CHANNEL.sendToServer(new NntzAbilitySwitch.FormAbilityMessage(delta > 0 ? 1 : -1));
    }

    @SubscribeEvent
    public static void onMouse(InputEvent.MouseButton.Pre event) {
        if (event.getButton() != GLFW.GLFW_MOUSE_BUTTON_LEFT) return;
        Minecraft mc = Minecraft.getInstance();
        if (event.getAction() == GLFW.GLFW_PRESS) {
            if (!modDown(mc) || !active(mc)) return;
            event.setCanceled(true); // no attack / block breaking
            holding = true;
            NntzFormSync.CHANNEL.sendToServer(new NntzAbilitySwitch.FormAbilityMessage(0));
        } else if (event.getAction() == GLFW.GLFW_RELEASE) {
            release();
        }
    }

    /** Alt or the left button was let go (or a screen opened): tell the server so held abilities end. */
    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !holding) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null || !modDown(mc)
                || GLFW.glfwGetMouseButton(mc.getWindow().getWindow(), GLFW.GLFW_MOUSE_BUTTON_LEFT) != GLFW.GLFW_PRESS) {
            release();
        }
    }

    private static void release() {
        if (!holding) return;
        holding = false;
        NntzFormSync.CHANNEL.sendToServer(new NntzAbilitySwitch.FormAbilityMessage(2));
    }
}

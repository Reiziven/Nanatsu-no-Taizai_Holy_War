package com.nanatsu.nntz.client;

import com.nanatsu.nntz.NntzAbilitySwitch;
import com.nanatsu.nntz.NntzForms;
import com.nanatsu.nntz.NntzFormSync;
import com.nanatsu.nntz.NntzMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

/**
 * Alt controls while transformed: hold Alt and scroll the mouse wheel to choose the ability (the hotbar does not scroll),
 * hold Alt and press the left button to use it (no attack). The abilities themselves live in NntzFormAbilities (server side).
 */
@Mod.EventBusSubscriber(modid = NntzMod.MODID, value = Dist.CLIENT)
public final class NntzAltControls {
    private NntzAltControls() {}

    /** True between an Alt + left click press and its release (held abilities such as Wind Manipulation). */
    private static boolean holding = false;

    private static boolean active(Minecraft mc) {
        return mc.player != null && mc.screen == null && mc.mouseHandler.isMouseGrabbed() && NntzForms.current(mc.player) != null;
    }

    @SubscribeEvent
    public static void onScroll(InputEvent.MouseScrollingEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (!Screen.hasAltDown() || !active(mc)) return;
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
            if (!Screen.hasAltDown() || !active(mc)) return;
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
        if (mc.player == null || mc.screen != null || !Screen.hasAltDown()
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

package com.nanatsu.nntz.client;

import com.nanatsu.nntz.NntzAura;
import com.nanatsu.nntz.NntzFormDefs;
import com.nanatsu.nntz.NntzForms;
import com.nanatsu.nntz.NntzMod;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;

/**
 * Client side of the transformations: the aura around transformed players (all players in view) and the hold-Space
 * jump of the local player. Movement is decided by the client, so the jump needs nothing on the server.
 */
@Mod.EventBusSubscriber(modid = NntzMod.MODID, value = Dist.CLIENT)
public final class NntzFormClient {
    private NntzFormClient() {
    }

    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Player p = event.player;
        if (!p.level().isClientSide) return;
        boolean local = p == Minecraft.getInstance().player;
        NntzFormDefs.Form form = NntzForms.current(p);
        if (form == null) {
            if (local) reset();
            return;
        }
        NntzAura.tickForm(p, form);
        if (local) tick(p, form);
    }

    /** Upward speed (blocks per tick) kept while Space is held. */
    private static final double SUSTAIN = 0.5D;
    /** Vanilla jump speed and the height it reaches (about 1.25 blocks). */
    private static final double VANILLA_JUMP = 0.42D;
    private static final double VANILLA_HEIGHT = coast(VANILLA_JUMP);

    private static final Map<String, Double> MAX_HEIGHT = new HashMap<>();
    private static boolean wasOnGround;
    private static boolean boosting;
    private static double startY;

    /** Height gained by a jump that starts with upward speed v and is then left to vanilla physics (gravity 0.08, drag 0.98). */
    private static double coast(double v) {
        double h = 0.0D;
        while (v > 0.0D) {
            h += v;
            v = (v - 0.08D) * 0.98D;
        }
        return h;
    }

    /**
     * The jump height of a transformation: what its jump level used to give as a plain (tap) jump, i.e. the vanilla
     * jump plus 0.1 of upward speed per level (capped at +0.8). Forms without a jump level keep the vanilla height.
     */
    public static double maxHeight(NntzFormDefs.Form form) {
        return MAX_HEIGHT.computeIfAbsent(form.id(), id -> {
            int amp = -1;
            for (NntzFormDefs.Effect e : form.effects()) if (e.id().equals("jump_boost")) amp = Math.max(amp, e.amplifier());
            return amp < 0 ? VANILLA_HEIGHT : coast(VANILLA_JUMP + Math.min(0.1D * (amp + 1), 0.8D));
        });
    }

    /** Slow falling (1.21 lowers the gravity attribute by 60%, 1.20.1 has none): cancel 60% of gravity while falling. */
    private static void slowFall(Player p, NntzFormDefs.Form form) {
        boolean has = false;
        for (NntzFormDefs.Effect e : form.effects()) if (e.id().equals("slow_falling")) has = true;
        if (!has || p.onGround() || p.isInWater() || p.isInLava() || p.getAbilities().flying || p.isFallFlying()) return;
        Vec3 m = p.getDeltaMovement();
        if (m.y < 0.0D) p.setDeltaMovement(m.x, m.y + 0.08D * 0.6D, m.z);
    }

    public static void reset() {
        boosting = false;
        wasOnGround = false;
    }

    /**
     * Local player, once per tick, only while transformed. A tap is a normal jump; holding Space keeps pushing the
     * player up until the jump reaches the height of the form. Letting go (or hitting a ceiling) ends it at once.
     */
    public static void tick(Player p, NntzFormDefs.Form form) {
        slowFall(p, form);
        double max = maxHeight(form);
        if (max <= VANILLA_HEIGHT + 0.05D) return;
        boolean held = Minecraft.getInstance().options.keyJump.isDown();
        if (p.onGround()) {
            wasOnGround = true;
            boosting = false;
            startY = p.getY();
            return;
        }
        Vec3 m = p.getDeltaMovement();
        if (wasOnGround) { // the first tick in the air: only a real jump (going up with Space down) starts the boost
            wasOnGround = false;
            boosting = held && m.y > 0.0D;
        }
        if (!boosting) return;
        if (!held || m.y <= 0.0D || p.isInWater() || p.isInLava() || p.onClimbable() || p.isFallFlying()
                || p.isPassenger() || p.getAbilities().flying) {
            boosting = false;
            return;
        }
        double gained = p.getY() - startY;
        double v = Math.max(m.y, SUSTAIN);
        if (gained + coast(v) >= max) {
            // close to the limit: pick the speed that makes the jump end exactly at the form's height, then let physics finish it
            double lo = m.y, hi = v;
            for (int i = 0; i < 12; i++) {
                double mid = (lo + hi) * 0.5D;
                if (gained + coast(mid) >= max) hi = mid; else lo = mid;
            }
            v = Math.max(m.y, lo);
            boosting = false;
        }
        p.setDeltaMovement(m.x, v, m.z);
    }
}

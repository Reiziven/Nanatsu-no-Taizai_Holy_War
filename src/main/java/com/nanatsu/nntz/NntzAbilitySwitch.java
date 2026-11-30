package com.nanatsu.nntz;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Client -> server: the player pressed the "next / previous ability" key while holding a sword with several abilities. */
public final class NntzAbilitySwitch {
    private NntzAbilitySwitch() {}

    public record SwitchMessage(int step) {
        public static void encode(SwitchMessage msg, FriendlyByteBuf buf) {
            buf.writeVarInt(msg.step());
        }

        public static SwitchMessage decode(FriendlyByteBuf buf) {
            return new SwitchMessage(buf.readVarInt());
        }

        public static void handle(SwitchMessage msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                ServerPlayer player = context.getSender();
                if (player == null) return;
                int step = msg.step() >= 0 ? 1 : -1;
                for (InteractionHand hand : InteractionHand.values()) {
                    ItemStack stack = player.getItemInHand(hand);
                    int mode = NntzSwordItem.cycleMode(stack, step);
                    if (mode < 0) continue;
                    player.stopUsingItem(); // never switch in the middle of charging the nebula
                    player.displayClientMessage(Component.translatable(NntzSwordItem.abilityKey(stack)), true);
                    return;
                }
            });
            context.setPacketHandled(true);
        }
    }

    /** Client -> server, while transformed: Alt + scroll ({@code action} +1 / -1 = choose the next / previous ability) or Alt + left click (0 = use it, 2 = the buttons were let go). */
    public record FormAbilityMessage(int action) {
        public static void encode(FormAbilityMessage msg, FriendlyByteBuf buf) {
            buf.writeVarInt(msg.action());
        }

        public static FormAbilityMessage decode(FriendlyByteBuf buf) {
            return new FormAbilityMessage(buf.readVarInt());
        }

        public static void handle(FormAbilityMessage msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                ServerPlayer player = context.getSender();
                if (player == null) return;
                if (msg.action() == 2) { // Alt + left click let go (held abilities)
                    NntzWindControl.stop(player);
                    NntzWaterControl.stop(player);
                NntzSkills.stopHeld(player);
                    return;
                }
                if (NntzForms.current(player) == null) return;
                if (msg.action() == 0) NntzFormAbilities.use(player);
                else NntzFormAbilities.select(player, msg.action());
            });
            context.setPacketHandled(true);
        }
    }
}

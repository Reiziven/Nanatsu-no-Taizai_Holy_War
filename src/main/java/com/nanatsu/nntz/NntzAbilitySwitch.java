package com.nanatsu.nntz;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/** Client -> server: the player pressed the "next / previous ability" key while holding a sword with several abilities. */
public final class NntzAbilitySwitch {
    private NntzAbilitySwitch() {}

    public record SwitchPayload(int step) implements CustomPacketPayload {
        public static final Type<SwitchPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(NntzMod.MODID, "ability_switch"));
        public static final StreamCodec<RegistryFriendlyByteBuf, SwitchPayload> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, SwitchPayload::step, SwitchPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client -> server, while transformed: Alt + scroll ({@code action} +1 / -1 = choose the next / previous ability) or Alt + left click (0 = use it, 2 = the buttons were let go). */
    public record FormAbilityPayload(int action) implements CustomPacketPayload {
        public static final Type<FormAbilityPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(NntzMod.MODID, "form_ability"));
        public static final StreamCodec<RegistryFriendlyByteBuf, FormAbilityPayload> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, FormAbilityPayload::action, FormAbilityPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void register(PayloadRegistrar registrar) {
        registrar.playToServer(FormAbilityPayload.TYPE, FormAbilityPayload.CODEC, (payload, context) -> context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            if (payload.action() == 2) { // Alt + left click let go (held abilities)
                NntzWindControl.stop(player);
                NntzWaterControl.stop(player);
                NntzSkills.stopHeld(player);
                return;
            }
            if (NntzForms.current(player) == null) return;
            if (payload.action() == 0) NntzFormAbilities.use(player);
            else NntzFormAbilities.select(player, payload.action());
        }));
        registrar.playToServer(SwitchPayload.TYPE, SwitchPayload.CODEC, (payload, context) -> context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            int step = payload.step() >= 0 ? 1 : -1;
            for (InteractionHand hand : InteractionHand.values()) {
                ItemStack stack = player.getItemInHand(hand);
                int mode = NntzSwordItem.cycleMode(stack, step);
                if (mode < 0) continue;
                player.stopUsingItem(); // never switch in the middle of charging the nebula
                player.displayClientMessage(Component.translatable(NntzSwordItem.abilityKey(stack)), true);
                return;
            }
        }));
    }
}

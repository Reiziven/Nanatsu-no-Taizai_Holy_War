package com.nanatsu.nntz;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Tells clients which form a player is in, so the form models can be drawn on them. */
public final class NntzFormSync {
    private NntzFormSync() {}

    /** Client side: entity id of a player -> form id. */
    private static final Map<Integer, String> CLIENT_FORMS = new ConcurrentHashMap<>();

    public record FormPayload(int entityId, String form) implements CustomPacketPayload {
        public static final Type<FormPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(NntzMod.MODID, "form"));
        public static final StreamCodec<RegistryFriendlyByteBuf, FormPayload> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, FormPayload::entityId,
                ByteBufCodecs.STRING_UTF8, FormPayload::form,
                FormPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Server -> client: the entity's body is water until the given game time (0 = no longer). */
    public record WaterPayload(int entityId, long until) implements CustomPacketPayload {
        public static final Type<WaterPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(NntzMod.MODID, "water_form"));
        public static final StreamCodec<RegistryFriendlyByteBuf, WaterPayload> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, WaterPayload::entityId,
                ByteBufCodecs.VAR_LONG, WaterPayload::until,
                WaterPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void registerPayloads(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        NntzAbilitySwitch.register(registrar);
        NntzAngelNet.register(registrar); // guardian angel menu
        registrar.playToClient(WaterPayload.TYPE, WaterPayload.CODEC,
                (payload, context) -> context.enqueueWork(() -> NntzWaterForm.clientSet(payload.entityId(), payload.until())));
        registrar.playToClient(FormPayload.TYPE, FormPayload.CODEC, (payload, context) -> context.enqueueWork(() -> {
            if (payload.form().isEmpty()) CLIENT_FORMS.remove(payload.entityId());
            else CLIENT_FORMS.put(payload.entityId(), payload.form());
        }));
    }

    /** Client side lookup, "" = not transformed. */
    public static String clientForm(Entity player) {
        return CLIENT_FORMS.getOrDefault(player.getId(), "");
    }

    /** Server side: tell everyone tracking {@code player} (and the player) about the current form. */
    public static void broadcast(ServerPlayer player, String formId) {
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(player, new FormPayload(player.getId(), formId));
    }

    /** Server side: tell everyone tracking {@code entity} (and the entity, if it is a player) that its body is water until {@code until}. */
    public static void broadcastWater(Entity entity, long until) {
        WaterPayload payload = new WaterPayload(entity.getId(), until);
        if (entity instanceof ServerPlayer sp) PacketDistributor.sendToPlayersTrackingEntityAndSelf(sp, payload);
        else PacketDistributor.sendToPlayersTrackingEntity(entity, payload);
    }

    /** Server side: tell one player about {@code target}'s form. */
    public static void sendTo(ServerPlayer receiver, ServerPlayer target, String formId) {
        PacketDistributor.sendToPlayer(receiver, new FormPayload(target.getId(), formId));
    }
}

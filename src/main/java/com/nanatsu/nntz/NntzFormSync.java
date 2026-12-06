package com.nanatsu.nntz;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/** Tells clients which form a player is in, so the form models can be drawn on them. Also hosts the ability-switch packet. */
public final class NntzFormSync {
    private NntzFormSync() {}

    private static final String PROTOCOL = "1";
    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(NntzMod.MODID, "main"),
            () -> PROTOCOL, PROTOCOL::equals, PROTOCOL::equals);

    /** Client side: entity id of a player -> form id. */
    private static final Map<Integer, String> CLIENT_FORMS = new ConcurrentHashMap<>();

    public record FormMessage(int entityId, String form) {
        public static void encode(FormMessage msg, FriendlyByteBuf buf) {
            buf.writeVarInt(msg.entityId());
            buf.writeUtf(msg.form());
        }

        public static FormMessage decode(FriendlyByteBuf buf) {
            return new FormMessage(buf.readVarInt(), buf.readUtf());
        }

        public static void handle(FormMessage msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                if (msg.form().isEmpty()) CLIENT_FORMS.remove(msg.entityId());
                else CLIENT_FORMS.put(msg.entityId(), msg.form());
            });
            context.setPacketHandled(true);
        }
    }

    /** Server -> client: the entity's body is water until the given game time (0 = no longer). */
    public record WaterMessage(int entityId, long until) {
        public static void encode(WaterMessage msg, FriendlyByteBuf buf) {
            buf.writeVarInt(msg.entityId());
            buf.writeVarLong(msg.until());
        }

        public static WaterMessage decode(FriendlyByteBuf buf) {
            return new WaterMessage(buf.readVarInt(), buf.readVarLong());
        }

        public static void handle(WaterMessage msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> NntzWaterForm.clientSet(msg.entityId(), msg.until()));
            context.setPacketHandled(true);
        }
    }

    /** Registers the network messages (called once from the mod constructor). */
    public static void setup() {
        int id = 0;
        CHANNEL.registerMessage(id++, FormMessage.class, FormMessage::encode, FormMessage::decode, FormMessage::handle);
        CHANNEL.registerMessage(id++, NntzAbilitySwitch.SwitchMessage.class,
                NntzAbilitySwitch.SwitchMessage::encode, NntzAbilitySwitch.SwitchMessage::decode, NntzAbilitySwitch.SwitchMessage::handle);
        CHANNEL.registerMessage(id++, NntzAbilitySwitch.FormAbilityMessage.class,
                NntzAbilitySwitch.FormAbilityMessage::encode, NntzAbilitySwitch.FormAbilityMessage::decode, NntzAbilitySwitch.FormAbilityMessage::handle);
        CHANNEL.registerMessage(id++, WaterMessage.class, WaterMessage::encode, WaterMessage::decode, WaterMessage::handle);
        id = NntzAngelNet.register(CHANNEL, id); // guardian angel menu
    }

    /** Server side: tell everyone tracking {@code entity} (and the entity, if it is a player) that its body is water until {@code until}. */
    public static void broadcastWater(Entity entity, long until) {
        WaterMessage msg = new WaterMessage(entity.getId(), until);
        if (entity instanceof ServerPlayer sp) CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> sp), msg);
        else CHANNEL.send(PacketDistributor.TRACKING_ENTITY.with(() -> entity), msg);
    }

    /** Client side lookup, "" = not transformed. */
    public static String clientForm(Entity player) {
        return CLIENT_FORMS.getOrDefault(player.getId(), "");
    }

    /** Server side: tell everyone tracking {@code player} (and the player) about the current form. */
    public static void broadcast(ServerPlayer player, String formId) {
        CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player), new FormMessage(player.getId(), formId));
    }

    /** Server side: tell one player about {@code target}'s form. */
    public static void sendTo(ServerPlayer receiver, ServerPlayer target, String formId) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> receiver), new FormMessage(target.getId(), formId));
    }
}

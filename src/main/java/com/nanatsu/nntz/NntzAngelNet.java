package com.nanatsu.nntz;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/** Network side of the guardian angel menu: the client asks for things, the server answers with the state to draw. */
public final class NntzAngelNet {
    private NntzAngelNet() {}

    // actions of the menu (client -> server)
    public static final int A_REFRESH = 0;
    public static final int A_PRAY = 1;
    public static final int A_SUMMON = 2;
    public static final int A_DISMISS = 3;
    public static final int A_TOGGLE_AUTO = 4;
    public static final int A_SET_VARIANT = 5;   // arg 0 = Furriel, 1 = Archangel
    public static final int A_UNLOCK = 6;
    public static final int A_TOGGLE_ROLE = 7;
    public static final int A_TOGGLE_ABILITY = 8; // arg = ability index: she may use it on her own
    public static final int A_CAST = 9;           // arg = ability index: use it now

    /** Everything the menu draws. */
    public record State(int bond, boolean prayed, boolean archangelUnlocked, int variant, boolean servant, boolean auto,
                        boolean present, int autoMask, int availMask, int[] cooldownSeconds, int prayerSeconds, int unlockLevel) {
        public static final State EMPTY = new State(0, false, false, 0, false, true, false, NntzAngelData.ALL_MASK, 3,
                new int[NntzAngelData.ABILITIES.length], 0, 60);

        static void encode(FriendlyByteBuf buf, State s) {
            buf.writeVarInt(s.bond);
            buf.writeBoolean(s.prayed);
            buf.writeBoolean(s.archangelUnlocked);
            buf.writeVarInt(s.variant);
            buf.writeBoolean(s.servant);
            buf.writeBoolean(s.auto);
            buf.writeBoolean(s.present);
            buf.writeVarInt(s.autoMask);
            buf.writeVarInt(s.availMask);
            for (int i = 0; i < NntzAngelData.ABILITIES.length; i++) buf.writeVarInt(s.cooldownSeconds[i]);
            buf.writeVarInt(s.prayerSeconds);
            buf.writeVarInt(s.unlockLevel);
        }

        static State decode(FriendlyByteBuf buf) {
            int bond = buf.readVarInt();
            boolean prayed = buf.readBoolean();
            boolean unlocked = buf.readBoolean();
            int variant = buf.readVarInt();
            boolean servant = buf.readBoolean();
            boolean auto = buf.readBoolean();
            boolean present = buf.readBoolean();
            int autoMask = buf.readVarInt();
            int avail = buf.readVarInt();
            int[] cds = new int[NntzAngelData.ABILITIES.length];
            for (int i = 0; i < cds.length; i++) cds[i] = buf.readVarInt();
            int prayer = buf.readVarInt();
            int unlockLevel = buf.readVarInt();
            return new State(bond, prayed, unlocked, variant, servant, auto, present, autoMask, avail, cds, prayer, unlockLevel);
        }
    }

    /** Client -> server: a button of the menu. */
    public record ActionPayload(int action, int arg) implements CustomPacketPayload {
        public static final Type<ActionPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(NntzMod.MODID, "angel_action"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ActionPayload> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, ActionPayload::action,
                ByteBufCodecs.VAR_INT, ActionPayload::arg,
                ActionPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Server -> client: what the menu draws. */
    public record StatePayload(State state) implements CustomPacketPayload {
        public static final Type<StatePayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(NntzMod.MODID, "angel_state"));
        public static final StreamCodec<RegistryFriendlyByteBuf, StatePayload> CODEC = StreamCodec.of(
                (buf, payload) -> State.encode(buf, payload.state()),
                buf -> new StatePayload(State.decode(buf)));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    // ------------------------------------------------------------------ client side store (plain data, no client classes)
    private static volatile State clientState = State.EMPTY;
    private static volatile int clientVersion = 0;

    public static State clientState() {
        return clientState;
    }

    public static int clientVersion() {
        return clientVersion;
    }

    // ------------------------------------------------------------------ plumbing
    /** Registers both payloads (called from {@link NntzFormSync#registerPayloads}). */
    static void register(PayloadRegistrar registrar) {
        registrar.playToServer(ActionPayload.TYPE, ActionPayload.CODEC, (payload, context) -> context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) NntzGuardianAngel.handleAction(player, payload.action(), payload.arg());
        }));
        registrar.playToClient(StatePayload.TYPE, StatePayload.CODEC, (payload, context) -> context.enqueueWork(() -> {
            clientState = payload.state();
            clientVersion++;
        }));
    }

    static void send(ServerPlayer player, State state) {
        PacketDistributor.sendToPlayer(player, new StatePayload(state));
    }
}

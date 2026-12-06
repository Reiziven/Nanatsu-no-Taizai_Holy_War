package com.nanatsu.nntz;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.function.Supplier;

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

        static void encode(State s, FriendlyByteBuf buf) {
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

    public record ActionMessage(int action, int arg) {
        public static void encode(ActionMessage msg, FriendlyByteBuf buf) {
            buf.writeVarInt(msg.action());
            buf.writeVarInt(msg.arg());
        }

        public static ActionMessage decode(FriendlyByteBuf buf) {
            return new ActionMessage(buf.readVarInt(), buf.readVarInt());
        }

        public static void handle(ActionMessage msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                ServerPlayer player = context.getSender();
                if (player != null) NntzGuardianAngel.handleAction(player, msg.action(), msg.arg());
            });
            context.setPacketHandled(true);
        }
    }

    public record StateMessage(State state) {
        public static void encode(StateMessage msg, FriendlyByteBuf buf) {
            State.encode(msg.state(), buf);
        }

        public static StateMessage decode(FriendlyByteBuf buf) {
            return new StateMessage(State.decode(buf));
        }

        public static void handle(StateMessage msg, Supplier<NetworkEvent.Context> ctx) {
            NetworkEvent.Context context = ctx.get();
            context.enqueueWork(() -> {
                clientState = msg.state();
                clientVersion++;
            });
            context.setPacketHandled(true);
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
    /** Registers both messages; returns the next free id. */
    static int register(SimpleChannel channel, int id) {
        channel.registerMessage(id++, ActionMessage.class, ActionMessage::encode, ActionMessage::decode, ActionMessage::handle);
        channel.registerMessage(id++, StateMessage.class, StateMessage::encode, StateMessage::decode, StateMessage::handle);
        return id;
    }

    static void send(ServerPlayer player, State state) {
        NntzFormSync.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new StateMessage(state));
    }
}

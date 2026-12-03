package dev.ut.phone;

import dev.ut.UltimateTransportation;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;

import java.util.List;

/**
 * Server -> client: the messaging half of the smartphone data
 * (improvement session 2, messaging add-on). Sent immediately before
 * every {@link PhoneDataPayload} by {@code PhoneService.sendData}, so
 * the client always pairs fresh chat data with fresh phone data.
 *
 *  - players: the other players currently online (message targets).
 *  - threads: this player's conversations, most recent first, with a
 *    preview of the last message and the unread count.
 *  - openPartner: uuid of the conversation the player last opened
 *    ("" when none is open); openMessages is that conversation,
 *    oldest first.
 *
 * All of it is computed server-side from {@link MessageStore}; the
 * client only displays it.
 */
public record PhoneChatDataPayload(List<PlayerEntry> players, List<ThreadEntry> threads,
                                   String openPartner, List<ChatEntry> openMessages)
        implements CustomPayload {
    public static final Id<PhoneChatDataPayload> ID =
            new Id<>(UltimateTransportation.id("phone_chat_data"));

    public record PlayerEntry(String uuid, String name) {
        public static final PacketCodec<RegistryByteBuf, PlayerEntry> CODEC = PacketCodec.tuple(
                PacketCodecs.STRING, PlayerEntry::uuid,
                PacketCodecs.STRING, PlayerEntry::name,
                PlayerEntry::new);
    }

    public record ThreadEntry(String partnerUuid, String partnerName, String preview,
                              String time, int unread) {
        public static final PacketCodec<RegistryByteBuf, ThreadEntry> CODEC = PacketCodec.tuple(
                PacketCodecs.STRING, ThreadEntry::partnerUuid,
                PacketCodecs.STRING, ThreadEntry::partnerName,
                PacketCodecs.STRING, ThreadEntry::preview,
                PacketCodecs.STRING, ThreadEntry::time,
                PacketCodecs.INTEGER, ThreadEntry::unread,
                ThreadEntry::new);
    }

    public record ChatEntry(String senderName, boolean mine, String time, String text) {
        public static final PacketCodec<RegistryByteBuf, ChatEntry> CODEC = PacketCodec.tuple(
                PacketCodecs.STRING, ChatEntry::senderName,
                PacketCodecs.BOOLEAN, ChatEntry::mine,
                PacketCodecs.STRING, ChatEntry::time,
                PacketCodecs.STRING, ChatEntry::text,
                ChatEntry::new);
    }

    public static final PacketCodec<RegistryByteBuf, PhoneChatDataPayload> CODEC = PacketCodec.tuple(
            PlayerEntry.CODEC.collect(PacketCodecs.toList()), PhoneChatDataPayload::players,
            ThreadEntry.CODEC.collect(PacketCodecs.toList()), PhoneChatDataPayload::threads,
            PacketCodecs.STRING, PhoneChatDataPayload::openPartner,
            ChatEntry.CODEC.collect(PacketCodecs.toList()), PhoneChatDataPayload::openMessages,
            PhoneChatDataPayload::new);

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}

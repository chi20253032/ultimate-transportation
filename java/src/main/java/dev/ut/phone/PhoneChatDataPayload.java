package dev.ut.phone;

import dev.ut.UltimateTransportation;
import java.util.List;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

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
        implements CustomPacketPayload {
    public static final Type<PhoneChatDataPayload> ID =
            new Type<>(UltimateTransportation.id("phone_chat_data"));

    public record PlayerEntry(String uuid, String name) {
        public static final StreamCodec<RegistryFriendlyByteBuf, PlayerEntry> CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, PlayerEntry::uuid,
                ByteBufCodecs.STRING_UTF8, PlayerEntry::name,
                PlayerEntry::new);
    }

    public record ThreadEntry(String partnerUuid, String partnerName, String preview,
                              String time, int unread) {
        public static final StreamCodec<RegistryFriendlyByteBuf, ThreadEntry> CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, ThreadEntry::partnerUuid,
                ByteBufCodecs.STRING_UTF8, ThreadEntry::partnerName,
                ByteBufCodecs.STRING_UTF8, ThreadEntry::preview,
                ByteBufCodecs.STRING_UTF8, ThreadEntry::time,
                ByteBufCodecs.INT, ThreadEntry::unread,
                ThreadEntry::new);
    }

    public record ChatEntry(String senderName, boolean mine, String time, String text) {
        public static final StreamCodec<RegistryFriendlyByteBuf, ChatEntry> CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, ChatEntry::senderName,
                ByteBufCodecs.BOOL, ChatEntry::mine,
                ByteBufCodecs.STRING_UTF8, ChatEntry::time,
                ByteBufCodecs.STRING_UTF8, ChatEntry::text,
                ChatEntry::new);
    }

    public static final StreamCodec<RegistryFriendlyByteBuf, PhoneChatDataPayload> CODEC = StreamCodec.composite(
            PlayerEntry.CODEC.apply(ByteBufCodecs.list()), PhoneChatDataPayload::players,
            ThreadEntry.CODEC.apply(ByteBufCodecs.list()), PhoneChatDataPayload::threads,
            ByteBufCodecs.STRING_UTF8, PhoneChatDataPayload::openPartner,
            ChatEntry.CODEC.apply(ByteBufCodecs.list()), PhoneChatDataPayload::openMessages,
            PhoneChatDataPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return ID;
    }
}

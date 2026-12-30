package dev.ut.phone;

import dev.ut.UltimateTransportation;
import java.util.List;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Server -> client: everything the smartphone screen shows, computed
 * server-side (improvement session 2, team C).
 *
 *  - taxiStatus: one line describing the taxi situation for this player
 *    (en route / arrived / riding / how many taxis are free).
 *  - vehicles: the road vehicles this player holds a key for, with the
 *    facts the management tab displays (distance, battery, lock state,
 *    whether the vehicle is currently driving itself somewhere).
 *  - notices: the player's recent vehicle-related notifications,
 *    newest first (see {@link NotifyLog}).
 *  - taxiDestinations / taxiChosen: the ride destination candidates
 *    of the player's taxi session (parking blocks, stations and
 *    structures around the taxi, nearest first) and the label of the
 *    chosen one ("" while none is chosen). Empty when the player has
 *    no taxi session or the taxi is still on its way to the pickup.
 *  - snsPosts: the SNS timeline (improvement session 5, team S),
 *    newest first, already resolved for the receiving player
 *    (like state and own-post flag included). Built by
 *    {@code dev.ut.sns.SnsService}.
 */
public record PhoneDataPayload(String taxiStatus, List<VehicleEntry> vehicles,
                               List<String> notices,
                               List<TaxiDestEntry> taxiDestinations, String taxiChosen,
                               // session5-sns
                               List<SnsPostEntry> snsPosts)
        implements CustomPacketPayload {
    public static final Type<PhoneDataPayload> ID =
            new Type<>(UltimateTransportation.id("phone_data"));

    public record VehicleEntry(String uuid, String label, int distance, int battery,
                               boolean locked, boolean busy) {
        public static final StreamCodec<RegistryFriendlyByteBuf, VehicleEntry> CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, VehicleEntry::uuid,
                ByteBufCodecs.STRING_UTF8, VehicleEntry::label,
                ByteBufCodecs.INT, VehicleEntry::distance,
                ByteBufCodecs.INT, VehicleEntry::battery,
                ByteBufCodecs.BOOL, VehicleEntry::locked,
                ByteBufCodecs.BOOL, VehicleEntry::busy,
                VehicleEntry::new);
    }

    /** One ride destination candidate in the taxi tab. */
    public record TaxiDestEntry(String label, int distance, boolean chosen) {
        public static final StreamCodec<RegistryFriendlyByteBuf, TaxiDestEntry> CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, TaxiDestEntry::label,
                ByteBufCodecs.INT, TaxiDestEntry::distance,
                ByteBufCodecs.BOOL, TaxiDestEntry::chosen,
                TaxiDestEntry::new);
    }

    // session5-sns: one SNS timeline entry as the receiving player
    // sees it (liked = they already liked it, mine = their own post,
    // so the screens can offer delete only where it will succeed).
    public record SnsPostEntry(long id, String author, String time, String text,
                               int likes, boolean liked, boolean mine) {
        public static final StreamCodec<RegistryFriendlyByteBuf, SnsPostEntry> CODEC = StreamCodec.composite(
                ByteBufCodecs.LONG, SnsPostEntry::id,
                ByteBufCodecs.STRING_UTF8, SnsPostEntry::author,
                ByteBufCodecs.STRING_UTF8, SnsPostEntry::time,
                ByteBufCodecs.STRING_UTF8, SnsPostEntry::text,
                ByteBufCodecs.INT, SnsPostEntry::likes,
                ByteBufCodecs.BOOL, SnsPostEntry::liked,
                ByteBufCodecs.BOOL, SnsPostEntry::mine,
                SnsPostEntry::new);
    }

    public static final StreamCodec<RegistryFriendlyByteBuf, PhoneDataPayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8, PhoneDataPayload::taxiStatus,
            VehicleEntry.CODEC.apply(ByteBufCodecs.list()), PhoneDataPayload::vehicles,
            ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()), PhoneDataPayload::notices,
            TaxiDestEntry.CODEC.apply(ByteBufCodecs.list()), PhoneDataPayload::taxiDestinations,
            ByteBufCodecs.STRING_UTF8, PhoneDataPayload::taxiChosen,
            // session5-sns
            SnsPostEntry.CODEC.apply(ByteBufCodecs.list()), PhoneDataPayload::snsPosts,
            PhoneDataPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return ID;
    }
}

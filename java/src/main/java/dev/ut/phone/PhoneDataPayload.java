package dev.ut.phone;

import dev.ut.UltimateTransportation;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;

import java.util.List;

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
        implements CustomPayload {
    public static final Id<PhoneDataPayload> ID =
            new Id<>(UltimateTransportation.id("phone_data"));

    public record VehicleEntry(String uuid, String label, int distance, int battery,
                               boolean locked, boolean busy) {
        public static final PacketCodec<RegistryByteBuf, VehicleEntry> CODEC = PacketCodec.tuple(
                PacketCodecs.STRING, VehicleEntry::uuid,
                PacketCodecs.STRING, VehicleEntry::label,
                PacketCodecs.INTEGER, VehicleEntry::distance,
                PacketCodecs.INTEGER, VehicleEntry::battery,
                PacketCodecs.BOOLEAN, VehicleEntry::locked,
                PacketCodecs.BOOLEAN, VehicleEntry::busy,
                VehicleEntry::new);
    }

    /** One ride destination candidate in the taxi tab. */
    public record TaxiDestEntry(String label, int distance, boolean chosen) {
        public static final PacketCodec<RegistryByteBuf, TaxiDestEntry> CODEC = PacketCodec.tuple(
                PacketCodecs.STRING, TaxiDestEntry::label,
                PacketCodecs.INTEGER, TaxiDestEntry::distance,
                PacketCodecs.BOOLEAN, TaxiDestEntry::chosen,
                TaxiDestEntry::new);
    }

    // session5-sns: one SNS timeline entry as the receiving player
    // sees it (liked = they already liked it, mine = their own post,
    // so the screens can offer delete only where it will succeed).
    public record SnsPostEntry(long id, String author, String time, String text,
                               int likes, boolean liked, boolean mine) {
        public static final PacketCodec<RegistryByteBuf, SnsPostEntry> CODEC = PacketCodec.tuple(
                PacketCodecs.LONG, SnsPostEntry::id,
                PacketCodecs.STRING, SnsPostEntry::author,
                PacketCodecs.STRING, SnsPostEntry::time,
                PacketCodecs.STRING, SnsPostEntry::text,
                PacketCodecs.INTEGER, SnsPostEntry::likes,
                PacketCodecs.BOOLEAN, SnsPostEntry::liked,
                PacketCodecs.BOOLEAN, SnsPostEntry::mine,
                SnsPostEntry::new);
    }

    public static final PacketCodec<RegistryByteBuf, PhoneDataPayload> CODEC = PacketCodec.tuple(
            PacketCodecs.STRING, PhoneDataPayload::taxiStatus,
            VehicleEntry.CODEC.collect(PacketCodecs.toList()), PhoneDataPayload::vehicles,
            PacketCodecs.STRING.collect(PacketCodecs.toList()), PhoneDataPayload::notices,
            TaxiDestEntry.CODEC.collect(PacketCodecs.toList()), PhoneDataPayload::taxiDestinations,
            PacketCodecs.STRING, PhoneDataPayload::taxiChosen,
            // session5-sns
            SnsPostEntry.CODEC.collect(PacketCodecs.toList()), PhoneDataPayload::snsPosts,
            PhoneDataPayload::new);

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}

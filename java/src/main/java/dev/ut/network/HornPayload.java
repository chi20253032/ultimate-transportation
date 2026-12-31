package dev.ut.network;

import dev.ut.UltimateTransportation;
import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Server -> client: this vehicle sounds its horn. */
public record HornPayload(UUID vehicle) implements CustomPacketPayload {
    public static final Type<HornPayload> ID = new Type<>(UltimateTransportation.id("horn"));
    public static final StreamCodec<RegistryFriendlyByteBuf, HornPayload> CODEC =
            StreamCodec.composite(UUIDUtil.STREAM_CODEC, HornPayload::vehicle, HornPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return ID;
    }
}

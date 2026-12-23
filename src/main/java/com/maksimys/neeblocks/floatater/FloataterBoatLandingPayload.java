package com.maksimys.neeblocks.floatater;

import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Exact final boat pose; avoids stale rider-side position after landing. */
public record FloataterBoatLandingPayload(int entityId, UUID boatUuid,
        double x, double y, double z, float yaw, float pitch) implements CustomPacketPayload {
    public static final Type<FloataterBoatLandingPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath("neeblocks", "floatater_boat_landing"));
    public static final StreamCodec<RegistryFriendlyByteBuf, FloataterBoatLandingPayload> STREAM_CODEC =
            StreamCodec.of((buf, p) -> {
                buf.writeVarInt(p.entityId());
                buf.writeUUID(p.boatUuid());
                buf.writeDouble(p.x()); buf.writeDouble(p.y()); buf.writeDouble(p.z());
                buf.writeFloat(p.yaw()); buf.writeFloat(p.pitch());
            }, buf -> new FloataterBoatLandingPayload(buf.readVarInt(), buf.readUUID(),
                    buf.readDouble(), buf.readDouble(), buf.readDouble(),
                    buf.readFloat(), buf.readFloat()));
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("floatater-boat-landing-1").playToClient(TYPE, STREAM_CODEC,
                (p, ctx) -> ctx.enqueueWork(() ->
                        com.maksimys.neeblocks.client.FloataterBoatLandingClient.receive(p)));
    }
}

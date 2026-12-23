package com.maksimys.neeblocks.floatater;

import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/** Stage 20.9.11: authoritative hanging cell sent after the blocks are restored. */
public record FloataterFrameLandingPayload(int entityId, UUID frameUuid, BlockPos hangingCell)
        implements CustomPacketPayload {
    public static final Type<FloataterFrameLandingPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath("neeblocks", "floatater_frame_landing"));

    public static final StreamCodec<RegistryFriendlyByteBuf, FloataterFrameLandingPayload> STREAM_CODEC =
            StreamCodec.of((buffer, message) -> {
                buffer.writeVarInt(message.entityId());
                buffer.writeUUID(message.frameUuid());
                buffer.writeBlockPos(message.hangingCell());
            }, buffer -> new FloataterFrameLandingPayload(
                    buffer.readVarInt(), buffer.readUUID(), buffer.readBlockPos()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("floatater-frame-landing-1");
        registrar.playToClient(TYPE, STREAM_CODEC, (message, context) ->
                context.enqueueWork(() ->
                        com.maksimys.neeblocks.client.FloataterFrameLandingClient.receive(message)));
    }
}

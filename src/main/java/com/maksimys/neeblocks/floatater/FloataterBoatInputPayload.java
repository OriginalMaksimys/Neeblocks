package com.maksimys.neeblocks.floatater;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/** Only INPUT is transmitted. The server owns boat speed, platform bounds,
 * steering and the attachment offset; the client cannot request teleports. */
public record FloataterBoatInputPayload(int boatId, int keys) implements CustomPacketPayload {
    public static final Type<FloataterBoatInputPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath("neeblocks", "floatater_boat_input"));
    public static final StreamCodec<RegistryFriendlyByteBuf, FloataterBoatInputPayload> STREAM_CODEC =
            StreamCodec.of((buf, message) -> {
                buf.writeVarInt(message.boatId());
                buf.writeByte(message.keys());
            }, buf -> new FloataterBoatInputPayload(buf.readVarInt(), buf.readUnsignedByte()));

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("floatater-boat-1");
        registrar.playToServer(TYPE, STREAM_CODEC, (message, context) ->
                context.enqueueWork(() -> {
                    if (context.player() instanceof ServerPlayer player)
                        FloataterAttachedEntitySupport.receiveBoatInput(player, message.boatId(), message.keys());
                }));
    }
}

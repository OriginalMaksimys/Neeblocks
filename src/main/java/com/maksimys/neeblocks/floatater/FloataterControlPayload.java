package com.maksimys.neeblocks.floatater;

import net.minecraft.core.BlockPos;
import java.util.UUID;
import net.minecraft.world.phys.Vec3;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/** Client->server request to toggle or break a lever held by a flying platform. */
public record FloataterControlPayload(int carrierId, UUID carrierUuid, BlockPos relativePos, boolean breakLever, Vec3 localEye, Vec3 look)
        implements CustomPacketPayload {
    public static final Type<FloataterControlPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath("neeblocks", "floatater_control"));

    public static final StreamCodec<RegistryFriendlyByteBuf, FloataterControlPayload> STREAM_CODEC =
            StreamCodec.of((buffer, message) -> {
                buffer.writeVarInt(message.carrierId());
                buffer.writeUUID(message.carrierUuid());
                buffer.writeBlockPos(message.relativePos());
                buffer.writeBoolean(message.breakLever());
                writeVec(buffer,message.localEye());
                writeVec(buffer,message.look());
            }, buffer -> new FloataterControlPayload(
                    buffer.readVarInt(), buffer.readUUID(), buffer.readBlockPos(), buffer.readBoolean(), readVec(buffer), readVec(buffer)));

    private static void writeVec(RegistryFriendlyByteBuf buf, Vec3 v) { buf.writeDouble(v.x); buf.writeDouble(v.y); buf.writeDouble(v.z); }
    private static Vec3 readVec(RegistryFriendlyByteBuf buf) { return new Vec3(buf.readDouble(),buf.readDouble(),buf.readDouble()); }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("floatater-3");
        FloataterSignPayload.register(registrar);
        registrar.playToServer(TYPE, STREAM_CODEC, (message, context) ->
                context.enqueueWork(() -> {
                    if (!(context.player() instanceof ServerPlayer player)) return;
                    Entity entity = player.level().getEntity(message.carrierId());
                    if (entity instanceof FloataterCarrierEntity carrier && carrier.getUUID().equals(message.carrierUuid())) {
                        carrier.interactWithLever(player, message.relativePos(), message.breakLever(),message.localEye(),message.look());
                    }
                }));
    }
}

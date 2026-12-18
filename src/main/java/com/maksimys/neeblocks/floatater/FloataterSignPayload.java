package com.maksimys.neeblocks.floatater;

import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

public final class FloataterSignPayload {
    private FloataterSignPayload() {}
    public record Open(int id, UUID carrier, BlockPos relative, UUID ticket, boolean front, CompoundTag visual) implements CustomPacketPayload {
        public static final Type<Open> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("neeblocks","moving_sign_open"));
        public static final StreamCodec<FriendlyByteBuf,Open> CODEC = StreamCodec.of((buf,msg)->{
            buf.writeVarInt(msg.id); buf.writeUUID(msg.carrier); buf.writeBlockPos(msg.relative); buf.writeUUID(msg.ticket);
            buf.writeBoolean(msg.front); buf.writeNbt(msg.visual);
        },buf->new Open(buf.readVarInt(),buf.readUUID(),buf.readBlockPos(),buf.readUUID(),buf.readBoolean(),buf.readNbt()));
        @Override public Type<Open> type(){return TYPE;}
    }
    public record Save(int id, UUID carrier, BlockPos relative, UUID ticket, List<String> lines) implements CustomPacketPayload {
        public static final Type<Save> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("neeblocks","moving_sign_save"));
        public static final StreamCodec<FriendlyByteBuf,Save> CODEC = StreamCodec.of((buf,msg)->{
            buf.writeVarInt(msg.id); buf.writeUUID(msg.carrier); buf.writeBlockPos(msg.relative); buf.writeUUID(msg.ticket);
            for(String line:msg.lines) buf.writeUtf(line,384);
        },buf->new Save(buf.readVarInt(),buf.readUUID(),buf.readBlockPos(),buf.readUUID(),readLines(buf)));
        @Override public Type<Save> type(){return TYPE;}
    }
    private static List<String> readLines(FriendlyByteBuf b){return List.of(b.readUtf(384),b.readUtf(384),b.readUtf(384),b.readUtf(384));}
    static void register(PayloadRegistrar registrar) {
        registrar.playToClient(Open.TYPE,Open.CODEC,(msg,ctx)->ctx.enqueueWork(()->com.maksimys.neeblocks.client.FloataterSignScreen.open(msg)));
        registrar.playToServer(Save.TYPE,Save.CODEC,(msg,ctx)->ctx.enqueueWork(()->{
            if (ctx.player() instanceof ServerPlayer player && player.level().getEntity(msg.id) instanceof FloataterCarrierEntity carrier
                    && carrier.getUUID().equals(msg.carrier)) carrier.saveSignEdit(player,msg);
        }));
    }
}

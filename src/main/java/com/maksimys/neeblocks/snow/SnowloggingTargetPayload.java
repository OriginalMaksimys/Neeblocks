package com.maksimys.neeblocks.snow;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

@EventBusSubscriber(modid="neeblocks", bus=EventBusSubscriber.Bus.MOD)
public record SnowloggingTargetPayload(BlockPos pos, double x, double y, double z) implements CustomPacketPayload {
    public static final Type<SnowloggingTargetPayload> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("neeblocks","snowlogging_target"));
    public static final StreamCodec<RegistryFriendlyByteBuf,SnowloggingTargetPayload> STREAM_CODEC=StreamCodec.of(
        (buf,msg)->{buf.writeBlockPos(msg.pos);buf.writeDouble(msg.x);buf.writeDouble(msg.y);buf.writeDouble(msg.z);},
        buf->new SnowloggingTargetPayload(buf.readBlockPos(),buf.readDouble(),buf.readDouble(),buf.readDouble()));
    @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
    @SubscribeEvent public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("snowlogging-target-1").playToServer(TYPE,STREAM_CODEC,(msg,ctx)->ctx.enqueueWork(()->{
            if(ctx.player() instanceof ServerPlayer player)
                SnowloggingMining.receiveHint(player,msg.pos,new Vec3(msg.x,msg.y,msg.z));
        }));
    }
}

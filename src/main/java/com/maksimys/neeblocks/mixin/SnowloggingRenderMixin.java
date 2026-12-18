package com.maksimys.neeblocks.mixin;

import com.maksimys.neeblocks.client.SnowyPlantRender;
import com.maksimys.neeblocks.snow.Snowlogging;
import com.maksimys.neeblocks.snow.SnowloggingMining;
import net.minecraft.client.Minecraft;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BlockRenderDispatcher.class)
public abstract class SnowloggingRenderMixin {
    @Inject(method="renderBatched(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/BlockAndTintGetter;Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;ZLnet/minecraft/util/RandomSource;Lnet/neoforged/neoforge/client/model/data/ModelData;Lnet/minecraft/client/renderer/RenderType;)V",at=@At("HEAD"),cancellable=true)
    private void neeblocks$renderSnow(BlockState state, BlockPos pos, BlockAndTintGetter region, PoseStack pose,
            VertexConsumer consumer,boolean checkSides,RandomSource random,ModelData modelData,RenderType layer,CallbackInfo ci) {
        int n=Snowlogging.layers(state); if(n==0) return;
        ((BlockRenderDispatcher)(Object)this).renderBatched(Snowlogging.snow(n),pos,region,pose,
                SnowyPlantRender.unmarked(consumer),false,RandomSource.create(state.getSeed(pos)),ModelData.EMPTY,null);
        if(n==8) ci.cancel();
    }
    @Inject(method="renderSingleBlock(Lnet/minecraft/world/level/block/state/BlockState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;II)V",at=@At("HEAD"),cancellable=true)
    private void neeblocks$renderMovingSnow(BlockState state,PoseStack pose,MultiBufferSource buffers,int light,int overlay,CallbackInfo ci) {
        int n=Snowlogging.layers(state); if(n==0) return;
        ((BlockRenderDispatcher)(Object)this).renderSingleBlock(Snowlogging.snow(n),pose,buffers,light,overlay);
        if(n==8) ci.cancel();
    }
    @ModifyVariable(method="renderBreakingTexture(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/BlockAndTintGetter;Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;Lnet/neoforged/neoforge/client/model/data/ModelData;)V",at=@At("HEAD"),argsOnly=true,ordinal=0)
    private BlockState neeblocks$crackSnow(BlockState state, BlockState original, BlockPos pos, BlockAndTintGetter region, PoseStack pose, VertexConsumer consumer, ModelData modelData) {
        int n=Snowlogging.layers(state);
        if(n==0) return state;
        return Minecraft.getInstance().player!=null && SnowloggingMining.minesPlant(Minecraft.getInstance().player,pos,state) ? Snowlogging.withLayers(state,0) : Snowlogging.snow(n);
    }
}

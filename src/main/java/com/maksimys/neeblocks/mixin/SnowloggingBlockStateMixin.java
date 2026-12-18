package com.maksimys.neeblocks.mixin;

import com.maksimys.neeblocks.snow.Snowlogging;
import com.maksimys.neeblocks.snow.SnowloggingMining;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BlockBehaviour.BlockStateBase.class)
public abstract class SnowloggingBlockStateMixin {
    @Shadow protected abstract BlockState asState();
    @Inject(method="getShape(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/phys/shapes/CollisionContext;)Lnet/minecraft/world/phys/shapes/VoxelShape;",at=@At("RETURN"),cancellable=true)
    private void neeblocks$outline(BlockGetter level, BlockPos pos, CollisionContext ctx, CallbackInfoReturnable<VoxelShape> cir) {
        int n=Snowlogging.layers(asState());
        if(n>0) cir.setReturnValue(Shapes.or(Snowlogging.outline(n),SnowloggingMining.exposed(cir.getReturnValue(),n)));
    }
    @Inject(method="getInteractionShape(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/phys/shapes/VoxelShape;",at=@At("HEAD"),cancellable=true)
    private void neeblocks$interactionShape(BlockGetter level, BlockPos pos, CallbackInfoReturnable<VoxelShape> cir) {
        int n=Snowlogging.layers(asState()); if(n>0) cir.setReturnValue(Shapes.empty());
    }
    @Inject(method="getCollisionShape(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/phys/shapes/CollisionContext;)Lnet/minecraft/world/phys/shapes/VoxelShape;",at=@At("HEAD"),cancellable=true)
    private void neeblocks$collision(BlockGetter level, BlockPos pos, CollisionContext ctx, CallbackInfoReturnable<VoxelShape> cir) {
        int n=Snowlogging.layers(asState()); if(n>0) cir.setReturnValue(Snowlogging.collision(n));
    }
    @Inject(method="getCollisionShape(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/phys/shapes/VoxelShape;",at=@At("HEAD"),cancellable=true)
    private void neeblocks$collisionSimple(BlockGetter level, BlockPos pos, CallbackInfoReturnable<VoxelShape> cir) {
        int n=Snowlogging.layers(asState()); if(n>0) cir.setReturnValue(Snowlogging.collision(n));
    }
    @Inject(method="canBeReplaced(Lnet/minecraft/world/item/context/BlockPlaceContext;)Z",at=@At("HEAD"),cancellable=true)
    private void neeblocks$noOverwrite(BlockPlaceContext ctx, CallbackInfoReturnable<Boolean> cir) {
        if(Snowlogging.layers(asState())>0) cir.setReturnValue(false);
    }
    @Inject(method="canBeReplaced()Z",at=@At("HEAD"),cancellable=true)
    private void neeblocks$noReplace(CallbackInfoReturnable<Boolean> cir) {
        if(Snowlogging.layers(asState())>0) cir.setReturnValue(false);
    }
    @Inject(method="getDestroyProgress",at=@At("HEAD"),cancellable=true)
    private void neeblocks$snowMining(Player player, BlockGetter level, BlockPos pos, CallbackInfoReturnable<Float> cir) {
        int n=Snowlogging.layers(asState()); if(n>0 && !SnowloggingMining.minesPlant(player,pos,asState())) cir.setReturnValue(Snowlogging.snow(n).getDestroyProgress(player,level,pos));
    }
    @Inject(method="isRandomlyTicking",at=@At("HEAD"),cancellable=true)
    private void neeblocks$enableMelting(CallbackInfoReturnable<Boolean> cir) {
        if(Snowlogging.layers(asState())>0) cir.setReturnValue(true);
    }
    @Inject(method="randomTick",at=@At("HEAD"),cancellable=true)
    private void neeblocks$melt(ServerLevel level, BlockPos pos, RandomSource random, CallbackInfo ci) {
        BlockState state=asState(); if(Snowlogging.layers(state)==0) return;
        // Like snow layers, melt in block light; pause plant growth while buried.
        if(level.getBrightness(LightLayer.BLOCK,pos)>11 || !Snowlogging.snow(1).canSurvive(level,pos))
            level.setBlock(pos,Snowlogging.withLayers(state,0),Block.UPDATE_ALL);
        ci.cancel();
    }
}

package com.maksimys.neeblocks.mixin;

import com.maksimys.neeblocks.snow.Snowlogging;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.BigDripleafBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.Tilt;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BigDripleafBlock.class)
public abstract class SnowloggingBigDripleafMixin {
    @Inject(method = "entityInside", at = @At("HEAD"), cancellable = true)
    private void neeblocks$fullSnowSupportsWeight(BlockState state, Level level,
                                                 BlockPos pos, Entity entity, CallbackInfo ci) {
        if (Snowlogging.layers(state) == 8) ci.cancel();
    }

    @Inject(method = "onProjectileHit", at = @At("HEAD"), cancellable = true)
    private void neeblocks$ignoreBuriedProjectile(Level level, BlockState state,
                                                 BlockHitResult hit, Projectile projectile, CallbackInfo ci) {
        if (Snowlogging.layers(state) == 8) ci.cancel();
    }

    @Inject(method = "neighborChanged", at = @At("HEAD"), cancellable = true)
    private void neeblocks$ignoreBuriedRedstone(BlockState state, Level level, BlockPos pos,
                                               Block neighbor, BlockPos neighborPos,
                                               boolean movedByPiston, CallbackInfo ci) {
        // BigDripleaf's own neighborChanged handles its redstone tilt reset.
        // Do not suppress updateShape: survival and snow support remain normal.
        if (Snowlogging.layers(state) == 8) ci.cancel();
    }

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void neeblocks$ignoreBuriedTiltTick(BlockState state, ServerLevel level,
                                               BlockPos pos, RandomSource random, CallbackInfo ci) {
        if (Snowlogging.layers(state) != 8) return;
        // A pending tilt tick from before burial must not advance the leaf.
        // Also repair older saves containing a tilted, fully covered leaf.
        if (state.getValue(BlockStateProperties.TILT) != Tilt.NONE) {
            level.setBlock(pos, state.setValue(BlockStateProperties.TILT, Tilt.NONE), Block.UPDATE_ALL);
        }
        ci.cancel();
    }

    @Inject(method = "isValidBonemealTarget", at = @At("HEAD"), cancellable = true)
    private void neeblocks$rejectBuriedBonemeal(LevelReader level, BlockPos pos,
                                               BlockState state, CallbackInfoReturnable<Boolean> cir) {
        if (Snowlogging.layers(state) == 8) cir.setReturnValue(false);
    }

    @Inject(method = "performBonemeal", at = @At("HEAD"), cancellable = true)
    private void neeblocks$ignoreBuriedBonemeal(ServerLevel level, RandomSource random,
                                               BlockPos pos, BlockState state, CallbackInfo ci) {
        if (Snowlogging.layers(state) == 8) ci.cancel();
    }
}

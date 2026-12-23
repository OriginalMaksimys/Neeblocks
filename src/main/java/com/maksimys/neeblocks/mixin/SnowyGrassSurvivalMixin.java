package com.maksimys.neeblocks.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SpreadingSnowyDirtBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Prevents only the vanilla grass-to-dirt conversion under snow layers. */
@Mixin(SpreadingSnowyDirtBlock.class)
public abstract class SnowyGrassSurvivalMixin {
    // The first setBlockAndUpdate is the death branch; the second spreads grass.
    // Run only when vanilla (and NeoForge's area-loaded check) would replace grass.
    @Inject(method = "randomTick(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/util/RandomSource;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;setBlockAndUpdate(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Z", ordinal = 0),
            cancellable = true, require = 1, allow = 1)
    private void neeblocks$keepGrassUnderSnow(BlockState state, ServerLevel level, BlockPos pos,
                                             RandomSource random, CallbackInfo ci) {
        if (state.is(Blocks.GRASS_BLOCK) && level.getBlockState(pos.above()).is(Blocks.SNOW)) {
            ci.cancel();
        }
    }
}

package com.maksimys.neeblocks.mixin;
import com.maksimys.neeblocks.snow.Snowlogging;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
@Mixin(SnowLayerBlock.class)
public abstract class SnowloggingSnowSupportMixin {
    @Inject(method="canSurvive",at=@At("HEAD"),cancellable=true)
    private void neeblocks$snowOnFullCover(BlockState state,LevelReader level,BlockPos pos,CallbackInfoReturnable<Boolean> cir) {
        if(Snowlogging.layers(level.getBlockState(pos.below()))==8) cir.setReturnValue(true);
    }
}

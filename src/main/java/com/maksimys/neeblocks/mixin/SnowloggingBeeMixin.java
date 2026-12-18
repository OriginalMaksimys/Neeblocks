package com.maksimys.neeblocks.mixin;

import com.maksimys.neeblocks.snow.Snowlogging;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.animal.Bee;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Bee.class)
public abstract class SnowloggingBeeMixin {
    @Inject(method="isFlowerValid",at=@At("RETURN"),cancellable=true)
    private void neeblocks$ignoreCoveredFlower(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ() && Snowlogging.layers(((Bee)(Object)this).level().getBlockState(pos))>0)
            cir.setReturnValue(false);
    }
}

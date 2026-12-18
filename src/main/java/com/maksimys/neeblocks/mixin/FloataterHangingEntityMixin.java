package com.maksimys.neeblocks.mixin;

import com.maksimys.neeblocks.floatater.FloataterAttachedEntitySupport;
import net.minecraft.world.entity.decoration.BlockAttachedEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keep real item frames alive while their support is temporarily in flight. */
@Mixin(BlockAttachedEntity.class)
public abstract class FloataterHangingEntityMixin {
    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void neeblocks$freezeFlyingFrame(CallbackInfo ci) {
        if (FloataterAttachedEntitySupport.isFlyingAttached((BlockAttachedEntity)(Object)this)) {
            ci.cancel();
        }
    }
}

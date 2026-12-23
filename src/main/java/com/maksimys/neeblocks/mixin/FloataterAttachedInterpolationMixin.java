package com.maksimys.neeblocks.mixin;

import com.maksimys.neeblocks.floatater.FloataterAttachedEntitySupport;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Let vanilla server correction/landing teleports reach real item frames.
 * The Floatater's client update still positions them every flight tick.
 * Other attached entities retain the previous suppression behavior. */
@Mixin(Entity.class)
public abstract class FloataterAttachedInterpolationMixin {
    @Inject(method = "lerpTo", at = @At("HEAD"), cancellable = true)
    private void neeblocks$avoidAttachedNetworkSnap(double x, double y, double z,
            float yRot, float xRot, int steps, CallbackInfo ci) {
        Entity entity = (Entity)(Object)this;
        // Vanilla correction must pass through for item frames, including
        // the authoritative Stage 20.9.11 landing packet.
        if (!(entity instanceof net.minecraft.world.entity.decoration.HangingEntity)
                && FloataterAttachedEntitySupport.isClientAttached(entity)) ci.cancel();
    }
}

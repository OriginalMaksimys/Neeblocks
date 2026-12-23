package com.maksimys.neeblocks.mixin;

import com.maksimys.neeblocks.floatater.FloataterAttachedEntitySupport;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.monster.Shulker;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Keep the real Shulker entity attached to a flying Floatater, without
 * cancelling its normal tick, AI, attacks or opening animation.
 *
 * Shulker overrides Entity#setPos and Entity#lerpTo: cancelling the generic
 * Entity lerp alone does not prevent the Shulker's vanilla block-grid snaps.
 */
@Mixin(Shulker.class)
public abstract class FloataterShulkerMixin {
    @Inject(method = "canStayAt", at = @At("HEAD"), cancellable = true)
    private void neeblocks$allowFlyingAttachment(BlockPos pos, Direction facing,
                                                 CallbackInfoReturnable<Boolean> cir) {
        if (FloataterAttachedEntitySupport.isFlyingAttached((Shulker) (Object) this)) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "teleportSomewhere", at = @At("HEAD"), cancellable = true)
    private void neeblocks$preventFlightTeleport(CallbackInfoReturnable<Boolean> cir) {
        if (FloataterAttachedEntitySupport.isFlyingAttached((Shulker) (Object) this)) {
            cir.setReturnValue(false);
        }
    }

    /** Vanilla's Shulker#setPos can snap back to integral attachment cells.
     * The Floatater instead moves attached entities with setPosRaw() and
     * translates their existing bounding boxes by the same exact delta. */
    @Inject(method = "setPos", at = @At("HEAD"), cancellable = true)
    private void neeblocks$preventVanillaGridSnap(double x, double y, double z,
                                                   CallbackInfo ci) {
        Shulker shulker = (Shulker) (Object) this;
        if (FloataterAttachedEntitySupport.isFlyingAttached(shulker)
                || FloataterAttachedEntitySupport.isClientAttached(shulker)) {
            ci.cancel();
        }
    }

    /** Shulker overrides lerpTo, so the Entity mixin alone cannot catch it. */
    @Inject(method = "lerpTo", at = @At("HEAD"), cancellable = true)
    private void neeblocks$preventDelayedPacketSnap(double x, double y, double z,
                       float yRot, float xRot, int steps, CallbackInfo ci) {
        if (FloataterAttachedEntitySupport.isClientAttached((Shulker) (Object) this)) {
            ci.cancel();
        }
    }

    /** Remove the shulker's separate 'old attachment point' render offset.
     * Rendering then interpolates the actual moving entity coordinates. */
    @Inject(method = "getRenderPosition", at = @At("HEAD"), cancellable = true)
    private void neeblocks$renderAtCarriedPosition(float partialTick,
                                    CallbackInfoReturnable<Optional<Vec3>> cir) {
        if (FloataterAttachedEntitySupport.isClientAttached((Shulker) (Object) this)) {
            cir.setReturnValue(Optional.empty());
        }
    }
}

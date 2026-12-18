package com.maksimys.neeblocks.mixin;

import com.maksimys.neeblocks.floatater.FloataterAttachedEntitySupport;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Prevent normal buoyancy/gravity/paddling from pulling real boats and
 * chest boats (including both bamboo rafts) off the moving Floatater.
 * The attached-entity system carries the original vehicle and its passengers. */
@Mixin(Boat.class)
public abstract class FloataterFlyingBoatMixin {
    // The vanilla Boat.tick() normally advances these on every client tick.
    // Keeping tick() cancelled for attached boats without advancing them
    // leaves the paddles at an old animation phase and makes them appear to
    // jump whenever the synchronized paddle state changes.
    @Shadow @Final private float[] paddlePositions;

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void neeblocks$holdBoatOnFlyingPlatform(CallbackInfo ci) {
        Boat boat = (Boat)(Object)this;
        boolean bound = boat.level().isClientSide
                ? FloataterAttachedEntitySupport.isClientAttached(boat)
                : FloataterAttachedEntitySupport.isFlyingAttached(boat);
        if (!bound) return;
        // Preserve only vanilla rowing animation on the client. Do NOT resume
        // Boat.tick(): it also advances buoyancy, velocity and collision,
        // which would pull the boat off the flying Floatater.
        // getRowingTime(side, partialTick) interpolates the previous phase
        // (current - PI/8) and the current phase, so precisely one step per
        // client game tick is required for smooth oar strokes.
        if (boat.level().isClientSide) {
            for (int side = 0; side < this.paddlePositions.length; ++side) {
                if (boat.getPaddleState(side)) {
                    this.paddlePositions[side] += (float)Math.PI / 8.0F;
                } else {
                    this.paddlePositions[side] = 0.0F;
                }
            }
        }
        ((Entity)boat).baseTick();
        boat.setDeltaMovement(Vec3.ZERO);
        boat.setOnGround(true);
        ci.cancel();
    }
}

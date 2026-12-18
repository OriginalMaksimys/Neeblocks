package com.maksimys.neeblocks.mixin;

import com.maksimys.neeblocks.floatater.FloataterAttachedEntitySupport;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** While its rails are part of a flying Floatater, vanilla minecart physics
 * must not search for world rails and drop the cart into empty space. The
 * carrier transports the ORIGINAL cart, including inventory and passengers. */
@Mixin(AbstractMinecart.class)
public abstract class FloataterFlyingMinecartMixin {
    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void neeblocks$holdMinecartOnFlyingRails(CallbackInfo ci) {
        AbstractMinecart cart = (AbstractMinecart)(Object)this;
        boolean bound = cart.level().isClientSide
                ? FloataterAttachedEntitySupport.isClientAttached(cart)
                : FloataterAttachedEntitySupport.isFlyingAttached(cart);
        if (!bound) return;
        // Continue vanilla base entity bookkeeping, but not on/off-rail
        // movement simulation. The carrier maintains the moving position.
        ((Entity)cart).baseTick();
        cart.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
        cart.setOnGround(true);
        ci.cancel();
    }
}

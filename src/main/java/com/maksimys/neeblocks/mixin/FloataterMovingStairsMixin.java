package com.maksimys.neeblocks.mixin;

import com.maksimys.neeblocks.floatater.FloataterCarrierEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Compatibility hook for climbable blocks on a moving structure.
 * Stairs themselves are handled by FloataterClientRiderSupport and the
 * Stage 18.1 carrier collision code, not by onClimbable().
 * Keep the existing ladder behavior while using the requested mixin name. */
@Mixin(LivingEntity.class)
public abstract class FloataterMovingStairsMixin {
    @Inject(method = "onClimbable", at = @At("HEAD"), cancellable = true)
    private void neeblocks$movingLadderIsClimbable(CallbackInfoReturnable<Boolean> cir) {
        if (!((Object)this instanceof Player player)) return;
        for (FloataterCarrierEntity carrier : player.level().getEntitiesOfClass(
                FloataterCarrierEntity.class, player.getBoundingBox().inflate(96))) {
            if (carrier.isAlive() && carrier.isNearMovingLadder(player.getBoundingBox())) {
                cir.setReturnValue(true);
                return;
            }
        }
    }
}

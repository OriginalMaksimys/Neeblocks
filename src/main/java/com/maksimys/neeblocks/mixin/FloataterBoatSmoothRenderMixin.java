package com.maksimys.neeblocks.mixin;

import com.maksimys.neeblocks.floatater.FloataterAttachedEntitySupport;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.BoatRenderer;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Only the rendered boat model is shifted to the smoothly rendered carrier.
 * All server movement, client physics, hitboxes and passenger positions remain
 * unchanged. This is deliberately a client-only mixin. */
@Mixin(BoatRenderer.class)
public abstract class FloataterBoatSmoothRenderMixin {
    @Inject(method = "render(Lnet/minecraft/world/entity/vehicle/Boat;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At("HEAD"))
    private void neeblocks$renderBegin(Boat boat, float entityYaw, float partialTick,
            PoseStack stack, MultiBufferSource buffers, int packedLight, CallbackInfo ci) {
        stack.pushPose();
        Vec3 offset = FloataterAttachedEntitySupport.getClientBoatRenderShift(boat, partialTick);
        stack.translate(offset.x, offset.y, offset.z);
    }

    @Inject(method = "render(Lnet/minecraft/world/entity/vehicle/Boat;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At("TAIL"))
    private void neeblocks$renderEnd(Boat boat, float entityYaw, float partialTick,
            PoseStack stack, MultiBufferSource buffers, int packedLight, CallbackInfo ci) {
        stack.popPose();
    }
}

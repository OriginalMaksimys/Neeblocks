package com.maksimys.neeblocks.mixin;

import com.maksimys.neeblocks.floatater.FloataterCarrierEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Hide ONLY the Floatater's tiny movement-anchor debug box from F3+B.
 * The entity keeps its real 0.1-block bounds for tracking and loading,
 * and all moved-block collision shapes and ray interactions stay intact.
 */
@Mixin(EntityRenderDispatcher.class)
public abstract class FloataterCarrierDebugHitboxMixin {
    @Inject(method = "renderHitbox", at = @At("HEAD"), cancellable = true)
    private static void neeblocks$hideCarrierHitbox(PoseStack pose, VertexConsumer buffer,
            Entity entity, float red, float green, float blue, float alpha, CallbackInfo ci) {
        if (entity instanceof FloataterCarrierEntity) ci.cancel();
    }

    // In an integrated singleplayer world, F3+B may also request a separate
    // server-side outline. Do not show the same carrier through that path.
    @Inject(method = "renderServerSideHitbox", at = @At("HEAD"), cancellable = true)
    private static void neeblocks$hideCarrierServerHitbox(PoseStack pose, Entity entity,
            MultiBufferSource buffers, CallbackInfo ci) {
        if (entity instanceof FloataterCarrierEntity) ci.cancel();
    }
}

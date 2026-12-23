package com.maksimys.neeblocks.mixin;

import com.maksimys.neeblocks.client.WavingWaterShader;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(LevelRenderer.class)
public abstract class WavingWaterTerrainMixin {
    // Only the terrain pass is modified. Entity/item/UI shaders and RenderSystem's global shader
    // selection are left alone. Optional injection: replacement renderers can bypass this method.
    @Redirect(method = "renderSectionLayer", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/systems/RenderSystem;getShader()Lnet/minecraft/client/renderer/ShaderInstance;"),
            require = 0)
    private ShaderInstance neeblocks$selectTerrainShader(RenderType layer, double cameraX, double cameraY,
                                                       double cameraZ, Matrix4f modelView, Matrix4f projection) {
        ShaderInstance original = RenderSystem.getShader();
        return WavingWaterShader.select(layer, original, cameraX, cameraY, cameraZ);
    }
}

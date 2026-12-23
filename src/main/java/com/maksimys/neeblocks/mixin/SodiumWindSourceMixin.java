package com.maksimys.neeblocks.mixin;

import com.maksimys.neeblocks.client.SodiumWind;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets="net.caffeinemc.mods.sodium.client.gl.shader.ShaderLoader", remap=false)
public abstract class SodiumWindSourceMixin {
    @Inject(method="getShaderSource", at=@At("RETURN"), cancellable=true, require=0)
    private static void neeblocks$windSource(ResourceLocation id, CallbackInfoReturnable<String> cir) {
        String original=cir.getReturnValue();
        String patched=SodiumWind.patch(id,original);
        if(patched!=original)cir.setReturnValue(patched);
    }
}

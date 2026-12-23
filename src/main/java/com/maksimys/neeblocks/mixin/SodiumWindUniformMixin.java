package com.maksimys.neeblocks.mixin;

import com.maksimys.neeblocks.client.SodiumWind;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets="net.caffeinemc.mods.sodium.client.render.chunk.ShaderChunkRenderer", remap=false)
public abstract class SodiumWindUniformMixin {
    @Inject(method="begin", at=@At("RETURN"), require=0)
    private void neeblocks$windUniforms(CallbackInfo ci) {
        SodiumWind.upload();
    }
}

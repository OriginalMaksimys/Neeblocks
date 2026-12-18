package com.maksimys.neeblocks.mixin;

import com.maksimys.neeblocks.client.SodiumWind;
import java.util.Map;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets="net.irisshaders.iris.pipeline.programs.SodiumPrograms", remap=false)
public abstract class IrisWindSourceMixin {
    @Inject(method="transformShaders",at=@At("RETURN"),cancellable=true,require=0)
    private void neeblocks$windIris(CallbackInfoReturnable<Map<Object,String>> cir) {
        Map<Object,String> source=cir.getReturnValue();
        Map<Object,String> result=SodiumWind.patchIris(source);
        if (result!=source) cir.setReturnValue(result);
    }
}

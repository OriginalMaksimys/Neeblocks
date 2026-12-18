package com.maksimys.neeblocks.mixin;

import com.maksimys.neeblocks.client.SodiumFrostMesh;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets="net.caffeinemc.mods.sodium.client.render.chunk.vertex.format.impl.CompactChunkVertex", remap=false)
public abstract class SodiumFrostBitsMixin {
    @Inject(method="packPositionHi(III)I", at=@At("RETURN"), cancellable=true, require=0)
    private static void neeblocks$frostHigh(CallbackInfoReturnable<Integer> cir) {
        cir.setReturnValue(SodiumFrostMesh.high(cir.getReturnValue()));
    }
    @Inject(method="packPositionLo(III)I", at=@At("RETURN"), cancellable=true, require=0)
    private static void neeblocks$frostLow(CallbackInfoReturnable<Integer> cir) {
        cir.setReturnValue(SodiumFrostMesh.low(cir.getReturnValue()));
    }
    @Inject(method="packLightAndData(III)I", at=@At("RETURN"), cancellable=true, require=0)
    private static void neeblocks$plantWindBits(CallbackInfoReturnable<Integer> cir) {
        cir.setReturnValue(SodiumFrostMesh.windMaterial(cir.getReturnValue()));
    }
}

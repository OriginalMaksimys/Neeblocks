package com.maksimys.neeblocks.mixin;

import com.maksimys.neeblocks.client.CreateCarrierRender;
import net.minecraft.world.level.LevelAccessor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets="dev.engine_room.flywheel.impl.visualization.VisualizationManagerImpl", remap=false)
public abstract class FloataterFlywheelFallbackMixin {
    @Inject(method="supportsVisualization", at=@At("HEAD"), cancellable=true, require=0)
    private static void neeblocks$detachedCarrier(LevelAccessor level, CallbackInfoReturnable<Boolean> cir) {
        if (CreateCarrierRender.forceFallback(level)) cir.setReturnValue(false);
    }
}

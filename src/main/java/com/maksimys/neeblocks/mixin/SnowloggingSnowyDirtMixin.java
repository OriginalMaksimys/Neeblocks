package com.maksimys.neeblocks.mixin;
import com.maksimys.neeblocks.snow.Snowlogging;
import net.minecraft.world.level.block.SnowyDirtBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
@Mixin(SnowyDirtBlock.class)
public abstract class SnowloggingSnowyDirtMixin {
    @Inject(method="isSnowySetting",at=@At("HEAD"),cancellable=true)
    private static void neeblocks$snowyUnderPlant(BlockState state,CallbackInfoReturnable<Boolean> cir) {
        if(Snowlogging.layers(state)>0) cir.setReturnValue(true);
    }
}

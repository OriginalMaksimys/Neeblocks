package com.maksimys.neeblocks.mixin;

import com.maksimys.neeblocks.snow.Snowlogging;
import net.minecraft.world.level.block.state.StateDefinition;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(StateDefinition.Builder.class)
public abstract class SnowloggingStateDefinitionMixin {
    @Shadow @Final private Object owner;

    @Inject(method = "create", at = @At("HEAD"))
    private void neeblocks$addSnowLayers(CallbackInfoReturnable<StateDefinition<?, ?>> cir) {
        if (Snowlogging.supportedClass(owner))
            ((StateDefinition.Builder<?, ?>)(Object)this).add(Snowlogging.LAYERS);
    }
}

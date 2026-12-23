package com.maksimys.neeblocks.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.SculkCatalystBlockEntity;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.core.Holder;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A listener can remain registered briefly after Floatater removes its
 *  catalyst Block Entity. Never spread sculk from an absent catalyst. */
@Mixin(SculkCatalystBlockEntity.CatalystListener.class)
public abstract class FloataterSculkCatalystListenerMixin {
    @Inject(method = "handleGameEvent", at = @At("HEAD"), cancellable = true)
    private void neeblocks$rejectGhostCatalyst(ServerLevel level, Holder<GameEvent> event,
            GameEvent.Context context, Vec3 eventPosition, CallbackInfoReturnable<Boolean> cir) {
        SculkCatalystBlockEntity.CatalystListener listener =
                (SculkCatalystBlockEntity.CatalystListener) (Object) this;
        listener.getListenerSource().getPosition(level).ifPresent(source -> {
            BlockPos originalCell = BlockPos.containing(source);
            if (!level.getBlockState(originalCell).is(Blocks.SCULK_CATALYST)) {
                cir.setReturnValue(false);
            }
        });
    }
}

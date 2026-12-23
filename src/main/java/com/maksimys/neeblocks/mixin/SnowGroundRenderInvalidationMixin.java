package com.maksimys.neeblocks.mixin;

import com.maksimys.neeblocks.client.SnowyPlantRender;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
public abstract class SnowGroundRenderInvalidationMixin {
    @Shadow public abstract void setSectionDirty(int sectionX, int sectionY, int sectionZ);

    @Inject(method = "blockChanged(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/state/BlockState;I)V", at = @At("TAIL"))
    private void neeblocks$invalidateDeepFrost(BlockGetter level, BlockPos pos, BlockState oldState, BlockState newState, int flags, CallbackInfo ci) {
        // A ground surface may depend on the three nearby columns and on soil up to
        // three blocks above it. Vanilla dirties only a one-block halo.
        if (!SnowyPlantRender.isSnow(oldState) && !SnowyPlantRender.isSnow(newState)
                && oldState.getBlock() == newState.getBlock()
                && oldState.blocksMotion() == newState.blocksMotion()
                && oldState.getFluidState().isEmpty() == newState.getFluidState().isEmpty()) return;
        if (!(SnowyPlantRender.isSnow(oldState) || SnowyPlantRender.isSnow(newState)
                || SnowyPlantRender.isGround(oldState) || SnowyPlantRender.isGround(newState)
                || oldState.blocksMotion() != newState.blocksMotion()
                || oldState.getFluidState().isEmpty() != newState.getFluidState().isEmpty())) return;
        int x = pos.getX(), y = pos.getY(), z = pos.getZ();
        for (int sx = (x - 3) >> 4; sx <= (x + 3) >> 4; sx++) {
            for (int sy = (y - 4) >> 4; sy <= y >> 4; sy++) {
                for (int sz = (z - 3) >> 4; sz <= (z + 3) >> 4; sz++) {
                    if (sx >= (x - 1) >> 4 && sx <= (x + 1) >> 4
                            && sy >= (y - 1) >> 4 && sy <= (y + 1) >> 4
                            && sz >= (z - 1) >> 4 && sz <= (z + 1) >> 4) continue;
                    setSectionDirty(sx, sy, sz);
                }
            }
        }
    }
}

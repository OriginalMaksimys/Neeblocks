package com.maksimys.neeblocks.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.maksimys.neeblocks.client.SodiumFrostMesh;
import com.maksimys.neeblocks.client.SnowyPlantRender;
import com.maksimys.neeblocks.snow.Snowlogging;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Pseudo
@Mixin(targets="net.caffeinemc.mods.sodium.client.render.chunk.compile.pipeline.BlockRenderer", remap=false)
public abstract class SodiumSnowRenderMixin {
    @WrapMethod(method="renderModel(Lnet/minecraft/client/resources/model/BakedModel;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/BlockPos;)V")
    private void neeblocks$snowModel(BakedModel model, BlockState state, BlockPos pos,
            BlockPos offset, Operation<Void> original) {
        Minecraft mc = Minecraft.getInstance();
        try {
            SodiumFrostMesh.set(0);
            SodiumFrostMesh.wind(0);
            SodiumFrostMesh.azalea(false);
            int layers = Snowlogging.layers(state);
            if (layers > 0) {
                BlockState snow = Snowlogging.snow(layers);
                // Separate model/pass: full layers replace the buried vegetation visually.
                original.call(mc.getBlockRenderer().getBlockModel(snow), snow, pos, offset);
                if (layers == 8) return;
            }
            BlockAndTintGetter region = ((SodiumRenderContextAccessor)(Object)this).neeblocks$getRenderLevel();
            SodiumFrostMesh.set(SnowyPlantRender.sodiumFrostCode(state,pos,region,mc.level));
            SodiumFrostMesh.azalea(SnowyPlantRender.obstructedAzalea(state,pos,region));
            SodiumFrostMesh.wind(neeblocks$chainWind(state));
            original.call(model,state,pos,offset);
        } finally {
            SodiumFrostMesh.azalea(false);
            SodiumFrostMesh.wind(0);
            SodiumFrostMesh.set(0);
        }
    }

    // Wind profiles 5 and 6 previously relied on the atlas coordinates.
    // These are continuous world-coordinate motions, so every face of the
    // real plant (including stems and hanging/ascending tip blocks) can use
    // the same direct marker, without changing its independent snow code.
    private static int neeblocks$chainWind(BlockState state) {
        Block block = state.getBlock();
        if (block == Blocks.VINE) return 2;
        if (block == Blocks.SUGAR_CANE || block == Blocks.BIG_DRIPLEAF
                || block == Blocks.BIG_DRIPLEAF_STEM
                || block == Blocks.TWISTING_VINES || block == Blocks.TWISTING_VINES_PLANT
                || block == Blocks.WEEPING_VINES || block == Blocks.WEEPING_VINES_PLANT
                || block == Blocks.CAVE_VINES || block == Blocks.CAVE_VINES_PLANT
                || block == Blocks.KELP || block == Blocks.KELP_PLANT) return 1;
        return 0;
    }

    // Sodium's own face-culling pass runs before the wind shader can move a
    // crown away from its neighbour. Keep those quads on obstructed azaleas.
    @ModifyArg(method="renderModel(Lnet/minecraft/client/resources/model/BakedModel;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/BlockPos;)V",
            at=@At(value="INVOKE",target="Lnet/caffeinemc/mods/sodium/client/render/chunk/compile/pipeline/BlockRenderer;prepareCulling(Z)V"), index=0, require=0)
    private boolean neeblocks$keepAzaleaFaces(boolean cull) {
        return cull && !SodiumFrostMesh.keepAzaleaFaces();
    }

    // Inset the emitted geometry, not the shared baked model, to avoid
    // coplanar faces. Sodium's bufferQuad reads local coordinates before
    // adding the chunk-local block offset.
    @ModifyExpressionValue(method="bufferQuad", at={
            @At(value="INVOKE",target="Lnet/caffeinemc/mods/sodium/client/render/frapi/mesh/MutableQuadViewImpl;x(I)F"),
            @At(value="INVOKE",target="Lnet/caffeinemc/mods/sodium/client/render/frapi/mesh/MutableQuadViewImpl;y(I)F"),
            @At(value="INVOKE",target="Lnet/caffeinemc/mods/sodium/client/render/frapi/mesh/MutableQuadViewImpl;z(I)F")}, require=0)
    private float neeblocks$insetAzalea(float local) {
        return SodiumFrostMesh.insetAzalea(local);
    }
}

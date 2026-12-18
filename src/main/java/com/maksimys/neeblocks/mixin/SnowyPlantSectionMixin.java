package com.maksimys.neeblocks.mixin;

import com.maksimys.neeblocks.client.SnowyPlantRender;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

// Keep the existing mixin name so the Stage 4 JSON needs no changes.
// Hook the NeoForge overload directly, not the overloaded SectionCompiler.compile.
@Mixin(BlockRenderDispatcher.class)
public abstract class SnowyPlantSectionMixin {
    @ModifyVariable(method = "renderBatched(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/BlockAndTintGetter;Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;ZLnet/minecraft/util/RandomSource;Lnet/neoforged/neoforge/client/model/data/ModelData;Lnet/minecraft/client/renderer/RenderType;)V",
            at = @At("HEAD"), argsOnly = true, index = 5, require = 1)
    private VertexConsumer neeblocks$wrapFrostConsumer(VertexConsumer original, BlockState state,
            BlockPos pos, BlockAndTintGetter region, PoseStack pose, VertexConsumer consumer,
            boolean checkSides, RandomSource random, ModelData modelData, RenderType layer) {
        return SnowyPlantRender.wrap(state, pos, region, original, layer);
    }

    // checkSides is local slot 6 (instance method, five preceding reference arguments).
    // Keep vanilla side culling for every other block and for unobstructed azaleas.
    @ModifyVariable(method = "renderBatched(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/BlockAndTintGetter;Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;ZLnet/minecraft/util/RandomSource;Lnet/neoforged/neoforge/client/model/data/ModelData;Lnet/minecraft/client/renderer/RenderType;)V",
            at = @At("HEAD"), argsOnly = true, index = 6, require = 1)
    private boolean neeblocks$keepAzaleaFaces(boolean original, BlockState state,
            BlockPos pos, BlockAndTintGetter region, PoseStack pose, VertexConsumer consumer,
            boolean checkSides, RandomSource random, ModelData modelData, RenderType layer) {
        return original && !SnowyPlantRender.keepAzaleaFaces(state, pos, region, layer);
    }
}

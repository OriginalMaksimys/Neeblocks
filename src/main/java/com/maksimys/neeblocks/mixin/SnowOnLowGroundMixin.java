package com.maksimys.neeblocks.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Keep vanilla item placement and NeoForge's captured block snapshots for both changes. */
@Mixin(BlockItem.class)
public abstract class SnowOnLowGroundMixin {
    @Shadow protected abstract boolean placeBlock(BlockPlaceContext context, BlockState state);

    @Unique private static boolean neeblocks$isLowGround(BlockPlaceContext context, BlockState state) {
        if (!state.is(Blocks.SNOW) || context.getClickedFace() != Direction.UP || context.getPlayer() == null) return false;
        BlockState support = context.getLevel().getBlockState(context.getClickedPos().below());
        return support.is(Blocks.DIRT_PATH) || support.is(Blocks.FARMLAND);
    }

    @Unique private static boolean neeblocks$mayConvert(BlockPlaceContext context, BlockState snow) {
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        BlockPos ground = pos.below();
        Player player = context.getPlayer();
        return player != null && player.getAbilities().mayBuild && level.getBlockState(pos).isAir()
                && level.mayInteract(player, ground) && level.mayInteract(player, pos)
                && player.mayUseItemAt(ground, Direction.UP, context.getItemInHand())
                && level.isUnobstructed(Blocks.GRASS_BLOCK.defaultBlockState(), ground, CollisionContext.empty())
                && level.isUnobstructed(snow, pos, CollisionContext.of(player));
    }

    @Inject(method = "canPlace(Lnet/minecraft/world/item/context/BlockPlaceContext;Lnet/minecraft/world/level/block/state/BlockState;)Z",
            at = @At("RETURN"), cancellable = true)
    private void neeblocks$allowSnowOnLowGround(BlockPlaceContext context, BlockState state, CallbackInfoReturnable<Boolean> cir) {
        if (neeblocks$isLowGround(context, state)) cir.setReturnValue(neeblocks$mayConvert(context, state));
    }

    @Redirect(method = "place(Lnet/minecraft/world/item/context/BlockPlaceContext;)Lnet/minecraft/world/InteractionResult;",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/BlockItem;placeBlock(Lnet/minecraft/world/item/context/BlockPlaceContext;Lnet/minecraft/world/level/block/state/BlockState;)Z"))
    private boolean neeblocks$placeSnowWithGrass(BlockItem item, BlockPlaceContext context, BlockState state) {
        if (!neeblocks$isLowGround(context, state)) return this.placeBlock(context, state);
        if (!neeblocks$mayConvert(context, state)) return false;
        Level level = context.getLevel();
        BlockPos ground = context.getClickedPos().below();
        BlockState previous = level.getBlockState(ground);
        if (!level.setBlock(ground, Blocks.GRASS_BLOCK.defaultBlockState(), Block.UPDATE_ALL)) return false;
        boolean placed = false;
        try {
            placed = this.placeBlock(context, state);
            return placed;
        } finally {
            if (!placed) level.setBlock(ground, previous, Block.UPDATE_ALL);
        }
    }
}

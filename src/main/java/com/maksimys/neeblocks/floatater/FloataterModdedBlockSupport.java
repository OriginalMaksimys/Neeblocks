package com.maksimys.neeblocks.floatater;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.PushReaction;

/** Compatibility policy for external blocks, not a simulator of arbitrary machines. */
public final class FloataterModdedBlockSupport {
    public static final TagKey<Block> IMMOVABLE = TagKey.create(Registries.BLOCK,
            ResourceLocation.fromNamespaceAndPath("neeblocks", "shiftcore_immovable"));
    public static final TagKey<Block> MOVABLE = TagKey.create(Registries.BLOCK,
            ResourceLocation.fromNamespaceAndPath("neeblocks", "shiftcore_movable"));

    private FloataterModdedBlockSupport() {}

    public static boolean isModded(BlockState state) {
        return !BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace().equals("minecraft");
    }

    public static boolean optedOut(BlockState state) {
        return state.is(IMMOVABLE);
    }

    /** BLOCK is allowed for external BE factories or explicit opt-in; PUSH_ONLY/IGNORE stay rejected. Existing
     * vanilla allowances and the fluid/hardness/extended-piston gates remain. */
    public static boolean permitsReaction(BlockState state) {
        if (!isModded(state) || optedOut(state)) return false;
        PushReaction reaction = state.getPistonPushReaction();
        return reaction == PushReaction.NORMAL || reaction == PushReaction.DESTROY
                || (reaction == PushReaction.BLOCK && (state.is(MOVABLE)
                    || state.getBlock() instanceof EntityBlock));
    }

    public static boolean genericEntityType(BlockEntity entity) {
        BlockState state = entity.getBlockState();
        return isModded(state) && state.getBlock() instanceof EntityBlock
                && !BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(entity.getType())
                        .getNamespace().equals("minecraft")
                && entity.getType().isValid(state);
    }

    /** Accept only well-known transient signal properties on external blocks.
     * Identity, facing, configuration and all other properties stay strict. */
    public static boolean matchesTransientState(BlockState expected, BlockState current) {
        if (expected.getBlock() != current.getBlock() || !isModded(expected)) return false;
        BlockState normalized = expected;
        if (normalized.hasProperty(BlockStateProperties.TRIGGERED))
            normalized = normalized.setValue(BlockStateProperties.TRIGGERED,
                    current.getValue(BlockStateProperties.TRIGGERED));
        if (normalized.hasProperty(BlockStateProperties.POWERED))
            normalized = normalized.setValue(BlockStateProperties.POWERED,
                    current.getValue(BlockStateProperties.POWERED));
        if (normalized.hasProperty(BlockStateProperties.POWER))
            normalized = normalized.setValue(BlockStateProperties.POWER,
                    current.getValue(BlockStateProperties.POWER));
        if (normalized.hasProperty(BlockStateProperties.LIT))
            normalized = normalized.setValue(BlockStateProperties.LIT,
                    current.getValue(BlockStateProperties.LIT));
        return normalized.equals(current);
    }
}

package com.maksimys.neeblocks.snow;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;

/** Called exclusively by the vanilla freeze-top-layer feature. */
public final class SnowDriftWorldgen {
    private SnowDriftWorldgen() {}

    public static boolean shouldCover(WorldGenLevel level, BlockPos pos) {
        // Do not remove snow already placed by another feature or structure.
        if (level.getBlockState(pos).is(Blocks.SNOW) || Snowlogging.layers(level.getBlockState(pos)) > 0) return true;
        return SnowDriftNoise.covered(level.getSeed(), pos.getX(), pos.getZ(),
                strength(level.getBiome(pos)));
    }

    public static BlockState snowState(WorldGenLevel level, BlockPos pos, BlockState vanilla) {
        if (!vanilla.is(Blocks.SNOW)) return vanilla;
        int strength = strength(level.getBiome(pos));
        int layers = SnowDriftNoise.baseLayers(level.getSeed(), pos.getX(), pos.getZ(), strength);
        if (strength > 0) {
            for (Direction direction : Direction.Plane.HORIZONTAL) {
                BlockPos neighbor = pos.relative(direction);
                BlockState state = level.getBlockState(neighbor);
                // Ignore generated snow layers and ordinary ice to avoid feedback from
                // this feature (which may already have visited adjacent columns).
                if (!state.is(Blocks.SNOW) && Snowlogging.layers(state) == 0 && !state.is(Blocks.ICE)
                        && state.isCollisionShapeFullBlock(level, neighbor)) {
                    layers++;
                }
            }
        }
        BlockState existing = level.getBlockState(pos);
        if (existing.is(Blocks.SNOW)) layers = Math.max(layers, existing.getValue(SnowLayerBlock.LAYERS));
        layers = Math.max(layers, Snowlogging.layers(existing));
        return vanilla.setValue(SnowLayerBlock.LAYERS, Math.min(8, layers));
    }

    private static int strength(Holder<Biome> biome) {
        if (biome.is(Biomes.ICE_SPIKES)) return 4; // Bedrock 0.5
        if (biome.is(Biomes.SNOWY_PLAINS)) return 2; // Bedrock 0.25
        if (biome.is(Biomes.SNOWY_TAIGA) || biome.is(Biomes.SNOWY_SLOPES)
                || biome.is(Biomes.GROVE) || biome.is(Biomes.FROZEN_PEAKS)
                || biome.is(Biomes.JAGGED_PEAKS) || biome.is(Biomes.SNOWY_BEACH)
                || biome.is(Biomes.FROZEN_RIVER) || biome.is(Biomes.FROZEN_OCEAN)
                || biome.is(Biomes.DEEP_FROZEN_OCEAN)) return 1; // Bedrock 0.125
        // High-altitude snowfall in ordinary biomes retains vanilla coverage.
        // For unknown cold modded biomes use conservative vanilla behavior.
        return 0;
    }
}

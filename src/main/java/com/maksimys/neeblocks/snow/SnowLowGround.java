package com.maksimys.neeblocks.snow;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;

/** Natural snow uses the same grass conversion as manual snow placement. */
public final class SnowLowGround {
    private SnowLowGround() {}

    private static boolean low(BlockState state) {
        return state.is(Blocks.DIRT_PATH) || state.is(Blocks.FARMLAND);
    }

    public static boolean shouldSnow(Biome biome, LevelReader level, BlockPos pos) {
        BlockPos target = Snowlogging.naturalTarget(level,pos);
        if (Snowlogging.shouldSnow(target.equals(pos) ? biome : level.getBiome(target).value(),level,target)) return true;
        if (biome.shouldSnow(level, pos)) return true;
        // Match the vanilla shouldSnow checks, relaxing only the support shape.
        if (pos.getY() < level.getMinBuildHeight() || pos.getY() >= level.getMaxBuildHeight()
                || biome.getPrecipitationAt(pos) != Biome.Precipitation.SNOW
                || level.getBrightness(LightLayer.BLOCK, pos) >= 10
                || !level.getBlockState(pos).isAir() || !low(level.getBlockState(pos.below()))) return false;
        return !(level instanceof Level live) || live.isUnobstructed(
                Blocks.GRASS_BLOCK.defaultBlockState(), pos.below(), CollisionContext.empty());
    }

    public static boolean place(LevelAccessor level, BlockPos pos, BlockState snow, int flags) {
        BlockPos base = Snowlogging.naturalTarget(level,pos);
        BlockState target = level.getBlockState(base);
        if (snow.is(Blocks.SNOW) && Snowlogging.shouldSnow(level.getBiome(base).value(),level,base))
            return Snowlogging.place(level,base,target,snow.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.LAYERS),flags,true);
        // Do not replace an ineligible plant (e.g. upper half or wet dripleaf).
        if (snow.is(Blocks.SNOW) && level.getBlockState(pos).hasProperty(Snowlogging.LAYERS)) return false;
        BlockPos support = pos.below();
        BlockState previous = level.getBlockState(support);
        if (!snow.is(Blocks.SNOW) || !low(previous)) return level.setBlock(pos, snow, flags);
        if (!level.getBlockState(pos).isAir()) return false;
        BlockState grass = Blocks.GRASS_BLOCK.defaultBlockState();
        if (level instanceof Level live && !live.isUnobstructed(grass, support, CollisionContext.empty())) return false;
        if (!level.setBlock(support, grass, flags)) return false;
        boolean placed = false;
        try {
            placed = level.setBlock(pos, snow, flags);
            return placed;
        } finally {
            if (!placed) level.setBlock(support, previous, flags);
        }
    }
}

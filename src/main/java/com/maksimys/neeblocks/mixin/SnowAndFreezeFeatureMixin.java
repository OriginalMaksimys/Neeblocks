package com.maksimys.neeblocks.mixin;

import com.maksimys.neeblocks.snow.SnowDriftWorldgen;
import com.maksimys.neeblocks.snow.SnowLowGround;
import com.maksimys.neeblocks.snow.Snowlogging;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.SnowAndFreezeFeature;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Keep vanilla freezing, snow survival/light checks, and snowy grass updates. */
@Mixin(SnowAndFreezeFeature.class)
public abstract class SnowAndFreezeFeatureMixin {
    @Redirect(method = "place",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/biome/Biome;shouldSnow(Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;)Z"),
            require = 1, allow = 1)
    private boolean neeblocks$chooseSnowCoverage(Biome biome, LevelReader level, BlockPos pos) {
        if (!SnowLowGround.shouldSnow(biome, level, pos)) return false;
        return !(level instanceof WorldGenLevel worldgen) || SnowDriftWorldgen.shouldCover(worldgen, Snowlogging.naturalTarget(level,pos));
    }

    // In the supplied 1.21.1 bytecode: 0 = ice, 1 = snow, 2 = snowy property beneath snow.
    @Redirect(method = "place",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/WorldGenLevel;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z", ordinal = 1),
            require = 1, allow = 1)
    private boolean neeblocks$placeSnowDrift(WorldGenLevel level, BlockPos pos, BlockState state, int flags) {
        return SnowLowGround.place(level, pos, SnowDriftWorldgen.snowState(level, Snowlogging.naturalTarget(level,pos), state), flags);
    }
}

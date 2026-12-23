package com.maksimys.neeblocks.mixin;

import com.maksimys.neeblocks.snow.SnowLowGround;
import com.maksimys.neeblocks.snow.Snowlogging;
import net.minecraft.world.level.GameRules;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(ServerLevel.class)
public abstract class SnowLowGroundPrecipitationMixin {
    @Redirect(method = "tickPrecipitation(Lnet/minecraft/core/BlockPos;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/biome/Biome;shouldSnow(Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;)Z"), require = 1)
    private boolean neeblocks$allowSnowOnLowGround(Biome biome, LevelReader level, BlockPos pos) {
        return SnowLowGround.shouldSnow(biome, level, pos);
    }

    // In vanilla 1.21.1 this is the third call: ice, thicker snow, first snow layer.
    // NeoForge's 1.21.1 ServerLevel patch does not change these calls.
    @Redirect(method = "tickPrecipitation(Lnet/minecraft/core/BlockPos;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;setBlockAndUpdate(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Z", ordinal = 2), require = 1)
    private boolean neeblocks$placeFirstSnow(ServerLevel level, BlockPos pos, BlockState state) {
        BlockPos base = Snowlogging.naturalTarget(level,pos);
        BlockState plant = level.getBlockState(base);
        if (state.is(Blocks.SNOW) && Snowlogging.shouldSnow(level.getBiome(base).value(),level,base)) {
            int n=Snowlogging.layers(plant);
            int max=Math.min(8,level.getGameRules().getInt(GameRules.RULE_SNOW_ACCUMULATION_HEIGHT));
            return n<max && Snowlogging.place(level,base,plant,n+1,Block.UPDATE_ALL,true);
        }
        if (state.is(Blocks.SNOW) && level.getBlockState(pos).hasProperty(Snowlogging.LAYERS)) return false;
        BlockState below = level.getBlockState(pos.below());
        if (state.is(Blocks.SNOW) && (below.is(Blocks.DIRT_PATH) || below.is(Blocks.FARMLAND)))
            return SnowLowGround.place(level, pos, state, Block.UPDATE_ALL);
        return level.setBlockAndUpdate(pos, state);
    }
}

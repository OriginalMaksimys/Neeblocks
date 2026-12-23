package com.maksimys.neeblocks.client;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;

/** Read-only view of the captured blocks overlaid on the real client world. */
final class CarrierRenderView implements BlockAndTintGetter {
    private final Level level;
    private final BlockPos anchor;
    private final Map<BlockPos, BlockState> states;
    private final Map<Long, Integer> roofs;
    private final Map<BlockPos, BlockEntity> visuals;
    private final Map<Long, Integer> worldHeights = new HashMap<>();

    CarrierRenderView(Level level, BlockPos anchor, Map<BlockPos, BlockState> states, Map<Long, Integer> roofs) {
        this(level, anchor, states, roofs, Map.of());
    }

    CarrierRenderView(Level level, BlockPos anchor, Map<BlockPos, BlockState> states,
                      Map<Long, Integer> roofs, Map<BlockPos, BlockEntity> visuals) {
        this.level = level;
        this.anchor = anchor;
        this.states = states;
        this.roofs = roofs;
        this.visuals = visuals;
    }

    static long column(int x, int z) { return ((long)x << 32) | (z & 0xffffffffL); }
    static Map<Long, Integer> roofs(Map<BlockPos, BlockState> states) {
        Map<Long, Integer> result = new HashMap<>();
        states.forEach((p, s) -> {
            if (s.blocksMotion() || !s.getFluidState().isEmpty() || s.is(BlockTags.LEAVES))
                result.merge(column(p.getX(), p.getZ()), p.getY() + 1, Math::max);
        });
        return Map.copyOf(result);
    }
    Level level() { return level; }
    BlockPos worldPos(BlockPos offset) { return anchor.offset(offset); }
    boolean openColumn(BlockPos pos, int exposedY) {
        BlockPos world = worldPos(pos);
        long key = column(pos.getX(), pos.getZ());
        int height = worldHeights.computeIfAbsent(key, k -> level.getHeight(Heightmap.Types.MOTION_BLOCKING, world.getX(), world.getZ()));
        if (height > (long)anchor.getY()+exposedY) return false;
        Integer roof = roofs.get(key);
        return roof == null || roof <= exposedY;
    }
    @Override public BlockState getBlockState(BlockPos pos) {
        BlockState carried = states.get(pos);
        return carried != null ? carried : level.getBlockState(worldPos(pos));
    }
    @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
    @Override public BlockEntity getBlockEntity(BlockPos pos) {
        return states.containsKey(pos) ? visuals.get(pos) : level.getBlockEntity(worldPos(pos));
    }
    @Override public int getBrightness(LightLayer layer, BlockPos pos) { return level.getBrightness(layer, worldPos(pos)); }
    @Override public int getRawBrightness(BlockPos pos, int amount) { return level.getRawBrightness(worldPos(pos), amount); }
    @Override public boolean canSeeSky(BlockPos pos) { return openColumn(pos, pos.getY()); }
    @Override public int getHeight() { return level.getHeight(); }
    @Override public int getMinBuildHeight() { return level.getMinBuildHeight() - anchor.getY(); }
    @Override public float getShade(Direction dir, boolean shade) { return level.getShade(dir, shade); }
    @Override public LevelLightEngine getLightEngine() { return level.getLightEngine(); }
    @Override public int getBlockTint(BlockPos pos, ColorResolver resolver) { return level.getBlockTint(worldPos(pos), resolver); }
}

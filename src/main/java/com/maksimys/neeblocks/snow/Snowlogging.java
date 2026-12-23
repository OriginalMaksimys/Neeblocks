package com.maksimys.neeblocks.snow;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.Tilt;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;

public final class Snowlogging {
    public static final IntegerProperty LAYERS = IntegerProperty.create("snow_layers", 0, 8);
    private Snowlogging() {}

    // Called while constructing state definitions: do NOT refer to Blocks.* here.
    public static boolean supportedClass(Object owner) {
        if (!(owner instanceof Block)) return false;
        Class<?> c = owner.getClass();
        return c == TallGrassBlock.class || c == FlowerBlock.class || c == WitherRoseBlock.class
                || c == MushroomBlock.class || c == FungusBlock.class || c == RootsBlock.class
                || c == NetherSproutsBlock.class
                || c == SaplingBlock.class || c == MangrovePropaguleBlock.class
                || c == DeadBushBlock.class || c == BambooSaplingBlock.class
                || c == BambooStalkBlock.class || c == SugarCaneBlock.class
                || c == PinkPetalsBlock.class || c == SmallDripleafBlock.class
                || c == BigDripleafBlock.class || c == BigDripleafStemBlock.class
                || c == DoublePlantBlock.class || c == TallFlowerBlock.class;
        // SporeBlossomBlock and aquatic vegetation deliberately not registered.
    }
    public static boolean supports(BlockState state) {
        return state.hasProperty(LAYERS)
                && (!state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)
                    || state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.LOWER)
                && (!(state.getBlock() instanceof MangrovePropaguleBlock)
                    || !state.getValue(BlockStateProperties.HANGING));
    }
    private static int stemFamily(BlockState state) {
        Block b = state.getBlock();
        if (b instanceof BambooStalkBlock || b instanceof BambooSaplingBlock) return 1;
        if (b instanceof SugarCaneBlock) return 2;
        if (b instanceof BigDripleafBlock || b instanceof BigDripleafStemBlock) return 3;
        if (b instanceof DoublePlantBlock) return 4;
        return 0;
    }
    private static boolean sameStem(BlockState a, BlockState b) {
        int family = stemFamily(a);
        return family != 0 && family == stemFamily(b)
                && (family != 4 || a.getBlock() == b.getBlock());
    }
    // Vanilla precipitation samples a heightmap position. It can be inside or
    // above a tall plant, depending on the plant's collision/motion properties.
    // Only descend the contiguous plant, never through an unrelated roof or air.
    public static BlockPos naturalTarget(LevelReader level, BlockPos pos) {
        BlockPos at = pos;
        BlockState state = level.getBlockState(at);
        if (state.isAir() && at.getY() > level.getMinBuildHeight()) {
            BlockState below = level.getBlockState(at.below());
            if (stemFamily(below) == 0 || !below.hasProperty(LAYERS)) return pos;
            at = at.below(); state = below;
        }
        if (stemFamily(state) == 0 || !state.hasProperty(LAYERS)) return pos;
        if (stemFamily(state) == 4) {
            if (state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER
                    && at.getY() > level.getMinBuildHeight()) {
                BlockState lower = level.getBlockState(at.below());
                if (sameStem(state, lower) && supports(lower)) return at.below();
                return pos;
            }
            return supports(state) ? at : pos;
        }
        for (int i=0; i<32 && at.getY()>level.getMinBuildHeight(); i++) {
            BlockState below = level.getBlockState(at.below());
            if (!sameStem(state,below)) break;
            at = at.below(); state = below;
        }
        return supports(state) ? at : pos;
    }
    public static int layers(BlockState state) { return supports(state) ? state.getValue(LAYERS) : 0; }
    public static BlockState withLayers(BlockState state, int n) {
        BlockState next = state.setValue(LAYERS, Math.max(0, Math.min(8, n)));
        // Covering an already tilted leaf with a full layer stack straightens
        // it. Any scheduled vanilla tilt tick sees NONE instead of continuing
        // an old weight-triggered tilt sequence.
        if (layers(next) == 8 && next.getBlock() instanceof BigDripleafBlock
                && next.hasProperty(BlockStateProperties.TILT))
            next = next.setValue(BlockStateProperties.TILT, Tilt.NONE);
        return next;
    }
    public static BlockState snow(int n) { return Blocks.SNOW.defaultBlockState().setValue(BlockStateProperties.LAYERS, n); }
    // Avoid accessing Blocks.SNOW during vanilla state cache initialization.
    private static final class ShapeCache { private static final VoxelShape[] SHAPES = makeShapes(); }
    private static VoxelShape[] makeShapes() {
        VoxelShape[] s = new VoxelShape[9];
        s[0]=Shapes.empty();
        for (int i=1;i<=8;i++) s[i]=Block.box(0,0,0,16,i*2,16);
        return s;
    }
    public static VoxelShape outline(int n) { return ShapeCache.SHAPES[n]; }
    public static VoxelShape collision(int n) { return ShapeCache.SHAPES[n-1]; }
    public static boolean canCover(LevelReader level, BlockPos pos, BlockState plant) {
        return supports(plant) && plant.getFluidState().isEmpty()
                && !sameStem(plant, level.getBlockState(pos.below())) && plant.canSurvive(level,pos)
                && snow(1).canSurvive(level,pos);
    }
    public static boolean shouldSnow(Biome biome, LevelReader level, BlockPos pos) {
        return pos.getY() >= level.getMinBuildHeight() && pos.getY() < level.getMaxBuildHeight()
                && biome.getPrecipitationAt(pos) == Biome.Precipitation.SNOW
                && level.getBrightness(LightLayer.BLOCK,pos) < 10
                && canCover(level,pos,level.getBlockState(pos));
    }
    public static boolean place(LevelAccessor level, BlockPos pos, BlockState plant, int n, int flags, boolean natural) {
        if (!canCover(level,pos,plant) || n <= layers(plant) || n > 8) return false;
        BlockState next = withLayers(plant,n);
        if (!natural && level instanceof Level live && !live.isUnobstructed(next,pos,CollisionContext.empty())) return false;
        if (natural && level instanceof Level) Block.pushEntitiesUp(plant,next,level,pos);
        boolean placed = level.setBlock(pos,next,flags);
        if (placed && !(level instanceof Level)) {
            BlockPos below = pos.below();
            BlockState ground = level.getBlockState(below);
            if (ground.hasProperty(BlockStateProperties.SNOWY) && !ground.getValue(BlockStateProperties.SNOWY))
                level.setBlock(below, ground.setValue(BlockStateProperties.SNOWY,true), flags);
        }
        return placed;
    }
}

package com.maksimys.neeblocks.client;

import com.maksimys.neeblocks.mixin.SnowRenderRegionAccessor;
import com.maksimys.neeblocks.snow.Snowlogging;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.chunk.RenderChunkRegion;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FlowerPotBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

/** A visual-only classification done once per normal chunk-model bake, not each weather tick. */
public final class SnowyPlantRender {
    private static final TagKey<Block> PLANTS = TagKey.create(Registries.BLOCK,
            ResourceLocation.fromNamespaceAndPath("neeblocks", "snowy_plants"));
    private static final Direction[] HORIZONTAL = {Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST};
    private SnowyPlantRender() {}

    public static VertexConsumer wrap(BlockState state, BlockPos pos, BlockAndTintGetter region,
            VertexConsumer out, RenderType layer) {
        if (!(region instanceof RenderChunkRegion)) return out;
        return wrapForLevel(state, pos, region, ((SnowRenderRegionAccessor) region).neeblocks$getLevel(), out, layer);
    }

    static boolean carrierCandidate(BlockState state) {
        return state.is(BlockTags.LEAVES) || isGround(state) || state.is(PLANTS)
                || state.is(Blocks.AZALEA) || state.is(Blocks.FLOWERING_AZALEA);
    }

    static VertexConsumer wrapCarrier(BlockState state, BlockPos pos, CarrierRenderView region,
            VertexConsumer out, RenderType layer) {
        return wrapForLevel(state, pos, region, region.level(), out, layer);
    }

    private static VertexConsumer wrapForLevel(BlockState state, BlockPos pos, BlockAndTintGetter region,
            Level level, VertexConsumer out, RenderType layer) {
        boolean frost = WavingWaterShader.canMarkFrost(layer);
        boolean azalea = WavingWaterShader.canMarkAzalea(layer)
                && (state.is(Blocks.AZALEA) || state.is(Blocks.FLOWERING_AZALEA));
        if (!frost && !azalea) return out;
        boolean leaves = state.is(BlockTags.LEAVES);
        boolean ground = isGround(state);
        if (!azalea && !leaves && !ground && !state.is(PLANTS)) return out;
        float axis = azalea ? azaleaAxis(region, pos) : 1.0F;
        float amount = 0.0F;
        if (frost && state.getFluidState().isEmpty()) {
            // Physical snow cover is not weather: it works in any dimension.
            // Only temporary snowfall frost requires a sky-lit dimension.
            amount = classify(state, pos, region, level, leaves, ground);
        }
        boolean inset = azalea && (axis != 1.0F || obstructed(region, pos.above()));
        if (amount == 0.0F && axis == 1.0F && !inset) return out;
        // abs(y) in [0.5, 1]: encoded frost strength. Positive=permanent, negative=weather.
        // 0.5 with a non-default axis means wind masking only (no frost).
        float kind = Math.copySign(0.5F + 0.5F * Math.abs(amount), amount);
        return new FrostConsumer(out, axis, kind, state.getBlock() instanceof FlowerPotBlock, inset);
    }

    public static VertexConsumer unmarked(VertexConsumer consumer) {
        return consumer instanceof FrostConsumer frost ? frost.out : consumer;
    }

    /** Keep culled quads only for moving azalea geometry near an obstruction. */
    public static boolean keepAzaleaFaces(BlockState state, BlockPos pos, BlockAndTintGetter region,
            RenderType layer) {
        return region instanceof RenderChunkRegion && WavingWaterShader.canMarkAzalea(layer)
                && obstructedAzalea(state, pos, region);
    }

    /** The Sodium path must not depend on vanilla shader registration. */
    public static boolean obstructedAzalea(BlockState state, BlockPos pos, BlockAndTintGetter region) {
        return region != null && (state.is(Blocks.AZALEA) || state.is(Blocks.FLOWERING_AZALEA))
                && (azaleaAxis(region, pos) != 1.0F || obstructed(region, pos.above()));
    }

    private static float azaleaAxis(BlockAndTintGetter region, BlockPos pos) {
        boolean x = obstructed(region, pos.relative(Direction.EAST)) || obstructed(region, pos.relative(Direction.WEST));
        boolean z = obstructed(region, pos.relative(Direction.NORTH)) || obstructed(region, pos.relative(Direction.SOUTH));
        if (!x && !z && (obstructed(region, pos.relative(Direction.EAST).relative(Direction.NORTH))
                || obstructed(region, pos.relative(Direction.EAST).relative(Direction.SOUTH))
                || obstructed(region, pos.relative(Direction.WEST).relative(Direction.NORTH))
                || obstructed(region, pos.relative(Direction.WEST).relative(Direction.SOUTH)))) { x = true; z = true; }
        return x ? (z ? -0.95F : -1.0F) : (z ? 0.95F : 1.0F);
    }

    public static boolean isGround(BlockState state) {
        return state.is(BlockTags.DIRT) || state.is(Blocks.FARMLAND)
                || state.is(Blocks.DIRT_PATH) || state.is(Blocks.MOSS_CARPET);
    }

    public static boolean isSnow(BlockState state) {
        return state.is(Blocks.SNOW) || state.is(Blocks.SNOW_BLOCK) || Snowlogging.layers(state)>0;
    }

    private static boolean persistentGround(BlockState state) {
        return state.is(Blocks.DIRT) || state.is(Blocks.COARSE_DIRT)
                || state.is(Blocks.ROOTED_DIRT) || state.is(Blocks.MOSS_BLOCK);
    }

    private static boolean obstructed(BlockAndTintGetter region, BlockPos pos) {
        BlockState s = region.getBlockState(pos);
        return !s.isAir() && (s.blocksMotion() || s.is(BlockTags.LEAVES)
                || !s.getCollisionShape(region, pos).isEmpty()
                || !s.getOcclusionShape(region, pos).isEmpty()
                || s.is(Blocks.SNOW));
    }

    /** 0 = ordinary, 1..4 = weather frost, 9..12 = persistent snow cover.
     * 5/6 = exposed/partially exposed leaves (weather only).
     * Code 13 is reserved for old leaf meshes; it is no longer emitted.
     * Only the unused two high bits in each compressed position word carry this value. */
    public static int sodiumFrostCode(BlockState state, BlockPos pos, BlockAndTintGetter region, Level level) {
        if (level == null || region == null || !carrierCandidate(state) || !state.getFluidState().isEmpty()) return 0;
        float amount = classify(state, pos, region, level, state.is(BlockTags.LEAVES), isGround(state));
        if (amount == 0.0F) return 0;
        if (state.is(BlockTags.LEAVES)) return amount <= -0.99F ? 5 : 6;
        int strength = Math.max(1, Math.min(4, Math.round(Math.abs(amount) * 4)));
        return amount > 0 ? 8 + strength : strength;
    }

    private static float classify(BlockState state, BlockPos pos, BlockAndTintGetter region,
            Level level, boolean leaves, boolean ground) {
        if (ground) {
            // Surface + three continuous ground blocks below it. Never jump across a cave,
            // water, a stone roof or a separate soil layer. Climate is sampled at the surface.
            BlockPos surface = pos;
            BlockState surfaceState = state;
            for (int depth = 0; depth <= 3; depth++) {
                BlockPos above = surface.above();
                BlockState cover = region.getBlockState(above);
                float strength = 1.0F - depth * 0.25F;
                if (isSnow(cover) && persistentGround(surfaceState)) return strength;
                if (isGround(cover) && cover.getFluidState().isEmpty()) {
                    surface = above;
                    surfaceState = cover;
                    continue;
                }
                int exposedY = above.getY() + (isSnow(cover) ? 1 : 0);
                if (!level.dimensionType().hasSkyLight()
                        || precipitation(region, level, surface) != Biome.Precipitation.SNOW)
                    return 0.0F;
                if (isOpenColumn(region, level, surface, exposedY)) return -strength;
                // A lower ledge is its own surface, even far below another soil layer.
                // Test access to falling snow at the surface, not the distance to the
                // highest block in this column. Never jump across gaps for depth frost.
                if (openToSideSnow(region, level, above)) return -strength;
                return 0.0F;
            }
            return 0.0F;
        }
        BlockPos above = pos.above();
        boolean snowyClimate = level.dimensionType().hasSkyLight()
                && precipitation(region, level, pos) == Biome.Precipitation.SNOW;
        // A leaf's material frost is always weather-driven. A snow layer has its
        // own visible geometry, and may accumulate or melt at any tick; it must
        // never change a leaf mesh to the permanent-frost material. Keeping this
        // rule even for sheltered snow avoids a full-strength jump on rebuild.
        if (leaves) {
            if (!snowyClimate) return 0.0F;
            if (leafWeatherOpening(region, level, above)) return -1.0F;
            for (Direction direction : HORIZONTAL) {
                BlockPos neighbor = pos.relative(direction);
                if (leafWeatherOpening(region, level, neighbor)
                        && precipitation(region, level, neighbor) == Biome.Precipitation.SNOW)
                    return -0.85F;
            }
            return 0.0F;
        }
        if (!snowyClimate) return 0.0F;
        if (isOpenColumn(region, level, pos, above.getY())) return -1.0F;
        for (Direction direction : HORIZONTAL) {
            BlockPos neighbor = pos.relative(direction);
            if (!isOpenColumn(region, level, neighbor, pos.getY())) continue;
            BlockState neighborState = region.getBlockState(neighbor);
            if (neighborState.blocksMotion() || !neighborState.getFluidState().isEmpty()
                    || neighborState.is(BlockTags.LEAVES)) continue;
            if (precipitation(region, level, neighbor) != Biome.Precipitation.SNOW) continue;
            return -0.85F;
        }
        return 0.0F;
    }

    /** Treat a loose snow layer as weather-transparent, not as a solid roof.
     * The opening cell comes from the mesh's render view. Allow the heightmap
     * to include this cell, so an air/snow change in the live world while the
     * worker uses an older snapshot cannot switch the leaf's exposure code.
     * A solid block (including a snow block) or any higher roof still blocks
     * this opening; another genuinely open side may remain eligible. */
    private static boolean leafWeatherOpening(BlockAndTintGetter region, Level level, BlockPos opening) {
        BlockState cover = region.getBlockState(opening);
        if (!cover.getFluidState().isEmpty() || cover.is(BlockTags.LEAVES)) return false;
        boolean looseSnow = cover.is(Blocks.SNOW) || Snowlogging.layers(cover) > 0;
        if (!looseSnow && !cover.isAir() && (cover.blocksMotion() || !cover.getCollisionShape(region, opening).isEmpty()
                || !cover.getOcclusionShape(region, opening).isEmpty())) return false;
        return isOpenColumn(region, level, opening, opening.getY() + 1);
    }

    private static boolean openToSideSnow(BlockAndTintGetter region, Level level, BlockPos air) {
        BlockState cover = region.getBlockState(air);
        if (cover.blocksMotion() || !cover.getFluidState().isEmpty() || cover.is(BlockTags.LEAVES)) return false;
        for (Direction direction : HORIZONTAL) {
            BlockPos neighbor = air;
            for (int step = 1; step <= 3; step++) {
                neighbor = neighbor.relative(direction);
                BlockState state = region.getBlockState(neighbor);
                if (state.blocksMotion() || !state.getFluidState().isEmpty() || state.is(BlockTags.LEAVES)) break;
                if (isOpenColumn(region, level, neighbor, neighbor.getY())
                        && precipitation(region, level, neighbor) == Biome.Precipitation.SNOW)
                    return true;
            }
        }
        return false;
    }

    private static Biome.Precipitation precipitation(BlockAndTintGetter region, Level level, BlockPos pos) {
        BlockPos world = region instanceof CarrierRenderView moving ? moving.worldPos(pos) : pos;
        return level.getBiome(world).value().getPrecipitationAt(world);
    }

    private static boolean isOpenColumn(BlockAndTintGetter region, Level level, BlockPos pos, int exposedY) {
        if (region instanceof CarrierRenderView moving) return moving.openColumn(pos, exposedY);
        return level.getHeight(Heightmap.Types.MOTION_BLOCKING, pos.getX(), pos.getZ()) <= exposedY;
    }

    // BLOCK's normal attribute is unused by vanilla solid/cutout shaders. Encode an impossible
    // unit normal (abs(x)>=0.94, abs(y)>=0.49), plus original quad shading in z.
    private static final class FrostConsumer implements VertexConsumer {
        private final VertexConsumer out;
        private final float axis, kind;
        private final boolean potted, insetAzalea;
        private float[] shades;
        private int vertex;
        FrostConsumer(VertexConsumer out, float axis, float kind, boolean potted, boolean insetAzalea) {
            this.out = out; this.axis = axis; this.kind = kind; this.potted = potted; this.insetAzalea = insetAzalea;
        }
        private float shade() {
            return shades == null || vertex >= shades.length ? 1.0F : Math.max(0.0F, Math.min(1.0F, shades[vertex++]));
        }
        @Override public void putBulkData(PoseStack.Pose pose, BakedQuad quad, float[] brightness,
                float r, float g, float b, float a, int[] lights, int overlay, boolean readColor) {
            if (potted) {
                String sprite = quad.getSprite().contents().name().getPath();
                if (sprite.equals("block/flower_pot") || sprite.equals("block/dirt")) {
                    out.putBulkData(pose, quad, brightness, r, g, b, a, lights, overlay, readColor);
                    return;
                }
            }
            // The original baked model and the caller's pose stay untouched. A tiny
            // local inset prevents coplanar faces when vanilla side culling is bypassed.
            if (insetAzalea) {
                pose = pose.copy();
                pose.pose().translate(0.00125F, 0.00125F, 0.00125F).scale(0.9975F);
            }
            shades = brightness; vertex = 0;
            try {
                VertexConsumer.super.putBulkData(pose, quad, brightness, r, g, b, a, lights, overlay, readColor);
            } finally { shades = null; }
        }
        @Override public void addVertex(float x, float y, float z, int color, float u, float v,
                int overlay, int light, float nx, float ny, float nz) {
            out.addVertex(x, y, z, color, u, v, overlay, light, axis, kind, shade());
        }
        @Override public VertexConsumer addVertex(float x, float y, float z) { out.addVertex(x,y,z); return this; }
        @Override public VertexConsumer setColor(int r,int g,int b,int a) { out.setColor(r,g,b,a); return this; }
        @Override public VertexConsumer setUv(float u,float v) { out.setUv(u,v); return this; }
        @Override public VertexConsumer setUv1(int u,int v) { out.setUv1(u,v); return this; }
        @Override public VertexConsumer setUv2(int u,int v) { out.setUv2(u,v); return this; }
        @Override public VertexConsumer setNormal(float x,float y,float z) { out.setNormal(axis,kind,shade()); return this; }
    }
}

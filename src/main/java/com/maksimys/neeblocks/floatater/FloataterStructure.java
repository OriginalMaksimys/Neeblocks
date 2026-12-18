package com.maksimys.neeblocks.floatater;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import com.maksimys.neeblocks.block.ShiftcoreBlock;
import com.maksimys.neeblocks.NeeblocksMod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.BasePressurePlateBlock;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.SignBlock;
import net.minecraft.world.level.block.AbstractBannerBlock;
import net.minecraft.world.level.block.PointedDripstoneBlock;
import net.minecraft.world.level.block.WallSignBlock;
import net.minecraft.world.level.block.WallHangingSignBlock;
import net.minecraft.world.level.block.CeilingHangingSignBlock;
import net.minecraft.world.level.block.GrindstoneBlock;
import net.minecraft.world.level.block.BellBlock;
import net.minecraft.world.level.block.FlowerPotBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.WallBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.RedStoneWireBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Phase 1: safe structure discovery for a Floatater.
 * No world changes are performed here.
 *
 * The 24w14potato capture algorithm uses face-to-face collision shapes,
 * plus special block-attachment rules. This implementation handles
 * ordinary collision shapes and forward pushing; special attachment
 * exceptions will be implemented with the carrier stage.
 */
public final class FloataterStructure {
    public static final int MAX_SPAN = 160;
    public static final int MAX_CAPTURE_BLOCKS = 12_288;
    private static final int MAX_ENCLOSED_WATER = 256;
    // Bound the additional search so a forest is never accepted as one platform.
    private static final int MAX_ISOLATED_LEAVES = 1024;
    private static final int MAX_CONNECTED_LOGS = 512;
    // Only a small, fully loaded and isolated natural-soil pocket near world bottom may be cargo.
    private static final int MAX_PORTABLE_BOTTOM_TERRAIN = 192;
    private static final int BOTTOM_TERRAIN_START_HEIGHT = 5;
    private static final int BOTTOM_TERRAIN_CEILING_HEIGHT = 8;
    private static final int MAX_PORTABLE_ISOLATED_END_TERRAIN = 4096;

    public record Capture(Map<BlockPos, BlockState> blocks,
                          BlockPos min,
                          BlockPos max,
                          int poweredFloataters,
                          BlockPos origin,
                          Map<BlockPos, BlockPos> captureParents,
                          Map<BlockPos, String> captureLinks) {
        public int count() {
            return blocks.size();
        }

        /** Stage 20.7 diagnostics only: the BFS path that brought a block into the cargo. */
        public String describeCapturePath(BlockPos source) {
            if (!blocks.containsKey(source)) return "not selected: " + source;
            List<String> steps = new ArrayList<>();
            Set<BlockPos> visited = new HashSet<>();
            BlockPos current = source;
            while (current != null && visited.add(current) && steps.size() <= MAX_CAPTURE_BLOCKS) {
                String block = BuiltInRegistries.BLOCK.getKey(blocks.get(current).getBlock()).toString();
                String join = captureLinks.getOrDefault(current, "root");
                steps.add(current + "[" + block + ";" + join + "]");
                if (current.equals(origin)) break;
                current = captureParents.get(current);
            }
            Collections.reverse(steps);
            if (steps.size() > 22) {
                return String.join(" -> ", steps.subList(0, 9))
                        + " -> ... (" + (steps.size() - 18) + " intermediate blocks) ... -> "
                        + String.join(" -> ", steps.subList(steps.size() - 9, steps.size()));
            }
            return String.join(" -> ", steps);
        }
    }

    private FloataterStructure() {}

    /**
     * There is no reliable 'player placed' flag in vanilla BlockStates.
     * Stage 19 deliberately uses a conservative rooted-terrain heuristic,
     * rather than assuming that every dirt/stone block belongs to the world.
     * Only full, common terrain materials are eligible; construction blocks
     * and decorative/functional blocks are never considered terrain anchors.
     */
    private static boolean isNaturalTerrain(BlockState state) {
        // Surface paths and tilled soil are part of grounded landscapes only when
        // their supporting columns meet the same rooted-mass requirements.
        // Detached dirt-path/farmland decks in mid-air remain portable.
        return state.is(Blocks.DIRT_PATH) || state.is(Blocks.FARMLAND)
                || state.is(Blocks.GRASS_BLOCK) || state.is(Blocks.DIRT)
                || state.is(Blocks.COARSE_DIRT) || state.is(Blocks.PODZOL)
                || state.is(Blocks.MYCELIUM) || state.is(Blocks.ROOTED_DIRT)
                || state.is(Blocks.MUD) || state.is(Blocks.CLAY)
                || state.is(Blocks.STONE) || state.is(Blocks.DEEPSLATE)
                || state.is(Blocks.TUFF) || state.is(Blocks.ANDESITE)
                || state.is(Blocks.DIORITE) || state.is(Blocks.GRANITE)
                || state.is(Blocks.CRIMSON_NYLIUM) || state.is(Blocks.WARPED_NYLIUM)
                || state.is(Blocks.SAND) || state.is(Blocks.RED_SAND)
                || state.is(Blocks.GRAVEL) || state.is(Blocks.NETHERRACK)
                || state.is(Blocks.END_STONE);
    }

    private static boolean naturalAt(ServerLevel level, BlockPos pos) {
        return !level.isOutsideBuildHeight(pos) && level.hasChunkAt(pos)
                && isNaturalTerrain(level.getBlockState(pos));
    }

    // The bottom bedrock layer is a terrain anchor, NEVER cargo. The ordinary
    // naturalAt predicate deliberately excludes bedrock so we cannot capture it.
    private static boolean bedrockAt(ServerLevel level, BlockPos pos) {
        return !level.isOutsideBuildHeight(pos) && level.hasChunkAt(pos)
                && level.getBlockState(pos).is(Blocks.BEDROCK);
    }

    /**
     * Ordinary blocks do not store whether a player placed them. At the
     * dimension's floor the old support-depth heuristic could classify even
     * an isolated dirt/grass platform as nonportable because bedrock counts as
     * two layers of support. Distinguish a small bounded soil pocket from a
     * continuous terrain mass without ever loading an unknown chunk.
     *
     * Count all six-face-connected *natural* terrain blocks, ignoring bedrock
     * itself. Natural ground extending above the shallow bottom band, into
     * unloaded chunks, or beyond the strict size limit stays rooted.
     *
     * Only cache negative rootedTerrain results for a VERIFIED small pocket.
     * Caching positive rooted results for a failed/large search could
     * mistakenly pin unrelated columns which are not grounded themselves.
     */
    private static boolean isSmallIsolatedBottomTerrain(ServerLevel level, BlockPos start,
                                                         Map<BlockPos, Boolean> terrainCache) {
        if (!naturalAt(level, start)) return false;
        int minY = level.getMinBuildHeight();
        if (start.getY() > minY + BOTTOM_TERRAIN_START_HEIGHT) return false;

        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        Set<BlockPos> component = new HashSet<>();
        BlockPos first = start.immutable();
        queue.addLast(first);
        component.add(first);

        while (!queue.isEmpty()) {
            if (component.size() > MAX_PORTABLE_BOTTOM_TERRAIN) return false;
            BlockPos current = queue.removeFirst();
            for (Direction side : Direction.values()) {
                BlockPos neighbor = current.relative(side);
                if (level.isOutsideBuildHeight(neighbor)) continue;
                // Fail closed at chunk edges: never assume missing neighbors are air.
                if (!level.hasChunkAt(neighbor)) return false;
                if (!isNaturalTerrain(level.getBlockState(neighbor))) continue;
                // A tall column cannot qualify as an isolated bottom-floor slab.
                if (neighbor.getY() > minY + BOTTOM_TERRAIN_CEILING_HEIGHT) return false;
                BlockPos immutable = neighbor.immutable();
                if (component.add(immutable)) {
                    if (component.size() > MAX_PORTABLE_BOTTOM_TERRAIN) return false;
                    queue.addLast(immutable);
                }
            }
        }

        for (BlockPos pos : component) terrainCache.put(pos, false);
        return true;
    }

    /**
     * Unlike a mainland, a small End island has no physical connection to a
     * larger terrain mass. The ordinary two-layer rooted-terrain heuristic
     * falsely leaves its center behind while capturing its rim. Decide using
     * the WHOLE 6-connected natural-terrain component instead of its depth.
     *
     * Never load chunks. A component connected to unloaded space, bedrock, a
     * world boundary or more than the small-island budget is NOT portable.
     * Search results (including refusals) are cached for this capture attempt
     * so a main-island scan cannot repeat thousands of flood fills.
     *
     * Include other natural terrain in the component: adding a dirt/stone
     * bridge must not turn one section of mainland into a "small End island".
     */
    private static boolean isSmallIsolatedEndTerrain(ServerLevel level, BlockPos start,
                                                      Map<BlockPos, Boolean> islandCache,
                                                      Map<BlockPos, Boolean> terrainCache) {
        Boolean cached = islandCache.get(start);
        if (cached != null) return cached;
        if (!isNaturalTerrain(level.getBlockState(start))) return false;

        ArrayDeque<BlockPos> pending = new ArrayDeque<>();
        Set<BlockPos> component = new HashSet<>();
        BlockPos root = start.immutable();
        pending.addLast(root);
        component.add(root);
        boolean isolated = true;

        while (!pending.isEmpty() && isolated) {
            if (component.size() > MAX_PORTABLE_ISOLATED_END_TERRAIN) {
                isolated = false;
                break;
            }
            BlockPos pos = pending.removeFirst();
            for (Direction face : Direction.values()) {
                BlockPos next = pos.relative(face);
                if (level.isOutsideBuildHeight(next)
                        || !level.hasChunkAt(next)
                        || !level.getWorldBorder().isWithinBounds(next)) {
                    isolated = false;
                    break;
                }
                BlockState neighbor = level.getBlockState(next);
                if (neighbor.is(Blocks.BEDROCK)) {
                    isolated = false;
                    break;
                }
                if (isNaturalTerrain(neighbor) && component.add(next.immutable())) {
                    if (Boolean.FALSE.equals(islandCache.get(next))) { isolated=false; break; }
                    if (component.size() > MAX_PORTABLE_ISOLATED_END_TERRAIN) {
                        isolated = false;
                        break;
                    }
                    pending.addLast(next.immutable());
                }
            }
        }

        for (BlockPos pos : component) {
            islandCache.put(pos, isolated);
            if (isolated) terrainCache.put(pos, false);
        }
        return isolated;
    }

    /**
     * Treat a cell as immobile terrain only if it is rooted in at least two
     * deeper terrain layers AND is laterally supported by at least two other
     * rooted columns. A single-block foundation/floor made from stone or dirt
     * remains portable if it is not connected to a bulk terrain mass.
     *
     * This predicate never loads chunks. For uncertain cases it returns false
     * and the existing maximum-size / obstruction safeguards remain active.
     */
    private static boolean rootedTerrain(ServerLevel level, BlockPos pos,
                                         Map<BlockPos, Boolean> cache,
                                         Map<BlockPos, Boolean> isolatedEndIslandCache) {
        Boolean cached = cache.get(pos);
        if (cached != null) return cached;
        boolean rooted = false;
        if (naturalAt(level, pos)) {
            BlockState terrain = level.getBlockState(pos);
            // Cave walls/ceilings are terrain too, not only columns below a house.
            // A bounded component check keeps detached rock builds and End islands movable.
            if (terrain.is(Blocks.DEEPSLATE) || terrain.is(Blocks.NETHERRACK)
                    || terrain.is(Blocks.STONE) || terrain.is(Blocks.END_STONE)) {
                if (!terrain.is(Blocks.END_STONE) && isSmallIsolatedBottomTerrain(level,pos,cache)) return false;
                boolean isolated = isSmallIsolatedEndTerrain(level, pos, isolatedEndIslandCache, cache);
                cache.put(pos.immutable(), !isolated);
                return !isolated;
            }
            BlockPos down1 = pos.below();
            BlockPos down2 = pos.below(2);
            // Deep underground, the second supporting layer may be bedrock,
            // or Y=-65 may lie outside the build height directly below bedrock.
            boolean firstSupport = naturalAt(level, down1) || bedrockAt(level, down1);
            boolean secondSupport = naturalAt(level, down2) || bedrockAt(level, down2)
                    || (bedrockAt(level, down1) && level.isOutsideBuildHeight(down2));
            if (firstSupport && secondSupport) {
                int neighbors = 0;
                for (Direction d : Direction.Plane.HORIZONTAL) {
                    BlockPos side = pos.relative(d);
                    if (naturalAt(level, side)
                            && (naturalAt(level, side.below()) || bedrockAt(level, side.below()))) {
                        neighbors++;
                    }
                }
                rooted = neighbors >= 2;
                // A compact player-built soil platform close to bedrock is not
                // necessarily world terrain. Preserve the old terrain rule
                // everywhere else, and never make a big landmass movable.
                if (rooted && isSmallIsolatedBottomTerrain(level, pos, cache)) {
                    rooted = false;
                }
            }
        }
        cache.put(pos.immutable(), rooted);
        return rooted;
    }

    /**
     * A naturally generated tree normally has a continuous log network
     * reaching natural soil. Detect that anchor, rather than treating every
     * PERSISTENT=false leaf as unmovable. This also supports intentionally
     * created leaf platforms whose leaves have non-persistent states.
     *
     * Never load chunks. Uncertain / oversized trees fail closed.
     */
    private static boolean hasGroundedTreeLogs(ServerLevel level, BlockPos firstLog,
                                               Map<BlockPos, Boolean> rootedLogs) {
        Boolean known = rootedLogs.get(firstLog);
        if (known != null) return known;

        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        Set<BlockPos> visited = new HashSet<>();
        queue.add(firstLog.immutable());
        visited.add(firstLog.immutable());
        boolean grounded = false;
        while (!queue.isEmpty()) {
            BlockPos pos = queue.removeFirst();
            if (visited.size() > MAX_CONNECTED_LOGS
                    || level.isOutsideBuildHeight(pos) || !level.hasChunkAt(pos)) {
                grounded = true;
                break;
            }
            BlockPos below = pos.below();
            if (naturalAt(level, below)) {
                grounded = true;
                break;
            }
            for (Direction direction : Direction.values()) {
                BlockPos neighbor = pos.relative(direction);
                if (level.isOutsideBuildHeight(neighbor) || !level.hasChunkAt(neighbor)) {
                    grounded = true;
                    break;
                }
                if (level.getBlockState(neighbor).is(BlockTags.LOGS)
                        && visited.add(neighbor.immutable())) {
                    queue.addLast(neighbor.immutable());
                }
            }
            if (grounded) break;
        }
        for (BlockPos pos : visited) rootedLogs.put(pos, grounded);
        return grounded;
    }

    /**
     * Player-placed PERSISTENT leaves are always portable. For non-persistent
     * leaves, allow an isolated connected leaf island, but not the crown of a
     * naturally rooted tree. An island touching a grounded log network is
     * deliberately excluded, even when the player tries to pick it up.
     */
    private static boolean isPortableLeaves(ServerLevel level, BlockPos start,
                                            Map<BlockPos, Boolean> portableLeaves,
                                            Map<BlockPos, Boolean> rootedLogs) {
        if (level.isOutsideBuildHeight(start) || !level.hasChunkAt(start)) return false;
        BlockState first = level.getBlockState(start);
        if (!(first.getBlock() instanceof LeavesBlock)) return false;
        if (first.getValue(LeavesBlock.PERSISTENT)) return true;

        Boolean known = portableLeaves.get(start);
        if (known != null) return known;

        Set<BlockPos> component = new HashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        component.add(start.immutable());
        queue.add(start.immutable());
        boolean rooted = false;
        while (!queue.isEmpty()) {
            BlockPos pos = queue.removeFirst();
            if (component.size() > MAX_ISOLATED_LEAVES) {
                rooted = true;
                break;
            }
            for (Direction direction : Direction.values()) {
                BlockPos neighbor = pos.relative(direction);
                if (level.isOutsideBuildHeight(neighbor) || !level.hasChunkAt(neighbor)) {
                    rooted = true;
                    break;
                }
                BlockState next = level.getBlockState(neighbor);
                if (next.getBlock() instanceof LeavesBlock
                        && !next.getValue(LeavesBlock.PERSISTENT)) {
                    if (component.add(neighbor.immutable())) {
                        queue.addLast(neighbor.immutable());
                    }
                } else if (next.is(BlockTags.LOGS)
                        && hasGroundedTreeLogs(level, neighbor, rootedLogs)) {
                    rooted = true;
                    break;
                }
            }
            if (rooted) break;
        }
        boolean portable = !rooted;
        for (BlockPos pos : component) portableLeaves.put(pos, portable);
        return portable;
    }

    /**
     * A non-waterlogged vanilla sign blocks a fluid cell even though its
     * collision voxel is empty.  This is intentionally narrow: it does not
     * make arbitrary decorations, air, flowing fluids, or open sides count
     * as basin walls.
     */
    private static boolean isDrySignWaterBarrier(BlockState state) {
        return state.getFluidState().isEmpty()
                && (state.getBlock() instanceof SignBlock
                    || state.getBlock() instanceof WallHangingSignBlock
                    || state.getBlock() instanceof CeilingHangingSignBlock);
    }

    /** A source-water cell can be water itself or a WATERLOGGED block.
     * Treating waterlogged blocks as connected source cells prevents a small
     * stair/slab/sign inside a portable pool from being misread as an open hole.
     * All cells of the connected wet region still have to fit the same strict
     * enclosure and size limits. Unknown fluids are never accepted.
     */
    private static boolean containsWater(BlockState state) {
        return state.is(Blocks.WATER)
                || (state.hasProperty(BlockStateProperties.WATERLOGGED)
                    && state.getValue(BlockStateProperties.WATERLOGGED));
    }

    private static boolean isSourceWaterCell(ServerLevel level, BlockPos pos, BlockState state) {
        return containsWater(state)
                && level.getFluidState(pos).is(FluidTags.WATER)
                && level.getFluidState(pos).isSource();
    }

    /**
     * Detect a bounded source-water volume, including waterlogged source cells,
     * not a river, ocean or waterfall. Every connected wet cell must have a
     * solid structural floor and solid sides. The top may be open. Fluid flow
     * is NOT simulated while the house is in flight.
     *
     * Only probe already loaded chunks. A pool larger than the budget is not
     * transported (and cannot cause a massive accidental capture).
     */
    private static boolean containedSourceWater(ServerLevel level, BlockPos start,
                                                Map<BlockPos, Boolean> waterCache,
                                                Map<BlockPos, Boolean> terrainCache, Map<BlockPos, Boolean> isolatedEndIslandCache) {
        Boolean cached = waterCache.get(start);
        if (cached != null) return cached;
        if (!level.hasChunkAt(start)
                || !isSourceWaterCell(level, start, level.getBlockState(start))) {
            waterCache.put(start.immutable(), false);
            return false;
        }

        ArrayDeque<BlockPos> pending = new ArrayDeque<>();
        Set<BlockPos> volume = new HashSet<>();
        pending.add(start.immutable());
        volume.add(start.immutable());
        boolean enclosed = true;
        while (!pending.isEmpty() && enclosed) {
            BlockPos cell = pending.removeFirst();
            if (volume.size() > MAX_ENCLOSED_WATER) {
                enclosed = false;
                break;
            }
            for (Direction face : Direction.values()) {
                BlockPos side = cell.relative(face);
                if (level.isOutsideBuildHeight(side) || !level.hasChunkAt(side)) {
                    enclosed = false;
                    break;
                }
                BlockState boundary = level.getBlockState(side);
                // Source water in a waterlogged slab/stair/sign is part of the
                // same volume: the block's own WATERLOGGED state will be saved
                // and restored when captured. It is NOT a dry solid wall.
                if (containsWater(boundary)) {
                    if (!isSourceWaterCell(level, side, boundary)) {
                        enclosed = false;
                        break;
                    }
                    if (volume.add(side.immutable())) pending.add(side.immutable());
                    continue;
                }
                if (face == Direction.UP) continue; // A pool may be open above.
                // A basin wall must not be part of immovable natural terrain.
                // This prevents carrying a house-side fragment of a lake.
                if (boundary.isAir() || !boundary.getFluidState().isEmpty()
                        || rootedTerrain(level, side, terrainCache, isolatedEndIslandCache)) {
                    enclosed = false;
                    break;
                }
                VoxelShape shape = boundary.getCollisionShape(level, side);
                if (Shapes.getFaceShape(shape, face.getOpposite()).isEmpty()
                        && !isDrySignWaterBarrier(boundary)) {
                    enclosed = false;
                    break;
                }
            }
        }
        for (BlockPos cell : volume) waterCache.put(cell, enclosed);
        return enclosed;
    }

    /** Diagnose why a water cell was not accepted as portable cargo.
     * This is called only after an actual movement obstruction, never each tick.
     * It intentionally uses the SAME enclosure rules as containedSourceWater().
     * Unbounded/flowing water remains a hard obstacle: it is not safe to silently
     * delete or overwrite liquid in a saved world during flight. */
    public static String describeUncapturedWater(ServerLevel level, BlockPos start) {
        if (!level.hasChunkAt(start)) return "chunk not loaded";
        if (!level.getBlockState(start).is(Blocks.WATER)) return "not a water block";
        if (!level.getFluidState(start).isSource()) return "flowing water (not a source block)";

        ArrayDeque<BlockPos> pending = new ArrayDeque<>();
        Set<BlockPos> visited = new HashSet<>();
        Map<BlockPos, Boolean> groundedTerrain = new HashMap<>();
        Map<BlockPos, Boolean> isolatedEndIslandCache = new HashMap<>();
        pending.addLast(start.immutable());
        visited.add(start.immutable());
        while (!pending.isEmpty()) {
            if (visited.size() > MAX_ENCLOSED_WATER)
                return "connected source volume exceeds " + MAX_ENCLOSED_WATER + " blocks";
            BlockPos current = pending.removeFirst();
            for (Direction face : Direction.values()) {
                BlockPos side = current.relative(face);
                if (level.isOutsideBuildHeight(side))
                    return "water reaches build-height boundary at " + side;
                if (!level.hasChunkAt(side))
                    return "water reaches an unloaded chunk at " + side;
                BlockState neighbor = level.getBlockState(side);
                if (containsWater(neighbor)) {
                    if (!isSourceWaterCell(level, side, neighbor))
                        return "non-source or non-water fluid at " + side
                                + " (" + neighbor.getBlock() + ")";
                    if (visited.add(side.immutable())) pending.addLast(side.immutable());
                    continue;
                }
                if (face == Direction.UP) continue;
                if (neighbor.isAir()) return "open basin side/bottom at " + side;
                if (!neighbor.getFluidState().isEmpty())
                    return "other fluid boundary at " + side + " (" + neighbor.getBlock() + ")";
                if (rootedTerrain(level, side, groundedTerrain, isolatedEndIslandCache))
                    return "boundary connects to rooted natural terrain at " + side;
                VoxelShape shape = neighbor.getCollisionShape(level, side);
                if (Shapes.getFaceShape(shape, face.getOpposite()).isEmpty()
                        && !isDrySignWaterBarrier(neighbor))
                    return "non-solid basin boundary at " + side + " (" + neighbor.getBlock() + ")";
            }
        }
        return "bounded source water was not selected by structural connections; inspect surrounding supports";
    }

    private static boolean facesDifferentDirection(BlockState state, Direction movement) {
        return state.getBlock() instanceof ShiftcoreBlock
                && state.getValue(ShiftcoreBlock.FACING) != movement;
    }

    /**
     * Potato snapshot cpc.b(state, face): slime/honey, front of a sticky piston,
     * and the front of a Floatater form special connections even without ordinary
     * face-shape contact. If a different-facing Floatater is involved, only
     * these deliberate sticky connections (or forward pushing) can link it.
     */
    private static boolean hasSpecialConnection(BlockState state, Direction face) {
        if (state.is(Blocks.SLIME_BLOCK) || state.is(Blocks.HONEY_BLOCK)) {
            return true;
        }
        if (state.is(Blocks.STICKY_PISTON)
                && state.getValue(PistonBaseBlock.FACING) == face) {
            return true;
        }
        return state.getBlock() instanceof ShiftcoreBlock
                && state.getValue(ShiftcoreBlock.FACING) == face;
    }

    /**
     * Vanilla lever and button collision shapes do not reliably touch the
     * support block's full face. Attachment is a blockstate relationship,
     * independent of the rendered/collision geometry.
     */
    /** Bed / door pairs are single logical structures even where collision faces do not meet. */
    private static BlockPos partnerOf(BlockState state, BlockPos pos) {
        if (state.getBlock() instanceof DoorBlock) {
            return state.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER
                    ? pos.above() : pos.below();
        }
        if (ShiftcoreBlock.isMovableDoublePlant(state)) {
            return state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.LOWER
                    ? pos.above() : pos.below();
        }
        if (state.getBlock() instanceof BedBlock) {
            Direction facing = state.getValue(BedBlock.FACING);
            return pos.relative(state.getValue(BedBlock.PART) == BedPart.FOOT
                    ? facing : facing.getOpposite());
        }
        return null;
    }

    private static boolean validPartner(BlockState source, BlockState partner) {
        if (source.getBlock() != partner.getBlock()) return false;
        if (source.getBlock() instanceof DoorBlock) {
            return source.getValue(DoorBlock.HALF) != partner.getValue(DoorBlock.HALF);
        }
        if (ShiftcoreBlock.isMovableDoublePlant(source)) {
            return source.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF)
                    != partner.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF);
        }
        if (source.getBlock() instanceof BedBlock) {
            return source.getValue(BedBlock.PART) != partner.getValue(BedBlock.PART)
                    && source.getValue(BedBlock.FACING) == partner.getValue(BedBlock.FACING);
        }
        return true;
    }

    private static boolean attachedTo(BlockState mounted, BlockPos mountedPos,
                                      BlockState support, BlockPos supportPos) {
        // A doorway must travel with both halves and the lower half's floor.
        // Both parts of a bed must be carried together, even if one part is
        // reached through a thin collision voxel.
        if (ShiftcoreBlock.isMovableDoublePlant(mounted)) {
            return supportPos.equals(partnerOf(mounted, mountedPos))
                    || (mounted.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.LOWER
                        && mountedPos.below().equals(supportPos));
        }
        if (mounted.getBlock() instanceof DoorBlock) {
            return supportPos.equals(partnerOf(mounted, mountedPos))
                    || (mounted.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER
                        && mountedPos.below().equals(supportPos));
        }
        if (mounted.getBlock() instanceof BedBlock) {
            return supportPos.equals(partnerOf(mounted, mountedPos))
                    || mountedPos.below().equals(supportPos);
        }
        // Fence gates and ladders are often disconnected by their tiny shapes.
        // Stairs have a supporting floor even if the top voxel is partial.
        if (mounted.getBlock() instanceof FenceGateBlock
                || mounted.getBlock() instanceof StairBlock) {
            return mountedPos.below().equals(supportPos);
        }
        if (mounted.getBlock() instanceof LadderBlock) {
            return mountedPos.relative(mounted.getValue(LadderBlock.FACING).getOpposite())
                    .equals(supportPos);
        }
        // The daylight detector's shallow profile is fixed to the floor.
        if (mounted.is(Blocks.DAYLIGHT_DETECTOR)) {
            return mountedPos.below().equals(supportPos);
        }
        // Rails have thin collision shapes and need to travel with their
        // floor support, including sloped/powered/detector/activator variants.
        if (mounted.is(Blocks.RAIL) || mounted.is(Blocks.POWERED_RAIL)
                || mounted.is(Blocks.DETECTOR_RAIL) || mounted.is(Blocks.ACTIVATOR_RAIL)
                || (FloataterModdedBlockSupport.isModded(mounted)
                    && FloataterModdedBlockSupport.permitsReaction(mounted)
                    && mounted.getBlock() instanceof net.minecraft.world.level.block.BaseRailBlock)) {
            return mountedPos.below().equals(supportPos);
        }
        // Tripwire hooks mount on the block BEHIND their facing direction.
        if (mounted.is(Blocks.TRIPWIRE_HOOK)) {
            return mountedPos.relative(mounted.getValue(BlockStateProperties.HORIZONTAL_FACING)
                    .getOpposite()).equals(supportPos);
        }
        // A tripwire line may hang in midair between hooks. It is attached to
        // floor support or to a real neighboring wire/hook, not arbitrary
        // lateral terrain (which could accidentally expand the capture).
        if (mounted.is(Blocks.TRIPWIRE)) {
            if (mountedPos.below().equals(supportPos)) return true;
            if (!(support.is(Blocks.TRIPWIRE) || support.is(Blocks.TRIPWIRE_HOOK))) return false;
            if (mountedPos.getY() != supportPos.getY()) return false;
            return Math.abs(mountedPos.getX() - supportPos.getX())
                    + Math.abs(mountedPos.getZ() - supportPos.getZ()) == 1;
        }
        // Signs use a narrow or empty collision shape. Connect them to their
        // actual attachment block, rather than relying on touching voxels.
        if (mounted.getBlock() instanceof WallSignBlock) {
            return mountedPos.relative(mounted.getValue(WallSignBlock.FACING).getOpposite())
                    .equals(supportPos);
        }
        if (mounted.getBlock() instanceof WallHangingSignBlock) {
            Direction face = mounted.getValue(WallHangingSignBlock.FACING);
            // A wall hanging sign can hang from a sturdy left or right side.
            return mountedPos.relative(face.getClockWise()).equals(supportPos)
                    || mountedPos.relative(face.getCounterClockWise()).equals(supportPos);
        }
        if (mounted.getBlock() instanceof CeilingHangingSignBlock) {
            return mountedPos.above().equals(supportPos);
        }
        if (mounted.getBlock() instanceof SignBlock) {
            return mountedPos.below().equals(supportPos);
        }
        if (mounted.getBlock() instanceof GrindstoneBlock) {
            net.minecraft.world.level.block.state.properties.AttachFace mount =
                    mounted.getValue(BlockStateProperties.ATTACH_FACE);
            Direction supportDirection = switch (mount) {
                case FLOOR -> Direction.DOWN;
                case CEILING -> Direction.UP;
                case WALL -> mounted.getValue(BlockStateProperties.HORIZONTAL_FACING).getOpposite();
            };
            return mountedPos.relative(supportDirection).equals(supportPos);
        }
        if (mounted.getBlock() instanceof BellBlock) {
            net.minecraft.world.level.block.state.properties.BellAttachType type =
                    mounted.getValue(BellBlock.ATTACHMENT);
            if (type == net.minecraft.world.level.block.state.properties.BellAttachType.FLOOR)
                return mountedPos.below().equals(supportPos);
            if (type == net.minecraft.world.level.block.state.properties.BellAttachType.CEILING)
                return mountedPos.above().equals(supportPos);
            Direction horizontal = mounted.getValue(BellBlock.FACING);
            return mountedPos.relative(horizontal.getClockWise()).equals(supportPos)
                    || mountedPos.relative(horizontal.getCounterClockWise()).equals(supportPos);
        }
        // Multiface decorations attach to each enabled face independently.
        // Never treat an arbitrary adjacent solid block as support: that would
        // turn moss/lichen on a wall into a giant sideways capture bridge.
        if (mounted.is(Blocks.GLOW_LICHEN) || mounted.is(Blocks.SCULK_VEIN)) {
            for (Direction side : Direction.values()) {
                if (mountedPos.relative(side).equals(supportPos)) {
                    net.minecraft.world.level.block.state.properties.BooleanProperty property =
                            switch (side) {
                                case NORTH -> BlockStateProperties.NORTH;
                                case SOUTH -> BlockStateProperties.SOUTH;
                                case EAST -> BlockStateProperties.EAST;
                                case WEST -> BlockStateProperties.WEST;
                                case UP -> BlockStateProperties.UP;
                                case DOWN -> BlockStateProperties.DOWN;
                            };
                    return mounted.hasProperty(property) && mounted.getValue(property);
                }
            }
            return false;
        }
        // Wall banners, coral fans and wall-attached amethyst grow outward
        // from a single face of the captured wall.
        String name = BuiltInRegistries.BLOCK.getKey(mounted.getBlock()).toString();
        if (name.startsWith("minecraft:")
                && (name.endsWith("_wall_banner") || name.endsWith("_coral_wall_fan"))) {
            return mountedPos.relative(mounted.getValue(BlockStateProperties.HORIZONTAL_FACING)
                    .getOpposite()).equals(supportPos);
        }
        if (mounted.is(Blocks.SMALL_AMETHYST_BUD) || mounted.is(Blocks.MEDIUM_AMETHYST_BUD)
                || mounted.is(Blocks.LARGE_AMETHYST_BUD) || mounted.is(Blocks.AMETHYST_CLUSTER)) {
            return mountedPos.relative(mounted.getValue(BlockStateProperties.FACING)
                    .getOpposite()).equals(supportPos);
        }
        // Hanging vine tips and stems grow downward from an upper support.
        // Twisting vine tips and stems grow upward from a lower support.
        if (mounted.is(Blocks.WEEPING_VINES) || mounted.is(Blocks.WEEPING_VINES_PLANT)
                || mounted.is(Blocks.HANGING_ROOTS)) {
            return mountedPos.above().equals(supportPos);
        }
        if (mounted.is(Blocks.TWISTING_VINES) || mounted.is(Blocks.TWISTING_VINES_PLANT)) {
            return mountedPos.below().equals(supportPos);
        }
        // Ordinary vines cling to their enabled wall faces (and possibly the top).
        if (mounted.is(Blocks.VINE)) {
            for (Direction side : Direction.values()) {
                if (!mountedPos.relative(side).equals(supportPos)) continue;
                net.minecraft.world.level.block.state.properties.BooleanProperty property = switch (side) {
                    case NORTH -> BlockStateProperties.NORTH;
                    case SOUTH -> BlockStateProperties.SOUTH;
                    case EAST -> BlockStateProperties.EAST;
                    case WEST -> BlockStateProperties.WEST;
                    case UP -> BlockStateProperties.UP;
                    case DOWN -> null;
                };
                return property != null && mounted.hasProperty(property) && mounted.getValue(property);
            }
            return false;
        }
        // Conduits have a tiny collision shape and normally lack full-block
        // face contact. Link them to an adjacent structural frame/support.
        if (mounted.is(Blocks.CONDUIT)) {
            for (Direction side : Direction.values()) {
                if (mountedPos.relative(side).equals(supportPos)) return true;
            }
        }
        // Scaffolding has partial collision faces; vertical towers and
        // horizontal construction should remain a single connected cargo.
        if (mounted.is(Blocks.SCAFFOLDING)) {
            for (Direction side : Direction.values()) {
                if (mountedPos.relative(side).equals(supportPos)) return true;
            }
        }
        if (mounted.is(Blocks.POINTED_DRIPSTONE)) {
            Direction growth = mounted.getValue(PointedDripstoneBlock.TIP_DIRECTION);
            return mountedPos.relative(growth.getOpposite()).equals(supportPos);
        }
        if (mounted.is(Blocks.BIG_DRIPLEAF) || mounted.is(Blocks.BIG_DRIPLEAF_STEM)) {
            return mountedPos.below().equals(supportPos);
        }
        if (mounted.is(Blocks.CHORUS_PLANT)) {
            if (mountedPos.below().equals(supportPos)) return true;
            // Only the connected branch faces (as recorded in the BlockState)
            // are structural links. A disabled side is not a support.
            for (Direction side : Direction.Plane.HORIZONTAL) {
                if (!mountedPos.relative(side).equals(supportPos)) continue;
                net.minecraft.world.level.block.state.properties.BooleanProperty property =
                        switch (side) {
                            case NORTH -> BlockStateProperties.NORTH;
                            case SOUTH -> BlockStateProperties.SOUTH;
                            case EAST -> BlockStateProperties.EAST;
                            case WEST -> BlockStateProperties.WEST;
                            default -> throw new IllegalStateException("Not horizontal");
                        };
                return mounted.hasProperty(property) && mounted.getValue(property);
            }
            return false;
        }
        if (mounted.is(Blocks.CHORUS_FLOWER)) return mountedPos.below().equals(supportPos);
        if (mounted.is(Blocks.MANGROVE_PROPAGULE)
                && mounted.hasProperty(BlockStateProperties.HANGING)
                && mounted.getValue(BlockStateProperties.HANGING)) {
            return mountedPos.above().equals(supportPos);
        }
        // Unlike floor plants, spore blossoms hang from a ceiling block.
        if (mounted.is(Blocks.SPORE_BLOSSOM)) {
            return mountedPos.above().equals(supportPos);
        }
        // Lily pads belong to the source-water cell underneath them; do not
        // attach them sideways to unrelated structures or open oceans.
        if (mounted.is(Blocks.LILY_PAD)) {
            return mountedPos.below().equals(supportPos)
                    && (support.is(Blocks.WATER) || support.is(Blocks.FROSTED_ICE));
        }
        // Fragile floor decorations with empty or partial collision boxes.
        // The exact whitelist also includes all candle colours, coral
        // variants, saplings and custom-pattern banners.
        if (ShiftcoreBlock.isMovablePlantOrDecoration(mounted)) {
            return mountedPos.below().equals(supportPos);
        }
        // Pressure plates occupy a thin cell above their support. Their
        // empty collision face must not leave them behind during capture.
        if (mounted.getBlock() instanceof BasePressurePlateBlock) {
            return mountedPos.below().equals(supportPos);
        }
        // Redstone components are attached by a support rule, not by their
        // tiny (often empty) collision voxel. They must be carried with the
        // block that supports them.
        if (mounted.is(Blocks.REDSTONE_WIRE) || mounted.is(Blocks.REDSTONE_TORCH)
                || mounted.is(Blocks.TORCH) || mounted.is(Blocks.REPEATER)
                || mounted.is(Blocks.COMPARATOR)) {
            return mountedPos.below().equals(supportPos);
        }
        if (mounted.is(Blocks.REDSTONE_WALL_TORCH) || mounted.is(Blocks.WALL_TORCH)) {
            return mountedPos.relative(
                    mounted.getValue(BlockStateProperties.HORIZONTAL_FACING).getOpposite())
                    .equals(supportPos);
        }
        // Hanging / standing lanterns and small decorations attach to their support,
        // even though their collision shape does not meet a full block face.
        if (mounted.is(Blocks.LANTERN) || mounted.is(Blocks.SOUL_LANTERN)) {
            Direction supportDirection = mounted.getValue(BlockStateProperties.HANGING)
                    ? Direction.UP : Direction.DOWN;
            return mountedPos.relative(supportDirection).equals(supportPos);
        }
        if (mounted.is(Blocks.ENCHANTING_TABLE)
                || mounted.getBlock() instanceof FlowerPotBlock || mounted.is(Blocks.CANDLE)
                || mounted.is(Blocks.END_ROD) || mounted.is(Blocks.CHISELED_BOOKSHELF)) {
            return mountedPos.below().equals(supportPos);
        }
        if (mounted.is(Blocks.SKELETON_SKULL) || mounted.is(Blocks.WITHER_SKELETON_SKULL)
                || mounted.is(Blocks.ZOMBIE_HEAD) || mounted.is(Blocks.CREEPER_HEAD)
                || mounted.is(Blocks.DRAGON_HEAD) || mounted.is(Blocks.PLAYER_HEAD)
                || mounted.is(Blocks.PIGLIN_HEAD)) {
            return mountedPos.below().equals(supportPos);
        }
        if (!(mounted.getBlock() instanceof LeverBlock)
                && !(mounted.getBlock() instanceof ButtonBlock)) {
            return false;
        }
        AttachFace attachment = mounted.getValue(BlockStateProperties.ATTACH_FACE);
        Direction towardsSupport = switch (attachment) {
            case FLOOR -> Direction.DOWN;
            case CEILING -> Direction.UP;
            case WALL -> mounted.getValue(BlockStateProperties.HORIZONTAL_FACING).getOpposite();
        };
        return mountedPos.relative(towardsSupport).equals(supportPos);
    }

    /** Only called when capture exceeds its block budget. No per-tick logging. */
    private static void logOversizedCapture(Map<BlockPos, BlockState> selected,
                                            int minX, int minY, int minZ,
                                            int maxX, int maxY, int maxZ,
                                            int terrainSkipped) {
        Map<String, Integer> counts = new HashMap<>();
        int natural = 0;
        int bedrock = 0;
        for (BlockState state : selected.values()) {
            counts.merge(BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString(), 1, Integer::sum);
            if (isNaturalTerrain(state)) natural++;
            if (state.is(Blocks.BEDROCK)) bedrock++;
        }
        List<Map.Entry<String, Integer>> ranked = new ArrayList<>(counts.entrySet());
        ranked.sort(Map.Entry.<String, Integer>comparingByValue().reversed());
        NeeblocksMod.LOGGER.warn(
                "Floatater capture diagnostics: selected={}, bounds=({}, {}, {})..({}, {}, {}), "
                + "naturalTerrain={}, bedrock={}, rootedConnectionsSkipped={}, topBlocks={}",
                selected.size(), minX, minY, minZ, maxX, maxY, maxZ,
                natural, bedrock, terrainSkipped, ranked.subList(0, Math.min(8, ranked.size())));
    }

    /**
     * @return snapshot of connected blocks; null for an invalid/oversized/unloaded structure.
     */
    public static Capture scan(ServerLevel level, BlockPos origin, Direction movement) {
        if (com.maksimys.neeblocks.compat.SableShiftcoreSupport.isPlot(level, origin)
                || level.isOutsideBuildHeight(origin) || !level.hasChunkAt(origin)) {
            return null;
        }

        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        Set<BlockPos> seen = new LinkedHashSet<>();
        Map<BlockPos, BlockState> selected = new LinkedHashMap<>();
        Map<BlockPos, Boolean> groundedTerrain = new HashMap<>();
        Map<BlockPos, Boolean> isolatedEndIslandCache = new HashMap<>();
        Map<BlockPos, Boolean> enclosedWater = new HashMap<>();
        Map<BlockPos, Boolean> portableLeaves = new HashMap<>();
        Map<BlockPos, Boolean> rootedLogs = new HashMap<>();
        Map<BlockPos, BlockPos> captureParents = new HashMap<>();
        Map<BlockPos, String> captureLinks = new HashMap<>();
        FloataterGlueSupport.Scan glueScan = new FloataterGlueSupport.Scan(level);
        int terrainConnectionsSkipped = 0;

        BlockPos root = origin.immutable();
        if (level.getBlockState(root).is(Blocks.BEDROCK)
                || ShiftcoreBlock.isHardStopBlock(level.getBlockState(root))) {
            NeeblocksMod.LOGGER.warn("Floatater refused: bedrock cannot be captured at {}", root);
            return null;
        }
        queue.add(root);
        seen.add(root);

        int minX = root.getX(), maxX = root.getX();
        int minY = root.getY(), maxY = root.getY();
        int minZ = root.getZ(), maxZ = root.getZ();
        int poweredFloataters = 0;

        while (!queue.isEmpty()) {
            BlockPos pos = queue.removeFirst();
            if (selected.containsKey(pos)) continue;
            if (level.isOutsideBuildHeight(pos) || !level.hasChunkAt(pos)
                    || !level.getWorldBorder().isWithinBounds(pos)) {
                NeeblocksMod.LOGGER.warn("Floatater refused: structure reaches unloaded/out-of-world position {}", pos);
                return null;
            }

            BlockState state = level.getBlockState(pos);
            if (state.isAir() || state.is(Blocks.BEDROCK)
                    || ShiftcoreBlock.isHardStopBlock(state)) {
                continue;
            }
            // Never take an orphaned door/bed half or an occupied bed.
            if (state.getBlock() instanceof BedBlock && state.getValue(BedBlock.OCCUPIED)) {
                NeeblocksMod.LOGGER.warn("Floatater refused: occupied bed at {}", pos);
                return null;
            }
            BlockPos pair = partnerOf(state, pos);
            if (pair != null) {
                if (!level.hasChunkAt(pair) || level.isOutsideBuildHeight(pair)
                        || !validPartner(state, level.getBlockState(pair))) {
                    NeeblocksMod.LOGGER.warn("Floatater refused: incomplete door/bed/plant at {} (partner {})", pos, pair);
                    return null;
                }
                if (seen.add(pair.immutable())) {
                    captureParents.put(pair.immutable(), pos.immutable());
                    captureLinks.put(pair.immutable(), "multiblock partner");
                    queue.addLast(pair.immutable());
                }
            }
            // Do not turn natural leaves into a bridge to an entire tree.
            if (state.getBlock() instanceof LeavesBlock && !glueScan.isExplicit(pos)
                    && !isPortableLeaves(level, pos, portableLeaves, rootedLogs)) {
                continue;
            }
            // Pure fluids are portable ONLY as enclosed source-water volumes.
            // Waterlogged blocks are ordinary blocks and keep their BlockState.
            if (state.is(Blocks.WATER)
                    && !containedSourceWater(level, pos, enclosedWater, groundedTerrain, isolatedEndIslandCache)) {
                continue;
            }
            if (!state.is(Blocks.WATER) && !state.getFluidState().isEmpty()
                    && state.getCollisionShape(level, pos).isEmpty()
                    && !state.hasProperty(BlockStateProperties.WATERLOGGED)) {
                continue;
            }

            selected.put(pos, state);
            if (selected.size() > MAX_CAPTURE_BLOCKS) {
                NeeblocksMod.LOGGER.warn("Floatater refused: structure exceeds {} blocks near {}", MAX_CAPTURE_BLOCKS, pos);
                logOversizedCapture(selected,
                        Math.min(minX, pos.getX()), Math.min(minY, pos.getY()), Math.min(minZ, pos.getZ()),
                        Math.max(maxX, pos.getX()), Math.max(maxY, pos.getY()), Math.max(maxZ, pos.getZ()),
                        terrainConnectionsSkipped);
                return null;
            }

            minX = Math.min(minX, pos.getX());
            minY = Math.min(minY, pos.getY());
            minZ = Math.min(minZ, pos.getZ());
            maxX = Math.max(maxX, pos.getX());
            maxY = Math.max(maxY, pos.getY());
            maxZ = Math.max(maxZ, pos.getZ());

            if (maxX - minX + 1 > MAX_SPAN || maxY - minY + 1 > MAX_SPAN
                    || maxZ - minZ + 1 > MAX_SPAN) {
                NeeblocksMod.LOGGER.warn("Floatater refused: structure spans more than {} blocks near {}", MAX_SPAN, pos);
                return null;
            }

            if (state.getBlock() instanceof ShiftcoreBlock
                    && state.getValue(ShiftcoreBlock.FACING) == movement
                    && state.getValue(ShiftcoreBlock.TRIGGERED)
                    && ShiftcoreBlock.canCompete(level, pos)) {
                poweredFloataters++;
            }

            if (!glueScan.expand(pos, seen, queue, captureParents, captureLinks)) return null;
            VoxelShape shape = state.getCollisionShape(level, pos);
            for (Direction face : Direction.values()) {
                BlockPos next = pos.relative(face).immutable();
                if (seen.contains(next)) {
                    continue;
                }
                // A block on Y = maxBuildHeight - 1 or Y = minBuildHeight
                // naturally touches empty space outside the build range.
                // There cannot be a neighboring block there to capture.
                // This is NOT permission to fly outside the build range:
                // ShiftcoreBlock.isSafeToMove / carrier movement still reject
                // invalid destination cells.
                if (level.isOutsideBuildHeight(next)) {
                    continue;
                }
                if (!level.hasChunkAt(next)
                        || !level.getWorldBorder().isWithinBounds(next)) {
                    // Do not force-load an unknown chunk or cross world borders.
                    NeeblocksMod.LOGGER.warn("Floatater refused: neighboring position {} is unloaded/out of world border", next);
                    return null;
                }

                BlockState neighbor = level.getBlockState(next);
                // Bedrock is an immovable boundary of the world. Scanning its
                // enormous connected sheet would consume the entire budget.
                if (neighbor.isAir() || neighbor.is(Blocks.BEDROCK)
                        || ShiftcoreBlock.isHardStopBlock(neighbor)
                        || neighbor.is(Blocks.REINFORCED_DEEPSLATE)) {
                    continue;
                }

                if (neighbor.getBlock() instanceof LeavesBlock
                        && !isPortableLeaves(level, next, portableLeaves, rootedLogs)) continue;
                // A leaf platform must not use foliage as a bridge into a
                // rooted tree trunk, even when those leaves are PERSISTENT.
                if (state.getBlock() instanceof LeavesBlock && neighbor.is(BlockTags.LOGS)
                        && hasGroundedTreeLogs(level, next, rootedLogs)) continue;
                VoxelShape neighborShape = neighbor.getCollisionShape(level, next);
                boolean waterIsBounded = isSourceWaterCell(level, next, neighbor)
                        && containedSourceWater(level, next, enclosedWater, groundedTerrain, isolatedEndIslandCache);
                // Unbounded water and other fluid-only cells are not absorbed.
                if (neighbor.is(Blocks.WATER) && !waterIsBounded) continue;
                if (!neighbor.is(Blocks.WATER) && !neighbor.getFluidState().isEmpty()
                        && neighborShape.isEmpty()
                        && !neighbor.hasProperty(BlockStateProperties.WATERLOGGED)) continue;
                boolean touches = !shape.isEmpty() && !neighborShape.isEmpty()
                        && Shapes.joinIsNotEmpty(
                              Shapes.getFaceShape(shape, face),
                              Shapes.getFaceShape(neighborShape, face.getOpposite()),
                              BooleanOp.AND);

                // Fence gates connect horizontally to fences/walls even when
                // their open collision shape contains no touching side face.
                boolean gateJoinedToFence = face.getAxis().isHorizontal()
                        && ((state.getBlock() instanceof FenceGateBlock
                             && (neighbor.getBlock() instanceof FenceBlock || neighbor.getBlock() instanceof WallBlock))
                            || (neighbor.getBlock() instanceof FenceGateBlock
                             && (state.getBlock() instanceof FenceBlock || state.getBlock() instanceof WallBlock)));
                boolean special = hasSpecialConnection(state, face)
                        || hasSpecialConnection(neighbor, face.getOpposite());
                boolean mismatchedEngine = facesDifferentDirection(state, movement)
                        || facesDifferentDirection(neighbor, movement);

                // The source jar checks special adhesion BEFORE its regular
                // shape test and before excluding different-facing Floataters.
                boolean mountedControl = attachedTo(neighbor, next, state, pos)
                        || attachedTo(state, pos, neighbor, next);
                // Move every portal cell together with the obsidian frame.
                // Nether portal shapes are empty, so normal adjacency misses them.
                boolean portalConnection =
                        (state.is(Blocks.NETHER_PORTAL)
                                && (neighbor.is(Blocks.NETHER_PORTAL) || neighbor.is(Blocks.OBSIDIAN)))
                        || (neighbor.is(Blocks.NETHER_PORTAL)
                                && state.is(Blocks.OBSIDIAN));
                boolean fluidConnection = waterIsBounded
                        || (isSourceWaterCell(level, pos, state)
                            && containedSourceWater(level, pos, enclosedWater, groundedTerrain, isolatedEndIslandCache));
                boolean leafConnection = isPortableLeaves(level, pos, portableLeaves, rootedLogs)
                        || isPortableLeaves(level, next, portableLeaves, rootedLogs);
                boolean attached = portalConnection || mountedControl || gateJoinedToFence
                        || special || fluidConnection || leafConnection
                        || (touches && !mismatchedEngine);
                boolean pushedForward = face == movement;

                // Never grow a flying house into a thick natural terrain mass.
                // This must come after we read neighbor state and BEFORE marking
                // the position as seen, including the pushing-forward exception.
                // A forward natural-ground obstacle stays in the world; the
                // normal movement obstruction check will safely refuse takeoff.
                if ((attached || pushedForward)
                        && rootedTerrain(level, next, groundedTerrain, isolatedEndIslandCache)) {
                    terrainConnectionsSkipped++;
                    continue;
                }

                if (attached || pushedForward) {
                    String link;
                    if (portalConnection) link = "portal";
                    else if (mountedControl) link = "mounted/support";
                    else if (gateJoinedToFence) link = "fence gate";
                    else if (special) link = "sticky/engine";
                    else if (fluidConnection) link = "enclosed water";
                    else if (leafConnection) link = "foliage";
                    else if (touches && !mismatchedEngine) link = "collision face";
                    else link = "FORWARD ONLY (no attachment)";
                    captureParents.put(next, pos.immutable());
                    captureLinks.put(next, link);
                    seen.add(next);
                    queue.addLast(next);
                }
            }
        }

        if (!selected.containsKey(root)) {
            return null;
        }
        return new Capture(Collections.unmodifiableMap(selected),
                new BlockPos(minX, minY, minZ),
                new BlockPos(maxX, maxY, maxZ),
                poweredFloataters,
                root,
                Collections.unmodifiableMap(captureParents),
                Collections.unmodifiableMap(captureLinks));
    }
}

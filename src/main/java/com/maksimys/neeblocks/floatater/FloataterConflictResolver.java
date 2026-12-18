package com.maksimys.neeblocks.floatater;

import com.maksimys.neeblocks.block.ShiftcoreBlock;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Stage 10 policy; NOT the original 24w14potato arbitration.
 *
 * Two differently directed engines that try to move overlapping cells
 * in the same server tick are ordered by their block position (X,Y,Z).
 * The lower position has priority. No vector addition or subtraction.
 * Failed/losing launches require a new redstone rising edge to retry.
 *
 * One-tick claims prevent two launches from removing the same blocks
 * when vanilla calls scheduled ticks in different orders.
 */
public final class FloataterConflictResolver {
    private static final Comparator<BlockPos> PRIORITY =
            Comparator.comparingInt((BlockPos pos) -> pos.getX())
                    .thenComparingInt(pos -> pos.getY())
                    .thenComparingInt(pos -> pos.getZ());

    private record Reservation(BlockPos root, Set<BlockPos> cells) {}

    private static final class TickClaims {
        long gameTime = Long.MIN_VALUE;
        final Map<BlockPos, Reservation> entries = new HashMap<>();
    }

    private static final Map<ServerLevel, TickClaims> CLAIMS = new WeakHashMap<>();

    private FloataterConflictResolver() {}

    /** Return null when accepted, otherwise an informative refusal. Server thread only. */
    public static String tryReserve(ServerLevel level, BlockPos root, Direction direction,
                                    FloataterStructure.Capture current) {
        Set<BlockPos> swept = sweep(current.blocks().keySet(), direction);

        // Existing moving entities occupy air blocks in the real world.
        // Prevent another newly launched carrier from intersecting them.
        if (isMovingCarrierInCells(level, null, swept)) {
            return "Floatater: конфликт с уже движущейся конструкцией";
        }

        // Compare candidates without modifying the world. A candidate is a
        // different-facing powered Floatater in/next to our starting or next cells.
        // Only overlapping current/one-step destinations constitute a conflict.
        Set<BlockPos> inspectedRoots = new HashSet<>();
        for (BlockPos pos : swept) {
            for (Direction face : Direction.values()) {
                BlockPos otherPos = pos.relative(face);
                if (otherPos.equals(root) || !inspectedRoots.add(otherPos)
                        || !level.hasChunkAt(otherPos)) continue;

                BlockState state = level.getBlockState(otherPos);
                if (!(state.getBlock() instanceof ShiftcoreBlock)
                        || !state.getValue(ShiftcoreBlock.TRIGGERED)
                        || !ShiftcoreBlock.canCompete(level, otherPos)) continue;

                Direction otherDirection = state.getValue(ShiftcoreBlock.FACING);
                if (otherDirection == direction || PRIORITY.compare(root, otherPos) <= 0) continue;

                FloataterStructure.Capture other = FloataterStructure.scan(
                        level, otherPos, otherDirection);
                if (other == null || other.count() > FloataterStructure.MAX_CAPTURE_BLOCKS || other.poweredFloataters() == 0) {
                    continue;
                }

                Set<BlockPos> otherSwept = sweep(other.blocks().keySet(), otherDirection);
                if (!overlap(swept, otherSwept)) continue;

                // A motor that cannot move in its own direction must not veto
                // a valid launch (e.g. an island with a blocked reverse engine).
                if (ShiftcoreBlock.isSafeToMove(level, other, otherDirection)) {
                    // The winner may have been latched TRIGGERED in an earlier
                    // scheduled tick. Give it a real scheduled launch instead
                    // of letting a phantom reservation veto the island forever.
                    level.scheduleTick(otherPos, state.getBlock(), 1);
                    return "Floatater: конфликт направлений, приоритет у "
                            + otherPos.getX() + " " + otherPos.getY() + " " + otherPos.getZ();
                }
            }
        }

        synchronized (CLAIMS) {
            TickClaims claims = CLAIMS.computeIfAbsent(level, ignored -> new TickClaims());
            long now = level.getGameTime();
            if (claims.gameTime != now) {
                claims.gameTime = now;
                claims.entries.clear();
            }
            for (Reservation reserved : claims.entries.values()) {
                if (overlap(swept, reserved.cells())) {
                    return "Floatater: пересечение с запуском другой конструкции в этот тик";
                }
            }
            claims.entries.put(root.immutable(), new Reservation(root.immutable(), swept));
        }
        return null;
    }

    public static void release(ServerLevel level, BlockPos root) {
        synchronized (CLAIMS) {
            TickClaims claims = CLAIMS.get(level);
            if (claims != null) claims.entries.remove(root);
        }
    }

    private static Set<BlockPos> sweep(Set<BlockPos> cells, Direction direction) {
        Set<BlockPos> result = new HashSet<>(cells.size() * 2);
        for (BlockPos pos : cells) {
            result.add(pos.immutable());
            result.add(pos.relative(direction).immutable());
        }
        return result;
    }

    private static boolean overlap(Set<BlockPos> a, Set<BlockPos> b) {
        Set<BlockPos> small = a.size() <= b.size() ? a : b;
        Set<BlockPos> large = small == a ? b : a;
        for (BlockPos pos : small) if (large.contains(pos)) return true;
        return false;
    }

    /** Used both during launch and as the carrier approaches a new grid cell. */
    public static boolean isMovingCarrierInCells(ServerLevel level,
                                                   FloataterCarrierEntity self,
                                                   Set<BlockPos> cells) {
        if (cells.isEmpty()) return false;
        AABB bounds = null;
        for (BlockPos cell : cells) {
            AABB cube = new AABB(cell);
            bounds = bounds == null ? cube : bounds.minmax(cube);
        }
        if (bounds == null) return false;

        // Carrier entity hitboxes are deliberately small. Inflate the lookup
        // by the maximum structure span, then check ACTUAL moving block shapes.
        for (FloataterCarrierEntity carrier : level.getEntitiesOfClass(
                FloataterCarrierEntity.class, bounds.inflate(FloataterStructure.MAX_SPAN + 2.0),
                e -> e.isAlive() && e != self)) {
            // Query each carrier once. For a 2048-block building, querying
            // moving collision shapes separately for every cell is quadratic.
            for (VoxelShape shape : carrier.getMovingCollisionShapes(bounds)) {
                for (AABB moving : shape.toAabbs()) {
                    int minX = (int) Math.floor(moving.minX);
                    int minY = (int) Math.floor(moving.minY);
                    int minZ = (int) Math.floor(moving.minZ);
                    int maxX = (int) Math.floor(moving.maxX - 1.0E-7);
                    int maxY = (int) Math.floor(moving.maxY - 1.0E-7);
                    int maxZ = (int) Math.floor(moving.maxZ - 1.0E-7);
                    for (int x = minX; x <= maxX; x++) {
                        for (int y = minY; y <= maxY; y++) {
                            for (int z = minZ; z <= maxZ; z++) {
                                if (cells.contains(new BlockPos(x, y, z))) return true;
                            }
                        }
                    }
                }
            }
        }
        return false;
    }

    public static boolean isMovingCarrierInCell(ServerLevel level,
                                                 FloataterCarrierEntity self,
                                                 BlockPos pos) {
        return isMovingCarrierInCells(level, self, Set.of(pos.immutable()));
    }
}

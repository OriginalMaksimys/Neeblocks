package com.maksimys.neeblocks.floatater;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.BasePressurePlateBlock;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.SculkSensorBlock;
import net.minecraft.world.level.block.SculkShriekerBlock;
import net.minecraft.world.level.block.SculkCatalystBlock;
import net.minecraft.world.level.block.state.properties.SculkSensorPhase;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.FlowerPotBlock;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.NetherWartBlock;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.JukeboxBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Stage 4.2: temporary collidable top deck, client-predicted player carrying, and mob carrying.
 *
 * IMPORTANT: not a full collision world. Entities are supported on the upper
 * faces of moved blocks; an experimental single flat collision deck handles
 * vanilla walking. Complex stepped floors and side collisions are NOT yet exact.
 * Each whole-block segment is validated before it begins. Blocks are restored
 * ONLY on an integral grid position (or the entity safely waits).
 */
public final class FloataterCarrierEntity extends Entity {
    private static final EntityDataAccessor<CompoundTag> DATA_BLOCKS =
            SynchedEntityData.defineId(FloataterCarrierEntity.class, EntityDataSerializers.COMPOUND_TAG);
    private static final EntityDataAccessor<CompoundTag> DATA_MOTION =
            SynchedEntityData.defineId(FloataterCarrierEntity.class, EntityDataSerializers.COMPOUND_TAG);
    private static final EntityDataAccessor<Integer> DATA_COMPLETED_BLOCKS =
            SynchedEntityData.defineId(FloataterCarrierEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> DATA_STOPPED =
            SynchedEntityData.defineId(FloataterCarrierEntity.class, EntityDataSerializers.BOOLEAN);
    // Server-authoritative crystal attachments. Entity IDs are replicated to the
    // client for smooth display; UUIDs survive saving and loading the world.
    private static final EntityDataAccessor<CompoundTag> DATA_CRYSTALS =
            SynchedEntityData.defineId(FloataterCarrierEntity.class, EntityDataSerializers.COMPOUND_TAG);
    private static final EntityDataAccessor<CompoundTag> DATA_ATTACHED =
            SynchedEntityData.defineId(FloataterCarrierEntity.class, EntityDataSerializers.COMPOUND_TAG);

    // Authoritative fractional distance, not the client's world clock. Keep all
    // older accessors in their original order. Both peers need this build.
    private static final EntityDataAccessor<Long> DATA_EXACT_DISTANCE =
            SynchedEntityData.defineId(FloataterCarrierEntity.class, EntityDataSerializers.LONG);
    private boolean clientMotionReady;
    private double clientPreviousDistance;
    private double clientDistance;
    private double clientNextDistance;
    private boolean emergencyLandingRequested;
    private boolean restorationInProgress;

    public static final int TICKS_PER_BLOCK = 10;
    public static final double SPEED = 1.0 / TICKS_PER_BLOCK;
    /** No arbitrary engine count limit. Movement speed remains below the
     *  ~0.5-block-per-tick range supported by the current rider transport. */
    public static double speedForEngines(int count) {
        int engines = Math.max(1, count);
        if (engines <= 5) return engines * 0.08D;
        // Each additional motor still helps, with diminishing returns.
        // For any valid number of motors, movement stays below 0.48 block/tick.
        double extra = engines - 5.0D;
        return 0.40D + 0.08D * extra / (extra + 4.0D);
    }

    private BlockPos origin = BlockPos.ZERO;
    private Direction direction = Direction.NORTH;
    private int elapsedTicks = 0;
    // Integer tenths ensure exact whole-block boundary checks even with 3 or 4 engines.
    private int distanceTenths = 0;
    private double distanceExact = 0.0D;
    private int poweredEngines = 1;
    // Fractional 0.1-block substeps; preserves accurate average speeds like 0.08.
    private double pendingSubsteps = 0.0D;
    private long startGameTime = 0;
    private boolean waitingForRestore = false;
    // A carrier holding blocks must not disappear without restoring its cargo.
    private boolean landingCompleted = false;
    // A partial source-removal rollback must never auto-fly or auto-land on
    // top of still-present source blocks. Persist a manual-recovery lock.
    private boolean failedTakeoffRecoveryLock = false;
    private final com.maksimys.neeblocks.compat.SableCarrierCollision sableCollision =
            new com.maksimys.neeblocks.compat.SableCarrierCollision();
    private long retryBlockEntitiesAtGameTime = 0L;
    private long lastEmergencyWarningGameTime = Long.MIN_VALUE;
    private boolean rebaseClockAfterLoad = false;
    // A request made by a player to turn off / remove a flying lever.
    // Restore at a whole-block position rather than dropping the structure
    // at a fractional coordinate.
    private boolean stopRequested = false;
    private final Map<BlockPos, BlockState> serverBlocks = new LinkedHashMap<>();
    private List<BlockPos> fieldMachines;
    private CompoundTag clientBlocksVersion;
    private boolean visualsNeedPublish;
    // Server-only NBT: inventories and other private Block Entity data never
    // appear in DATA_BLOCKS and are not sent to clients in the render packet.
    private final Map<BlockPos, CompoundTag> serverBlockEntities = new LinkedHashMap<>();
    // Original collision boxes, expressed relative to the carrier origin.
    // Captured BEFORE removing the blocks so neighbour-dependent block shapes are valid.
    private final List<AABB> carriedShapes = new ArrayList<>();
    private final List<AABB> carriedStairShapes = new ArrayList<>();
    private AABB carriedBounds = null;
    // Rebuilt lazily from persisted collision AABBs; no change to save/network data.
    // Each bucket indexes nearby LOCAL moving block collision boxes.
    private final Map<BlockPos, List<AABB>> collisionBuckets = new java.util.HashMap<>();
    private boolean collisionBucketsValid = false;

    public FloataterCarrierEntity(EntityType<?> type, Level level) {
        super(type, level);
        this.noPhysics = true;
        this.noCulling = true;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(DATA_BLOCKS, new CompoundTag());
        builder.define(DATA_MOTION, new CompoundTag());
        builder.define(DATA_COMPLETED_BLOCKS, 0);
        builder.define(DATA_STOPPED, false);
        builder.define(DATA_CRYSTALS, new CompoundTag());
        builder.define(DATA_ATTACHED, new CompoundTag());
        builder.define(DATA_EXACT_DISTANCE, Double.doubleToRawLongBits(0.0D));
    }

    public BlockState getClientCargoState(BlockPos relative) {
        if (!level().isClientSide) return null;
        readServerBlocks();
        return serverBlocks.get(relative);
    }

    public CompoundTag getPackedBlocks() {
        return entityData.get(DATA_BLOCKS);
    }

    /** Client rider support: collision shapes of ladder are too thin for the
     *  "standing on top" check. Test the original captured ladder cell instead. */
    public boolean isNearMovingLadder(AABB playerBox) {
        readServerBlocks();
        Vec3 anchor = level().isClientSide ? getSmoothRenderPosition(0.0F) : position();
        AABB relative = playerBox.move(-anchor.x, -anchor.y, -anchor.z).inflate(0.17D);
        int minX = Mth.floor(relative.minX), maxX = Mth.floor(relative.maxX);
        int minY = Mth.floor(relative.minY), maxY = Mth.floor(relative.maxY);
        int minZ = Mth.floor(relative.minZ), maxZ = Mth.floor(relative.maxZ);
        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    BlockState state = serverBlocks.get(new BlockPos(x, y, z));
                    if (state != null && state.getBlock() instanceof LadderBlock) return true;
                }
            }
        }
        return false;
    }

    /**
     * A moving stair supports a player only at its actual voxel surface.
     * Older versions tested every nearby stair cell over a 1.12 block height,
     * which also carried players while they were already leaving a stair.
     * This was especially noticeable as extra movement on stair descents.
     */
    public boolean isSteppingOnMovingStairs(AABB playerBox) {
        return nearStairTop(playerBox, -0.18D, 0.18D);
    }

    /**
     * One-tick bridge for the HALF-BLOCK vertical transition during auto-step.
     * This alone does NOT grant support: client rider code also requires that
     * the same carrier supported the player on the preceding client tick.
     */
    public boolean isRisingOntoMovingStairs(AABB playerBox) {
        return nearStairTop(playerBox, -0.56D, -0.18D);
    }

    /**
     * The player's feet can momentarily be between the two half-block heights
     * of successive stairs after vanilla walking, but before carrier transfer.
     * Only the local player's already-associated carrier may use this wider
     * range, for at most two client ticks. Not a generic ride detector.
     */
    public boolean isTransitioningAcrossMovingStairs(AABB playerBox) {
        return nearStairTop(playerBox, -0.58D, 0.60D);
    }

    /**
     * A lower stair tread is below the player's feet during a genuine descent.
     * Only call this for a player already riding this exact carrier; the
     * horizontal overlap is checked against its actual stair VoxelShapes.
     * This must NOT be used as a general support or jumping detector.
     */
    public boolean isDescendingOntoMovingStairs(AABB playerBox) {
        return nearStairTop(playerBox, 0.18D, 0.70D);
    }

    /**
     * Stage 18.8: short, geometry-backed descent corridor. At high horizontal
     * carrier speeds a stair tread can lie BETWEEN the post-vanilla player
     * footprint and the footprint after carrier motion. Testing only the latter
     * misses the tread and produces a NO_CARRY tick mid-descent.
     *
     * This is ONLY called by the client after confirming that the same carrier
     * supported the player on the previous tick, descent grace remains, and
     * their vertical speed is falling (not jumping). It cannot start a new
     * attachment to a passing ship, and does not bridge an actual empty edge.
     */
    public boolean isCrossingMovingStairDescent(AABB beforeCarryBox, AABB afterCarryBox) {
        readServerBlocks();
        if (carriedStairShapes.isEmpty()) return false;
        Vec3 anchor = level().isClientSide ? getSmoothRenderPosition(0.0F) : position();
        // Union of the two PLAYER footprints, not the entire vessel. The
        // small lateral tolerance only handles rounding at VoxelShape edges.
        AABB swept = beforeCarryBox.minmax(afterCarryBox).inflate(0.10D, 0.0D, 0.10D)
                .move(-anchor.x, -anchor.y, -anchor.z);
        double feetY = beforeCarryBox.minY - anchor.y;
        for (AABB stairPart : carriedStairShapes) {
            if (swept.maxX <= stairPart.minX + 0.025D
                    || swept.minX >= stairPart.maxX - 0.025D
                    || swept.maxZ <= stairPart.minZ + 0.025D
                    || swept.minZ >= stairPart.maxZ - 0.025D) continue;
            double feetAboveTread = feetY - stairPart.maxY;
            // Include the departing upper tread (-0.18 .. +0.18) as well
            // as the lower half-step. No tolerance for falling a full block.
            if (feetAboveTread >= -0.18D && feetAboveTread <= 0.78D) {
                return true;
            }
        }
        return false;
    }

    private boolean nearStairTop(AABB playerBox, double minOffset, double maxOffset) {
        readServerBlocks();
        if (carriedStairShapes.isEmpty()) return false;
        Vec3 anchor = level().isClientSide ? getSmoothRenderPosition(0.0F) : position();
        AABB relative = playerBox.move(-anchor.x, -anchor.y, -anchor.z);
        double feet = relative.minY;
        final double minOverlap = 0.025D;
        for (AABB shape : carriedStairShapes) {
            if (relative.maxX <= shape.minX + minOverlap
                    || relative.minX >= shape.maxX - minOverlap
                    || relative.maxZ <= shape.minZ + minOverlap
                    || relative.minZ >= shape.maxZ - minOverlap) continue;
            double difference = feet - shape.maxY;
            if (difference >= minOffset && difference <= maxOffset) return true;
        }
        return false;
    }

    public double getMovementSpeedPerTick() {
        CompoundTag motion = entityData.get(DATA_MOTION);
        return motion.contains("Speed", Tag.TAG_DOUBLE) ? motion.getDouble("Speed") : SPEED;
    }

    /**
     * Makes the carrier visible to vanilla entity collision queries. Its own
     * movement is still controlled directly by setPos; noPhysics is intentional.
     */
    @Override
    public boolean canBeCollidedWith() {
        // Collision comes from each moving block through EntityFloataterCollisionMixin.
        // The carrier itself is only an invisible movement anchor.
        return false;
    }

    @Override
    public boolean canCollideWith(Entity other) {
        return false;
    }

    /**
     * One flat collision slab approximating the highest top surface only.
     * This is a deliberate Stage 4.1 simplification for flat platforms.
     * The exact per-block shapes are still used for server-side rider support.
     */
    /** World-space top deck at a chosen movement anchor. Client physics uses
     * the exact same deck descriptor as the carrier collision box. */
    public AABB getDeckBoundsAt(Vec3 anchor) {
        CompoundTag motion = entityData.get(DATA_MOTION);
        if (!motion.getBoolean("HasDeck")) return null;
        double top = anchor.y + motion.getDouble("DeckTop");
        return new AABB(
                anchor.x + motion.getDouble("DeckMinX"), top - 0.015625, // diagnostic: 1/64 block thick, was 0.125
                anchor.z + motion.getDouble("DeckMinZ"),
                anchor.x + motion.getDouble("DeckMaxX"), top,
                anchor.z + motion.getDouble("DeckMaxZ"));
    }

    private void refreshDeckBoundingBox() {
        // Keep the small anchor's native entity bounding box. Previous stages
        // replaced it with the entire floor, producing an entity collision
        // response rather than collisions with the constituent blocks.
        // Kept as a no-op because existing movement/load paths call it.
    }

    /**
     * Shapes used for actual movement collisions on BOTH logical sides.
     * This is a first-pass experiment: client-side block shapes are reconstructed
     * from synchronized BlockStates and may depend on neighbouring blocks.
     */
    public List<net.minecraft.world.phys.shapes.VoxelShape> getMovingCollisionShapes(AABB query) {
        if (level().isClientSide) {
            CompoundTag motion = entityData.get(DATA_MOTION);
            if (!motion.contains("Origin", Tag.TAG_LONG)) return List.of();
            origin = BlockPos.of(motion.getLong("Origin"));
            readServerBlocks();
        }

        if (carriedShapes.isEmpty()) return List.of();
        Vec3 anchor = level().isClientSide ? getSmoothRenderPosition(0.0F) : position();
        if (carriedBounds == null) rebuildCarriedBounds();
        if (carriedBounds != null && !carriedBounds.move(anchor).intersects(query)) {
            return List.of();
        }
        // On a large house, most collision queries touch only a few cells.
        // Avoid re-testing every box on each physics query.
        AABB localQuery = query.move(-anchor.x, -anchor.y, -anchor.z);
        int x0 = Mth.floor(localQuery.minX), x1 = Mth.floor(localQuery.maxX);
        int y0 = Mth.floor(localQuery.minY), y1 = Mth.floor(localQuery.maxY);
        int z0 = Mth.floor(localQuery.minZ), z1 = Mth.floor(localQuery.maxZ);
        long volume = (long)(x1 - x0 + 1) * (y1 - y0 + 1) * (z1 - z0 + 1);
        java.util.Collection<AABB> candidates;
        if (volume <= 0 || volume > 4096L) {
            // Huge collision queries are uncommon; scanning 8192 boxes is
            // cheaper than expanding millions of empty bucket cells.
            candidates = carriedShapes;
        } else {
            if (!collisionBucketsValid) buildCollisionBuckets();
            java.util.Set<AABB> local = new java.util.HashSet<>();
            for (int x = x0; x <= x1; x++) {
                for (int y = y0; y <= y1; y++) {
                    for (int z = z0; z <= z1; z++) {
                        List<AABB> bucket = collisionBuckets.get(new BlockPos(x, y, z));
                        if (bucket != null) local.addAll(bucket);
                    }
                }
            }
            candidates = local;
        }
        List<net.minecraft.world.phys.shapes.VoxelShape> result = new ArrayList<>();
        for (AABB relative : candidates) {
            if (relative.intersects(localQuery)) {
                result.add(net.minecraft.world.phys.shapes.Shapes.create(relative.move(anchor)));
            }
        }
        return result;
    }

    /** True only when a rigid body's world-space bottom overlaps an actual deck surface. */
    public boolean hasSableDeckSupport(AABB body, Vec3 anchor) {
        double feet = body.minY;
        for (AABB local : carriedShapes) {
            AABB box = local.move(anchor);
            if (Math.abs(feet - box.maxY) > 0.22D) continue;
            double x = Math.min(body.maxX, box.maxX) - Math.max(body.minX, box.minX);
            double z = Math.min(body.maxZ, box.maxZ) - Math.max(body.minZ, box.minZ);
            if (x > 0.08 && z > 0.08 && x*z >= 0.04) return true;
        }
        return false;
    }

    /** Keep steerable attached boats on the real cargo floor or captured water.
     * Ordinary stationary terrain / open water can never become virtual deck. */
    public boolean hasCapturedBoatSupport(AABB hull) {
        // Water cells need the synchronized cargo map even on the client:
        // otherwise client prediction can steer over solid decks but not over
        // enclosed ponds carried by the Floatater.
        if (level().isClientSide) readServerBlocks();
        double feet = hull.minY;
        AABB probe = new AABB(hull.minX, feet - 0.34D, hull.minZ,
                hull.maxX, feet + 0.35D, hull.maxZ);
        for (net.minecraft.world.phys.shapes.VoxelShape shape : getMovingCollisionShapes(probe)) {
            for (AABB box : shape.toAabbs()) {
                if (Math.abs(feet - box.maxY) > 0.31D) continue;
                double x = Math.min(hull.maxX, box.maxX) - Math.max(hull.minX, box.minX);
                double z = Math.min(hull.maxZ, box.maxZ) - Math.max(hull.minZ, box.minZ);
                if (x > 0.18D && z > 0.18D && x * z >= 0.18D) return true;
            }
        }
        // Enclosed source-water blocks have no collision shape. Water must
        // actually be in the captured cargo, not just next to the platform.
        int minX = Mth.floor(hull.minX - getX());
        int maxX = Mth.floor(hull.maxX - getX());
        int minZ = Mth.floor(hull.minZ - getZ());
        int maxZ = Mth.floor(hull.maxZ - getZ());
        int minY = Mth.floor(feet - getY() - 1.2D);
        int maxY = Mth.floor(feet - getY() + 0.3D);
        for (int y = minY; y <= maxY; y++) {
            for (int x = minX; x <= maxX; x++) {
                for (int z = minZ; z <= maxZ; z++) {
                    BlockState state = serverBlocks.get(new BlockPos(x, y, z));
                    if (state == null || !state.is(Blocks.WATER)
                            || !state.getFluidState().isSource()) continue;
                    double top = getY() + y + 0.9D;
                    if (feet < top - 0.30D || feet > top + 0.40D) continue;
                    double overlapX = Math.min(hull.maxX, getX() + x + 1.0D)
                            - Math.max(hull.minX, getX() + x);
                    double overlapZ = Math.min(hull.maxZ, getZ() + z + 1.0D)
                            - Math.max(hull.minZ, getZ() + z);
                    if (overlapX > 0.18D && overlapZ > 0.18D
                            && overlapX * overlapZ >= 0.18D) return true;
                }
            }
        }
        return false;
    }

    private void buildCollisionBuckets() {
        collisionBuckets.clear();
        for (AABB shape : carriedShapes) {
            int x0 = Mth.floor(shape.minX), x1 = Mth.floor(Math.nextDown(shape.maxX));
            int y0 = Mth.floor(shape.minY), y1 = Mth.floor(Math.nextDown(shape.maxY));
            int z0 = Mth.floor(shape.minZ), z1 = Mth.floor(Math.nextDown(shape.maxZ));
            for (int x = x0; x <= x1; x++) {
                for (int y = y0; y <= y1; y++) {
                    for (int z = z0; z <= z1; z++) {
                        collisionBuckets.computeIfAbsent(new BlockPos(x, y, z),
                                ignored -> new ArrayList<>()).add(shape);
                    }
                }
            }
        }
        collisionBucketsValid = true;
    }

    private void rebuildCarriedBounds() {
        collisionBucketsValid = false;
        collisionBuckets.clear();
        AABB combined = null;
        for (AABB part : carriedShapes) combined = combined == null ? part : combined.minmax(part);
        carriedBounds = combined;
    }

    /** Drop transient sculk pulses before flight and on landing. Scheduled
     *  activation/deactivation ticks belong to world blocks and are not part
     *  of an airborne BlockState, so keeping ACTIVE/SHRIEKING would strand it. */
    private static BlockState settledSculkState(BlockState state) {
        if (state.getBlock() instanceof SculkSensorBlock) {
            return state.setValue(SculkSensorBlock.PHASE, SculkSensorPhase.INACTIVE)
                    .setValue(SculkSensorBlock.POWER, 0);
        }
        if (state.is(Blocks.SCULK_SHRIEKER)) {
            return state.setValue(SculkShriekerBlock.SHRIEKING, false);
        }
        if (state.is(Blocks.SCULK_CATALYST)) {
            return state.setValue(SculkCatalystBlock.PULSE, false);
        }
        return state;
    }

    /**
     * Stage 20.9.23.9: remove the original world only after the moving entity
     * owns every block and Block Entity snapshot. Every setBlock return value
     * AND resulting world state are checked. Never destroy a BE before its NBT
     * has been validated for reconstruction at the original coordinates.
     *
     * On a failed write, affected blocks are restored in support-first order,
     * then all original cells and restored BEs are checked. We discard the
     * carrier ONLY if rollback is complete. Otherwise it remains persisted in
     * non-moving recovery mode: better to keep a recoverable snapshot than to
     * erase or duplicate inventories by retrying onto occupied source cells.
     */
    public boolean removeCapturedSourcesForTakeoff(ServerLevel server,
                                                    Map<BlockPos, BlockState> original) {
        try {
            return removeCapturedSourcesForTakeoffChecked(server, original);
        } catch (RuntimeException unexpected) {
            com.maksimys.neeblocks.NeeblocksMod.LOGGER.error(
                    "Floatater {} unexpected takeoff error at {}; freezing intact cargo "
                    + "for manual recovery rather than risking duplication", getUUID(), origin, unexpected);
            lockFailedTakeoffRecovery();
            return false;
        }
    }

    private boolean removeCapturedSourcesForTakeoffChecked(ServerLevel server,
                                                           Map<BlockPos, BlockState> original) {
        if (level() != server || !isAlive() || landingCompleted
                || distanceExact != 0.0D || original.isEmpty()
                || original.size() != serverBlocks.size()) {
            com.maksimys.neeblocks.NeeblocksMod.LOGGER.error(
                    "Floatater {} refused invalid takeoff transaction at {}", getUUID(), origin);
            lockFailedTakeoffRecovery();
            return false;
        }

        // Use the original states (before settled sculk/temporary power changes).
        Map<BlockPos, BlockState> relativeOriginal = new LinkedHashMap<>();
        for (Map.Entry<BlockPos, BlockState> entry : original.entrySet()) {
            relativeOriginal.put(entry.getKey().subtract(origin), entry.getValue());
        }
        Map<BlockPos, BlockEntity> originalBEs;
        try {
            originalBEs = FloataterBlockEntitySupport.prepareRestore(server, origin,
                    relativeOriginal, serverBlockEntities);
        } catch (RuntimeException ex) {
            com.maksimys.neeblocks.NeeblocksMod.LOGGER.error(
                    "Floatater {} source snapshot preflight threw at {}; no blocks were touched",
                    getUUID(), origin, ex);
            abandonUnlaunchedCarrier();
            return false;
        }
        if (originalBEs == null) {
            com.maksimys.neeblocks.NeeblocksMod.LOGGER.error(
                    "Floatater {} refused takeoff: original Block Entity NBT failed preflight at {}",
                    getUUID(), origin);
            abandonUnlaunchedCarrier();
            return false;
        }

        // No changes yet: reject stale capture before emptying ANY container.
        try {
            for (Map.Entry<BlockPos, BlockState> entry : original.entrySet()) {
                BlockPos source = entry.getKey();
                if (!server.hasChunkAt(source)
                        || !entry.getValue().equals(server.getBlockState(source))
                        || (entry.getValue().hasBlockEntity()
                            && server.getBlockEntity(source) == null)) {
                    com.maksimys.neeblocks.NeeblocksMod.LOGGER.error(
                            "Floatater {} refused stale source at {}: expected={}, actual={}",
                            getUUID(), source, entry.getValue(),
                            server.hasChunkAt(source) ? server.getBlockState(source) : "UNLOADED");
                    abandonUnlaunchedCarrier();
                    return false;
                }
            }
        } catch (RuntimeException ex) {
            com.maksimys.neeblocks.NeeblocksMod.LOGGER.error(
                    "Floatater {} source state preflight threw at {}; no blocks were touched",
                    getUUID(), origin, ex);
            abandonUnlaunchedCarrier();
            return false;
        }

        List<BlockPos> touched = new ArrayList<>();
        try {
            for (Map.Entry<BlockPos, BlockState> entry : original.entrySet()) {
                BlockPos source = entry.getKey();
                // A callback from another mod can change a cell while we are
                // removing preceding blocks, even with suppressed neighbors.
                if (!matchesLandingState(entry.getValue(), server.getBlockState(source))) {
                    throw new IllegalStateException("source changed before removal at " + source);
                }
                touched.add(source.immutable()); // record BEFORE changing its BE
                BlockEntity be = server.getBlockEntity(source);
                if (entry.getValue().hasBlockEntity() && be == null) {
                    throw new IllegalStateException("captured BE vanished before removal at " + source);
                }
                if (be != null) {
                    FloataterBlockEntitySupport.clearForRemoval(be, serverBlockEntities.get(source.subtract(origin)));
                    server.removeBlockEntity(source);
                }
                boolean removed = server.setBlock(source, Blocks.AIR.defaultBlockState(),
                        Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE
                        | Block.UPDATE_SUPPRESS_DROPS | Block.UPDATE_MOVE_BY_PISTON);
                if (!removed || !server.getBlockState(source).isAir()) {
                    throw new IllegalStateException("source removal rejected at " + source
                            + " (setBlock=" + removed + ", now="
                            + server.getBlockState(source) + ")");
                }
            }
            // Later callbacks may rewrite an earlier air cell. Verify the
            // *entire* source region before allowing this carrier to move.
            for (BlockPos source : original.keySet()) {
                if (!server.getBlockState(source).isAir()
                        || (original.get(source).hasBlockEntity()
                            && server.getBlockEntity(source) != null)) {
                    throw new IllegalStateException("source modified after removal at " + source
                            + " (now=" + server.getBlockState(source) + ")");
                }
            }
            // UPDATE_KNOWN_SHAPE / UPDATE_CLIENTS intentionally suppressed
            // redstone neighbor updates while the source transaction was open.
            // Notify the surviving world only now; external wires must not
            // keep phantom power from a source that has left the world.
            for (Map.Entry<BlockPos, BlockState> entry : original.entrySet()) {
                BlockPos source = entry.getKey();
                for (Direction face : Direction.values()) {
                    BlockPos neighbor = source.relative(face);
                    if (original.containsKey(neighbor) || !server.hasChunkAt(neighbor)
                            || server.getBlockState(neighbor).isAir()) continue;
                    try {
                        server.neighborChanged(neighbor, entry.getValue().getBlock(), source);
                    } catch (RuntimeException ex) {
                        com.maksimys.neeblocks.NeeblocksMod.LOGGER.warn(
                                "Floatater {} source neighbor update failed at {}", getUUID(), neighbor, ex);
                    }
                }
            }
            return true;
        } catch (RuntimeException failure) {
            com.maksimys.neeblocks.NeeblocksMod.LOGGER.error(
                    "Floatater {} takeoff aborted at {} after attempting {} of {} removals. "
                    + "Restoring original blocks and Block Entities.",
                    getUUID(), origin, touched.size(), original.size(), failure);
            boolean recovered;
            try {
                recovered = rollbackTakeoffSources(server, original, originalBEs, touched);
            } catch (RuntimeException rollbackFailure) {
                recovered = false;
                com.maksimys.neeblocks.NeeblocksMod.LOGGER.error(
                        "Floatater {} source rollback itself threw at {}; locking carrier",
                        getUUID(), origin, rollbackFailure);
            }
            if (recovered) {
                com.maksimys.neeblocks.NeeblocksMod.LOGGER.warn(
                        "Floatater {} takeoff rollback VERIFIED at {}; {} source cells touched; "
                        + "moving entity removed, original structure retained.",
                        getUUID(), origin, touched.size());
                abandonUnlaunchedCarrier();
            } else {
                com.maksimys.neeblocks.NeeblocksMod.LOGGER.error(
                        "Floatater {} takeoff rollback INCOMPLETE at {}. "
                        + "Carrier and NBT snapshots remain persisted and LOCKED for manual recovery; "
                        + "do NOT /kill it or restart the Floatater. Restore a world backup if needed.",
                        getUUID(), origin);
                lockFailedTakeoffRecovery();
            }
            return false;
        }
    }

    private boolean rollbackTakeoffSources(ServerLevel server,
                                           Map<BlockPos, BlockState> original,
                                           Map<BlockPos, BlockEntity> originalBEs,
                                           List<BlockPos> touched) {
        boolean okay = true;
        java.util.Set<BlockPos> touchedSet = new java.util.HashSet<>(touched);
        // First structural supports, then plants/decor, then upper halves.
        for (int phase = 0; phase < 3; phase++) {
            for (Map.Entry<BlockPos, BlockState> entry : original.entrySet()) {
                BlockPos source = entry.getKey();
                BlockState expected = entry.getValue();
                if (phase == 0 && (isFragileAttachment(expected) || isSecondHalf(expected))) continue;
                if (phase == 1 && (!isFragileAttachment(expected) || isSecondHalf(expected))) continue;
                if (phase == 2 && !isSecondHalf(expected)) continue;
                try {
                    BlockState current = server.getBlockState(source);
                    if (!current.isAir() && !matchesLandingState(expected, current)) {
                        com.maksimys.neeblocks.NeeblocksMod.LOGGER.error(
                                "Floatater {} source rollback retained FOREIGN block {} at {}",
                                getUUID(), current, source);
                        okay = false;
                        continue;
                    }
                    if (current.isAir() || !matchesLandingState(expected, current)) {
                        if (expected.getBlock() instanceof com.maksimys.neeblocks.block.ShiftcoreBlock) {
                            com.maksimys.neeblocks.block.ShiftcoreBlock.suppressLandingRetrigger(
                                    server, source);
                        }
                        boolean placed = server.setBlock(source, expected,
                                Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE
                                | Block.UPDATE_SUPPRESS_DROPS | Block.UPDATE_MOVE_BY_PISTON);
                        if (!placed || !matchesLandingState(expected, server.getBlockState(source))) {
                            com.maksimys.neeblocks.NeeblocksMod.LOGGER.error(
                                    "Floatater {} could not restore original block {} at {}",
                                    getUUID(), expected, source);
                            okay = false;
                        }
                    }
                } catch (RuntimeException ex) {
                    com.maksimys.neeblocks.NeeblocksMod.LOGGER.error(
                            "Floatater {} source rollback exception at {}", getUUID(), source, ex);
                    okay = false;
                }
            }
        }

        for (Map.Entry<BlockPos, BlockState> entry : original.entrySet()) {
            if (entry.getValue().getBlock() instanceof com.maksimys.neeblocks.block.ShiftcoreBlock)
                com.maksimys.neeblocks.block.ShiftcoreBlock.clearLandingLatchIfAbsent(server, entry.getKey());
        }

        // Every touched BE was emptied or detached before removal. Reinstall
        // the prevalidated original instance, never a new empty container.
        for (Map.Entry<BlockPos, BlockEntity> entry : originalBEs.entrySet()) {
            BlockPos source = entry.getKey();
            if (!touchedSet.contains(source)) continue;
            try {
                BlockState expected = original.get(source);
                if (expected == null || !matchesLandingState(expected, server.getBlockState(source))) {
                    okay = false;
                    continue;
                }
                BlockEntity restored = entry.getValue();
                if (FloataterModdedBlockSupport.genericEntityType(restored))
                    restored.setBlockState(server.getBlockState(source));
                server.setBlockEntity(restored);
                restored.setChanged();
                if (server.getBlockEntity(source) != restored) {
                    okay = false;
                    com.maksimys.neeblocks.NeeblocksMod.LOGGER.error(
                            "Floatater {} could not restore original BE at {}", getUUID(), source);
                } else {
                    BlockState state = server.getBlockState(source);
                    server.sendBlockUpdated(source, state, state, Block.UPDATE_CLIENTS);
                }
            } catch (RuntimeException ex) {
                com.maksimys.neeblocks.NeeblocksMod.LOGGER.error(
                        "Floatater {} original BE rollback exception at {}", getUUID(), source, ex);
                okay = false;
            }
        }

        // Final world-wide verification catches cascading updates outside the
        // touched subset; untouched BEs were never emptied by this transaction.
        for (Map.Entry<BlockPos, BlockState> entry : original.entrySet()) {
            BlockPos source = entry.getKey();
            if (!matchesLandingState(entry.getValue(), server.getBlockState(source))) {
                com.maksimys.neeblocks.NeeblocksMod.LOGGER.error(
                        "Floatater {} source rollback verification failed at {}: wanted={}, now={}",
                        getUUID(), source, entry.getValue(), server.getBlockState(source));
                okay = false;
            }
            if (entry.getValue().hasBlockEntity() && server.getBlockEntity(source) == null) {
                com.maksimys.neeblocks.NeeblocksMod.LOGGER.error(
                        "Floatater {} source rollback missing BE at {}", getUUID(), source);
                okay = false;
            }
        }
        return okay;
    }

    /** Only call after COMPLETE source restoration. Prevent remove() from
     * restoring the full cargo again on top of the original structure. */
    private void abandonUnlaunchedCarrier() {
        landingCompleted = true;
        serverBlocks.clear();
        serverBlockEntities.clear();
        entityData.set(DATA_BLOCKS, new CompoundTag());
        entityData.set(DATA_ATTACHED, new CompoundTag());
        entityData.set(DATA_CRYSTALS, new CompoundTag());
        discard();
    }

    /** Failed rollback cannot be treated as a normal flight or landing. */
    private void lockFailedTakeoffRecovery() {
        failedTakeoffRecoveryLock = true;
        stopRequested = true;
        waitingForRestore = true;
        entityData.set(DATA_STOPPED, true);
        retryBlockEntitiesAtGameTime = Long.MAX_VALUE;
        // Original passengers and end crystals were never moved during takeoff.
        // Do not continue pretending they are attached to a flying structure.
        entityData.set(DATA_ATTACHED, new CompoundTag());
        entityData.set(DATA_CRYSTALS, new CompoundTag());
    }

    public void initialize(BlockPos pos, Direction facing, Map<BlockPos, BlockState> captured) {
        initialize(pos, facing, captured, 1, Map.of());
    }

    public void initialize(BlockPos pos, Direction facing, Map<BlockPos, BlockState> captured,
                           int activeEngines) {
        initialize(pos, facing, captured, activeEngines, Map.of());
    }

    public void initialize(BlockPos pos, Direction facing, Map<BlockPos, BlockState> captured,
                           int activeEngines, Map<BlockPos, CompoundTag> blockEntitySnapshots) {
        if (activeEngines < 1) {
            throw new IllegalArgumentException("Unsupported Floatater engine count: " + activeEngines);
        }
        origin = pos.immutable();
        direction = facing;
        elapsedTicks = 0;
        distanceTenths = 0;
        distanceExact = 0.0D;
        poweredEngines = activeEngines;
        pendingSubsteps = 0.0D;
        startGameTime = level().getGameTime();
        waitingForRestore = false;
        emergencyLandingRequested = false;
        entityData.set(DATA_EXACT_DISTANCE, Double.doubleToRawLongBits(0.0D));
        rebaseClockAfterLoad = false;
        stopRequested = false;
        serverBlocks.clear();
        serverBlockEntities.clear();
        entityData.set(DATA_CRYSTALS, new CompoundTag());
        entityData.set(DATA_ATTACHED, new CompoundTag());
        blockEntitySnapshots.forEach((relative, data) ->
                serverBlockEntities.put(relative.immutable(), data.copy()));
        carriedShapes.clear();
        carriedStairShapes.clear();
        carriedBounds = null;

        for (Map.Entry<BlockPos, BlockState> entry : captured.entrySet()) {
            BlockPos relative = entry.getKey().subtract(pos);
            BlockState carriedState = settledSculkState(entry.getValue());
            serverBlocks.put(relative, carriedState);
            entry.getValue().getCollisionShape(level(), entry.getKey()).toAabbs()
                    .forEach(box -> {
                        AABB local = box.move(relative.getX(), relative.getY(), relative.getZ());
                        carriedShapes.add(local);
                        if (entry.getValue().getBlock() instanceof StairBlock)
                            carriedStairShapes.add(local);
                    });
        }
        // Use the same public serialization on takeoff and during flight. The
        // previous initial packet omitted CreateVisual (including mounted tires).
        publishBlocks();
        rebuildCarriedBounds();
        syncMotionDescription();
        entityData.set(DATA_COMPLETED_BLOCKS, 0);
        entityData.set(DATA_STOPPED, false);

        setPos(pos.getX(), pos.getY(), pos.getZ());
        captureAttachedCrystals(captured);
        entityData.set(DATA_ATTACHED, FloataterAttachedEntitySupport.capture(this, captured));
        refreshDeckBoundingBox();
    }

    /**
     * Link real EndCrystal entities to captured obsidian/bedrock supports at
     * takeoff. Unlike the generic rider scan this runs BEFORE support blocks are
     * removed; the same UUID stays bound throughout the flight.
     */
    private void captureAttachedCrystals(Map<BlockPos, BlockState> captured) {
        if (!(level() instanceof ServerLevel server)) return;
        if (captured.isEmpty()) return;

        BlockPos min = null;
        BlockPos max = null;
        for (BlockPos pos : captured.keySet()) {
            if (min == null) {
                min = pos;
                max = pos;
            } else {
                min = new BlockPos(Math.min(min.getX(), pos.getX()),
                        Math.min(min.getY(), pos.getY()), Math.min(min.getZ(), pos.getZ()));
                max = new BlockPos(Math.max(max.getX(), pos.getX()),
                        Math.max(max.getY(), pos.getY()), Math.max(max.getZ(), pos.getZ()));
            }
        }
        if (min == null) return;

        AABB bounds = new AABB(min.getX() - 1.0, min.getY() - 1.0, min.getZ() - 1.0,
                max.getX() + 2.0, max.getY() + 4.0, max.getZ() + 2.0);
        ListTag attachments = new ListTag();
        for (EndCrystal crystal : server.getEntitiesOfClass(EndCrystal.class, bounds)) {
            if (!crystal.isAlive()) continue;
            BlockPos support = BlockPos.containing(crystal.getX(), crystal.getY() - 1.0,
                    crystal.getZ());
            BlockState supportingState = captured.get(support);
            if (supportingState == null || !(supportingState.is(Blocks.OBSIDIAN)
                    || supportingState.is(Blocks.BEDROCK))) continue;
            if (Math.abs(crystal.getX() - (support.getX() + 0.5)) > 0.35
                    || Math.abs(crystal.getY() - (support.getY() + 1.0)) > 0.35
                    || Math.abs(crystal.getZ() - (support.getZ() + 0.5)) > 0.35) continue;

            Vec3 offset = crystal.position().subtract(position());
            CompoundTag record = new CompoundTag();
            record.putUUID("UUID", crystal.getUUID());
            record.putInt("EntityId", crystal.getId());
            record.putDouble("OffsetX", offset.x);
            record.putDouble("OffsetY", offset.y);
            record.putDouble("OffsetZ", offset.z);
            attachments.add(record);
            if (attachments.size() >= 128) break;
        }
        CompoundTag payload = new CompoundTag();
        payload.put("Entries", attachments);
        entityData.set(DATA_CRYSTALS, payload);
    }

    private static Vec3 crystalTarget(Vec3 anchor, CompoundTag record) {
        return anchor.add(record.getDouble("OffsetX"),
                record.getDouble("OffsetY"), record.getDouble("OffsetZ"));
    }

    /** Moves the ACTUAL server entity, including its hitbox and arrow target. */
    private void updateCrystalsOnServer(ServerLevel server, Vec3 anchor) {
        CompoundTag payload = entityData.get(DATA_CRYSTALS);
        ListTag records = payload.getList("Entries", Tag.TAG_COMPOUND);
        boolean IDsChanged = false;
        ListTag refreshed = new ListTag();
        for (int i = 0; i < records.size(); i++) {
            CompoundTag record = records.getCompound(i).copy();
            if (!record.hasUUID("UUID")) {
                refreshed.add(record);
                continue;
            }
            UUID uuid = record.getUUID("UUID");
            Entity found = server.getEntity(uuid);
            if (found instanceof EndCrystal crystal && crystal.isAlive()) {
                Vec3 dest = crystalTarget(anchor, record);
                crystal.setPos(dest.x, dest.y, dest.z);
                if (record.getInt("EntityId") != crystal.getId()) {
                    record.putInt("EntityId", crystal.getId());
                    IDsChanged = true;
                }
            }
            refreshed.add(record);
        }
        if (IDsChanged) {
            CompoundTag refreshedPayload = new CompoundTag();
            refreshedPayload.put("Entries", refreshed);
            entityData.set(DATA_CRYSTALS, refreshedPayload);
        }
    }

    /** Client predicts the same anchor as the flying block renderer. */
    private void updateCrystalsOnClient() {
        ListTag records = entityData.get(DATA_CRYSTALS).getList("Entries", Tag.TAG_COMPOUND);
        if (records.isEmpty()) return;
        Vec3 anchor = getSmoothRenderPosition(0.0F);
        for (int i = 0; i < records.size(); i++) {
            CompoundTag record = records.getCompound(i);
            Entity found = level().getEntity(record.getInt("EntityId"));
            if (found instanceof EndCrystal crystal && crystal.isAlive()) {
                Vec3 dest = crystalTarget(anchor, record);
                crystal.setPos(dest.x, dest.y, dest.z);
            }
        }
    }

    CompoundTag getAttachedEntityPayload() {
        return entityData.get(DATA_ATTACHED);
    }

    void setAttachedEntityPayload(CompoundTag payload) {
        entityData.set(DATA_ATTACHED, payload);
    }

    /** Attached boats may steer only while the carrier is still in flight. */
    public boolean canSteerAttachedBoats() {
        return isAlive() && !waitingForRestore && !landingCompleted;
    }

    private void updateAttachedOnClient() {
        FloataterAttachedEntitySupport.updateClient(this, entityData.get(DATA_ATTACHED),
                getSmoothRenderPosition(0.0F));
    }

    private void updateAttachedOnServer(ServerLevel server, Vec3 anchor) {
        FloataterAttachedEntitySupport.updateServer(server, this,
                entityData.get(DATA_ATTACHED), anchor);
    }

    Direction getFloataterDirection() {
        return direction;
    }

    /** /kill must stop this carrier even if normal removal is intercepted. */
    @Override
    public void kill() {
        if (level() instanceof ServerLevel && !landingCompleted) {
            readServerBlocks();
            if (!serverBlocks.isEmpty()) {
                remove(Entity.RemovalReason.KILLED);
                return;
            }
        }
        super.kill();
    }

    @Override
    public void remove(Entity.RemovalReason reason) {
        // Chunk unload is NOT destruction: vanilla persists this Entity and its
        // captured blocks, BE snapshots, and UUID-bound passengers normally.
        if (level() instanceof ServerLevel server && !landingCompleted
                && reason != Entity.RemovalReason.UNLOADED_TO_CHUNK
                && reason != Entity.RemovalReason.UNLOADED_WITH_PLAYER) {
            readServerBlocks();
            if (!serverBlocks.isEmpty()) {
                if (failedTakeoffRecoveryLock) {
                    com.maksimys.neeblocks.NeeblocksMod.LOGGER.error(
                            "Floatater {} removal refused: incomplete takeoff rollback at {}; cargo retained",
                            getUUID(), origin);
                    return;
                }
                // /kill, external discard(), and other permanent removals are
                // converted to a safe, integer-grid landing attempt. If BE NBT
                // is invalid or the space is occupied, refuse deletion instead.
                if (restorationInProgress) return;
                boolean firstEmergency = !emergencyLandingRequested;
                emergencyLandingRequested = true;
                stopRequested = true;
                waitingForRestore = true;
                // Freeze the authoritative position BEFORE attempting any
                // world changes or calling another mod's field cleanup.
                publishExactDistance();
                entityData.set(DATA_STOPPED, true);
                if (firstEmergency) {
                    // A frozen carrier must not display or keep old control pulses.
                    serverBlocks.replaceAll((relative, state) -> resetLandingPower(state));
                    publishBlocks();
                }
                FloataterFieldBridge.clear(server, getUUID());
                attemptRestoreAtStop(server);
                if (!landingCompleted) {
                    long now = server.getGameTime();
                    if (lastEmergencyWarningGameTime == Long.MIN_VALUE
                            || now - lastEmergencyWarningGameTime >= 200L) {
                        lastEmergencyWarningGameTime = now;
                        com.maksimys.neeblocks.NeeblocksMod.LOGGER.warn(
                                "Floatater {} prevented permanent removal ({}) at {}: {} blocks and {} Block Entity snapshots are still in flight; kept for safe restoration",
                                getUUID(), reason, blockPosition(), serverBlocks.size(), serverBlockEntities.size());
                    }
                }
                // restore() already discards the carrier after committing.
                // Do not call super.remove a second time on that same entity.
                return;
            }
        }
        sableCollision.clear();
        super.remove(reason);
    }

    private void releaseAttached(ServerLevel server, BlockPos landing) {
        FloataterAttachedEntitySupport.release(server, this,
                entityData.get(DATA_ATTACHED), new Vec3(landing.getX(), landing.getY(), landing.getZ()));
    }

    private void syncMotionDescription() {
        CompoundTag tag = new CompoundTag();
        tag.putLong("Origin", origin.asLong());
        tag.putInt("Direction", direction.get3DDataValue());
        tag.putLong("StartGameTime", startGameTime);
        tag.putDouble("Speed", speedForEngines(poweredEngines));

        // The top deck is derived from real collision shapes before blocks
        // are removed. Restrict horizontal extent to shapes at the top height.
        double top = Double.NEGATIVE_INFINITY;
        for (AABB shape : carriedShapes) top = Math.max(top, shape.maxY);
        if (Double.isFinite(top)) {
            double minX = Double.POSITIVE_INFINITY, minZ = Double.POSITIVE_INFINITY;
            double maxX = Double.NEGATIVE_INFINITY, maxZ = Double.NEGATIVE_INFINITY;
            for (AABB shape : carriedShapes) {
                if (Math.abs(shape.maxY - top) > 1.0E-4) continue;
                minX = Math.min(minX, shape.minX); maxX = Math.max(maxX, shape.maxX);
                minZ = Math.min(minZ, shape.minZ); maxZ = Math.max(maxZ, shape.maxZ);
            }
            if (maxX > minX && maxZ > minZ) {
                tag.putBoolean("HasDeck", true);
                tag.putDouble("DeckTop", top);
                tag.putDouble("DeckMinX", minX);
                tag.putDouble("DeckMaxX", maxX);
                tag.putDouble("DeckMinZ", minZ);
                tag.putDouble("DeckMaxZ", maxZ);
            }
        }
        entityData.set(DATA_MOTION, tag);
    }

    /** Last exact fractional distance published by the server. */
    private double confirmedDistance() {
        double value = Double.longBitsToDouble(entityData.get(DATA_EXACT_DISTANCE));
        return Double.isFinite(value) && value >= 0.0D ? value : 0.0D;
    }

    private void publishExactDistance() {
        entityData.set(DATA_EXACT_DISTANCE, Double.doubleToRawLongBits(distanceExact));
    }

    /** A burst of server ticks can put the confirmed deck several blocks ahead
     * of the local interpolation. Recover only the excess lag, not the normal
     * one-tick prediction window. The client rider must move in the same frame
     * BEFORE vanilla processes its movement packet; never snap a deck alone
     * underneath a rider. This is purely local presentation/physics state. */
    public Vec3 getClientRecoveryShift() {
        if (!level().isClientSide || !clientMotionReady || entityData.get(DATA_STOPPED))
            return Vec3.ZERO;
        CompoundTag motion = entityData.get(DATA_MOTION);
        if (!motion.contains("Origin", Tag.TAG_LONG)) return Vec3.ZERO;
        double speed = getMovementSpeedPerTick();
        double lag = confirmedDistance() - clientDistance;
        // Ignore normal packet jitter. Limit a single recovery so that it
        // cannot become an unbounded movement packet after a long stall.
        if (!Double.isFinite(lag) || !Double.isFinite(speed) || speed <= 0.0D
                || lag <= Math.max(0.50D, speed * 2.0D + 0.05D)) return Vec3.ZERO;
        double distance = Math.min(3.0D, lag - speed);
        Direction facing = Direction.from3DDataValue(motion.getInt("Direction"));
        return new Vec3(facing.getStepX() * distance, facing.getStepY() * distance,
                facing.getStepZ() * distance);
    }

    /** Called only by the local rider after checking the swept world path. */
    public void applyClientRecoveryShift(Vec3 shift) {
        if (!level().isClientSide || !clientMotionReady || entityData.get(DATA_STOPPED)) return;
        double distance = shift.length();
        if (!Double.isFinite(distance) || distance <= 0.0D || distance > 3.000001D) return;
        // Translate both ends of the interpolation. Keep the already planned
        // normal step and do not replay the recovered offset in ClientTick.Post.
        clientPreviousDistance += distance;
        clientDistance += distance;
        clientNextDistance += distance;
    }

    /** Advance once per local entity tick, never once per render or world-time packet.
     * During a server stall, stop at most one movement tick ahead of confirmation.
     * Catch up gradually after batched packets instead of teleporting the deck.
     */
    private void tickClientMotion() {
        CompoundTag motion = entityData.get(DATA_MOTION);
        if (!motion.contains("Origin", Tag.TAG_LONG)) return;
        double confirmed = confirmedDistance();
        double speed = getMovementSpeedPerTick();
        if (entityData.get(DATA_STOPPED)) {
            clientMotionReady = true;
            clientPreviousDistance = clientDistance = clientNextDistance = confirmed;
            return;
        }
        if (!clientMotionReady) {
            clientMotionReady = true;
            clientPreviousDistance = clientDistance = confirmed;
            clientNextDistance = confirmed + speed;
            return;
        }
        // Finish the exact interpolation drawn in the previous frame. Do not
        // jump at tick boundaries when a batch of server packets arrives.
        clientPreviousDistance = clientDistance;
        clientDistance = clientNextDistance;
        double limit = confirmed + speed;
        double catchUp = Math.min(0.12D, Math.max(0.0D, confirmed - clientDistance - speed) * 0.25D);
        double step = Math.min(0.51D, speed + catchUp);
        clientNextDistance = clientDistance + Math.min(step, Math.max(0.0D, limit - clientDistance));
    }

    /** Render and physics share the same local tick anchor at partialTick=0.
     * Positive fractions interpolate to the next tick, negative to the last. */
    public Vec3 getSmoothRenderPosition(float partialTick) {
        CompoundTag motion = entityData.get(DATA_MOTION);
        if (!motion.contains("Origin", Tag.TAG_LONG)) return position();
        BlockPos base = BlockPos.of(motion.getLong("Origin"));
        Direction facing = Direction.from3DDataValue(motion.getInt("Direction"));
        double blocksTravelled = confirmedDistance();
        if (level().isClientSide && clientMotionReady && !entityData.get(DATA_STOPPED)) {
            if (partialTick < 0.0F) {
                blocksTravelled = Mth.lerp(Mth.clamp(partialTick + 1.0F, 0.0F, 1.0F),
                        clientPreviousDistance, clientDistance);
            } else {
                blocksTravelled = Mth.lerp(Mth.clamp(partialTick, 0.0F, 1.0F),
                        clientDistance, clientNextDistance);
            }
        }
        return new Vec3(base.getX() + facing.getStepX() * blocksTravelled,
                base.getY() + facing.getStepY() * blocksTravelled,
                base.getZ() + facing.getStepZ() * blocksTravelled);
    }

    private void readServerBlocks() {
        CompoundTag packed = getPackedBlocks();
        if (level().isClientSide) {
            if (clientBlocksVersion == packed) return;
            clientBlocksVersion = packed;
            serverBlocks.clear(); carriedShapes.clear(); carriedStairShapes.clear(); carriedBounds=null;
            CompoundTag motion=entityData.get(DATA_MOTION);
            if(motion.contains("Origin",Tag.TAG_LONG)) origin=BlockPos.of(motion.getLong("Origin"));
        } else if (!serverBlocks.isEmpty()) return;
        ListTag entries = packed.getList("Entries", Tag.TAG_COMPOUND);
        for (int i = 0; i < entries.size(); i++) {
            CompoundTag tag = entries.getCompound(i);
            BlockPos relative = new BlockPos(tag.getInt("X"), tag.getInt("Y"), tag.getInt("Z"));
            BlockState state = NbtUtils.readBlockState(
                    level().registryAccess().lookupOrThrow(Registries.BLOCK),
                    tag.getCompound("State"));
            serverBlocks.put(relative, state);
        }
        if (carriedShapes.isEmpty()) {
            // Backward compatibility for worlds saved with Movement Stage 3.
            for (Map.Entry<BlockPos, BlockState> entry : serverBlocks.entrySet()) {
                BlockPos worldPos = origin.offset(entry.getKey());
                entry.getValue().getCollisionShape(level(), worldPos).toAabbs()
                        .forEach(box -> {
                            AABB local = box.move(entry.getKey().getX(),
                                    entry.getKey().getY(), entry.getKey().getZ());
                            carriedShapes.add(local);
                            if (entry.getValue().getBlock() instanceof StairBlock)
                                carriedStairShapes.add(local);
                        });
            }
        }
        rebuildCarriedBounds();
    }

    @Override
    public void tick() {
        super.tick();
        // Collision must exist on BOTH logical sides: without a client-side
        // deck, local input/gravity predict falling and server corrections jerk.
        if (level().isClientSide) {
            tickClientMotion();
            refreshDeckBoundingBox();
            updateCrystalsOnClient();
            updateAttachedOnClient();
            return;
        }
        if (!(level() instanceof ServerLevel server)) return;
        readServerBlocks();
        if (serverBlocks.isEmpty()) {
            discard();
            return;
        }
        if (failedTakeoffRecoveryLock) { sableCollision.clear(); return; } // manual recovery only
        if (fieldMachines == null) fieldMachines=FloataterFieldBridge.machines(serverBlocks);
        boolean recordChanged = FloataterMovingDecor.tickRecords(server,serverBlockEntities);
        if (visualsNeedPublish || recordChanged) {visualsNeedPublish=false;publishBlocks();}

        // A loaded chunk/entity may have been absent for many world ticks.
        // Base the client animation clock on real motion, not chunk-unloaded time.
        if (rebaseClockAfterLoad) {
            startGameTime = server.getGameTime() - elapsedTicks;
            syncMotionDescription();
            rebaseClockAfterLoad = false;
        }

        // The persisted emergency flag is also a movement interlock. This
        // protects saved carriers and a removal interrupted by an exception.
        if (emergencyLandingRequested && !waitingForRestore) {
            waitingForRestore = true;
            stopRequested = true;
            publishExactDistance();
            entityData.set(DATA_STOPPED, true);
        }
        if (waitingForRestore) {
            sableCollision.update(this, serverBlocks, position(), position());
            updateCrystalsOnServer(server, position());
            updateAttachedOnServer(server, position());
            if (server.getGameTime() >= retryBlockEntitiesAtGameTime)
                attemptRestoreAtStop(server);
            return;
        }
        if (stopRequested && isAtWholeBlock(distanceExact)) {
            stopAndRestore(server);
            return;
        }

        Vec3 oldCarrierPosition = position();
        boolean blocked = false;

        // Stage 17: move continuously at the actual engine speed. The old
        // 0.1-block stepping pattern made 0.08/tick alternate between moving
        // and waiting, causing visible jitter with many motors.
        // Each next integer destination is verified BEFORE entering its segment.
        double remaining = speedForEngines(poweredEngines);
        final double epsilon = 1.0E-8D;
        while (remaining > epsilon) {
            if (distanceExact >= Integer.MAX_VALUE / 10.0D - 4.0D) {
                blocked = true;
                break;
            }
            int whole = (int)Math.floor(distanceExact + epsilon);
            if (distanceExact < whole) distanceExact = whole;
            // The next segment's target must be empty. Check again after a
            // destination changed during flight, rather than trusting takeoff.
            if (!canRestore(server, origin.relative(direction, whole + 1))) {
                blocked = true;
                break;
            }
            double untilBoundary = whole + 1.0D - distanceExact;
            double advance = Math.min(remaining, untilBoundary);
            distanceExact += advance;
            remaining -= advance;
            if (isAtWholeBlock(distanceExact)) {
                distanceExact = Math.rint(distanceExact);
                int completed = (int)distanceExact;
                entityData.set(DATA_COMPLETED_BLOCKS, completed);
                if (stopRequested) {
                    blocked = true;
                    break;
                }
                // Recheck at the destination: a block may have appeared after
                // the initial segment check within the same tick.
                if (!canRestore(server, origin.relative(direction, completed))) {
                    blocked = true;
                    break;
                }
            }
        }
        distanceTenths = (int)Math.floor(distanceExact * TICKS_PER_BLOCK + epsilon);
        pendingSubsteps = 0.0D; // ignored; retained for old save compatibility
        publishExactDistance();

        elapsedTicks++;
        double distance = distanceExact;
        setPos(origin.getX() + direction.getStepX() * distance,
                origin.getY() + direction.getStepY() * distance,
                origin.getZ() + direction.getStepZ() * distance);
        refreshDeckBoundingBox();
        FloataterRiderSupport.moveStandingEntities(server, this, carriedShapes,
                oldCarrierPosition, position());
        updateCrystalsOnServer(server, position());
        updateAttachedOnServer(server, position());
        if (!blocked && FloataterFieldBridge.tick(server,getUUID(),position(),serverBlocks,fieldMachines)) publishBlocks();
        sableCollision.update(this, serverBlocks, oldCarrierPosition, position());

        if (blocked) {
            // A boundary is always an integer position. If the space became
            // occupied, stopAndRestore uses its existing one-block rollback.
            stopAndRestore(server);
        }
    }

    private static boolean isAtWholeBlock(double distance) {
        return Math.abs(distance - Math.rint(distance)) < 1.0E-8D;
    }

    private boolean canRestore(ServerLevel server, BlockPos anchor) {
        return landingObstruction(server, anchor) == null;
    }

    /** Null means every cell is loaded, empty and unclaimed. Never overwrite terrain. */
    private String landingObstruction(ServerLevel server, BlockPos anchor) {
        Set<BlockPos> destinations = new HashSet<>();
        for (BlockPos offset : serverBlocks.keySet()) {
            BlockPos pos = anchor.offset(offset);
            if (server.isOutsideBuildHeight(pos)) return "outside build height at " + pos;
            if (!server.hasChunkAt(pos)) return "unloaded chunk at " + pos;
            if (!server.getWorldBorder().isWithinBounds(pos)) return "world border at " + pos;
            BlockState actual = server.getBlockState(pos);
            if (!actual.isAir()) return "occupied at " + pos + ": " + actual;
            destinations.add(pos);
        }
        return FloataterConflictResolver.isMovingCarrierInCells(server, this, destinations)
                ? "another moving structure occupies destination" : null;
    }

    private void stopAndRestore(ServerLevel server) {
        waitingForRestore = true;
        stopRequested = true;
        // The stopped render/collision position must be the same fractional
        // anchor as the server, not the floor of distanceExact.
        publishExactDistance();
        entityData.set(DATA_STOPPED, true);
        FloataterFieldBridge.clear(server,getUUID());
        attemptRestoreAtStop(server);
    }

    private void attemptRestoreAtStop(ServerLevel server) {
        if (restorationInProgress || landingCompleted || failedTakeoffRecoveryLock) return;
        int blocksMoved = (int)Math.floor(distanceExact + 1.0E-8D);
        // Prefer normal landing. If blocked, try the other end of the current
        // segment and the last completed cell. An explicit emergency removal
        // may also settle one cell forward from an integer anchor.
        Set<Integer> candidates = new java.util.LinkedHashSet<>();
        candidates.add(blocksMoved);
        if (!isAtWholeBlock(distanceExact) || emergencyLandingRequested) candidates.add(blocksMoved + 1);
        if (blocksMoved > 0) candidates.add(blocksMoved - 1);
        StringBuilder failures = new StringBuilder();
        for (int candidate : candidates) {
            BlockPos target = origin.relative(direction, candidate);
            String failure = landingObstruction(server, target);
            if (failure != null) {
                if (!failures.isEmpty()) failures.append("; ");
                failures.append(target).append(": ").append(failure);
                continue;
            }
            restorationInProgress = true;
            try {
                restore(server, target);
            } finally {
                restorationInProgress = false;
            }
            // A failed transactional write or invalid BE is not a reason to
            // try another position immediately; restore controls its own retry.
            return;
        }
        // Do not scan large blocked builds every tick. No chunk forcing and no
        // destructive fallback. Retain the complete saved cargo until clear.
        retryBlockEntitiesAtGameTime = server.getGameTime() + 20L;
        long now = server.getGameTime();
        if (lastEmergencyWarningGameTime == Long.MIN_VALUE || now - lastEmergencyWarningGameTime >= 200L) {
            lastEmergencyWarningGameTime = now;
            com.maksimys.neeblocks.NeeblocksMod.LOGGER.warn(
                    "Floatater {} landing blocked ({} blocks, emergency={}): {}. Cargo retained; retrying in 20 ticks.",
                    getUUID(), serverBlocks.size(), emergencyLandingRequested, failures.toString());
        }
    }

    /**
     * Server-authoritative interaction with a carried redstone control. The original
     * world block is absent during flight, so ordinary block-use packets
     * cannot reach it. The network handler identifies the moving carrier
     * and relative position instead.
     */
    public void interactWithLever(ServerPlayer player, BlockPos relative, boolean breakLever, Vec3 localEye, Vec3 look) {
        if (!(level() instanceof ServerLevel server) || waitingForRestore || failedTakeoffRecoveryLock || !isAlive()) return;
        readServerBlocks();
        BlockState state = serverBlocks.get(relative);
        boolean isLever = state != null && state.getBlock() instanceof LeverBlock;
        boolean isButton = state != null && state.getBlock() instanceof ButtonBlock;
        boolean isPlate = state != null && state.getBlock() instanceof BasePressurePlateBlock;
        boolean isRedstoneTorch = state != null && (state.is(Blocks.REDSTONE_TORCH)
                || state.is(Blocks.REDSTONE_WALL_TORCH));
        boolean isRedstoneBlock = state != null && state.is(Blocks.REDSTONE_BLOCK);
        boolean isWire = state != null && state.is(Blocks.REDSTONE_WIRE);
        boolean isDecor = state != null && FloataterMovingDecor.supports(state);
        if (!isLever && !isButton && !isPlate && !isRedstoneTorch && !isRedstoneBlock && !isWire && !isDecor) return;
        if (isWire && !breakLever) return;
        if (player.isSpectator() || !player.mayBuild() || !player.isAlive()) return;

        // The server must validate real line of sight, not just a reported
        // carrier ID and the direction of the player's camera.
        Vec3 center = position().add(relative.getX() + .5, relative.getY() + .5,
                relative.getZ() + .5);
        if (player.getEyePosition().distanceToSqr(center) > 36.0D) return;
        if (!canSeeMovingControl(server, player, relative,localEye,look)) {
            return;
        }
        if (!server.mayInteract(player, BlockPos.containing(center))) return;
        if (isDecor) {
            if (!breakLever && FloataterMovingDecor.use(this, server, player, relative, state,
                    serverBlocks, serverBlockEntities, center)) {
                if(state.getBlock() instanceof net.minecraft.world.level.block.CandleBlock) updateCargoShape(relative,state,serverBlocks.get(relative));
                publishBlocks();
            }
            return;
        }

        if (breakLever || isRedstoneTorch || isRedstoneBlock) {
            // Torches/redstone blocks cannot be switched off in flight;
            // either click removes them. A lever, button or pressure plate
            // is removed on attack. Drop the captured block's own item so
            // weighted / blackstone / wood variants remain intact.
            serverBlocks.remove(relative);
            updateCargoShape(relative,state,null);
            if (!player.getAbilities().instabuild) {
                Block.popResource(server, BlockPos.containing(center),
                        isWire ? new ItemStack(net.minecraft.world.item.Items.REDSTONE)
                                : new ItemStack(isRedstoneTorch ? Blocks.REDSTONE_TORCH : state.getBlock()));
            }
            stopRequested = true;
        } else if (isPlate) {
            // During flight the plate is stored as a BlockState, not a live
            // world block, so vanilla entityInside/ticks cannot recalculate
            // its signal. Allow a deliberate right click to release it and
            // request a stop. Ordinary and weighted plates differ in property.
            serverBlocks.put(relative, unpowerPressurePlate(state));
            stopRequested = true;
        } else if (isButton) {
            // A moving button cannot run vanilla scheduled block ticks, because
            // its world cell is temporarily air. Treat a right click as a press
            // requesting a stop; its POWERED state is reset before landing.
            serverBlocks.put(relative, state.setValue(ButtonBlock.POWERED, true));
            stopRequested = true;
        } else {
            boolean oldPower = state.getValue(LeverBlock.POWERED);
            serverBlocks.put(relative, state.setValue(LeverBlock.POWERED, !oldPower));
            if (oldPower && !FloataterFieldBridge.dedicatedLever(relative,serverBlocks,fieldMachines)) stopRequested = true;
        }
        publishBlocks();
    }

    /** Raycast water bottles against the carried geometry, not the tiny anchor.
     * Server only; this does not change ordinary entity/player collisions. */
    public Vec3 clipWaterBottle(Vec3 start, Vec3 end) {
        if (!(level() instanceof ServerLevel) || !isAlive() || landingCompleted || failedTakeoffRecoveryLock) return null;
        readServerBlocks();
        AABB region = new AABB(start, end).inflate(0.001D);
        Vec3 nearest = null;
        double best = Double.POSITIVE_INFINITY;
        for (var shape : getMovingCollisionShapes(region)) {
            for (AABB box : shape.toAabbs()) {
                Vec3 contact = box.contains(start) ? start : box.clip(start, end).orElse(null);
                if (contact != null && start.distanceToSqr(contact) < best) {
                    nearest = contact;
                    best = start.distanceToSqr(contact);
                }
            }
        }
        // Include candle outlines explicitly even if a candle has an empty
        // collision shape. Restrict lookups to cells touched by this short ray.
        Vec3 anchor = position();
        AABB local = region.move(-anchor.x, -anchor.y, -anchor.z);
        int x0=Mth.floor(local.minX), x1=Mth.floor(local.maxX);
        int y0=Mth.floor(local.minY), y1=Mth.floor(local.maxY);
        int z0=Mth.floor(local.minZ), z1=Mth.floor(local.maxZ);
        long volume=(long)(x1-x0+1)*(y1-y0+1)*(z1-z0+1);
        if (volume > 0 && volume <= 512L) {
            for (BlockPos p : BlockPos.betweenClosed(x0,y0,z0,x1,y1,z1)) {
                BlockState state=serverBlocks.get(p);
                if (state==null || !(state.getBlock() instanceof net.minecraft.world.level.block.CandleBlock)) continue;
                var outline=state.getShape(net.minecraft.world.level.EmptyBlockGetter.INSTANCE,p,
                        net.minecraft.world.phys.shapes.CollisionContext.empty());
                for (AABB part : outline.toAabbs()) {
                    AABB box=part.move(anchor.x+p.getX(),anchor.y+p.getY(),anchor.z+p.getZ());
                    Vec3 contact=box.contains(start)?start:box.clip(start,end).orElse(null);
                    if (contact!=null && start.distanceToSqr(contact)<best) {
                        nearest=contact;
                        best=start.distanceToSqr(contact);
                    }
                }
            }
        }
        return nearest;
    }

    public void extinguishMovingCandles(Vec3 impact){
        if(!(level() instanceof ServerLevel server)||!isAlive()||landingCompleted||failedTakeoffRecoveryLock)return;
        readServerBlocks();boolean changed=false;
        for(var e:serverBlocks.entrySet()){
            BlockState state=e.getValue();
            if(!FloataterMovingDecor.isLitCandle(state))continue;
            BlockPos p=e.getKey(); Vec3 base=position().add(p.getX(),p.getY(),p.getZ());
            if (!FloataterMovingDecor.splashHits(state,base,impact)) continue;
            e.setValue(state.setValue(net.minecraft.world.level.block.CandleBlock.LIT,false)); changed=true;
            FloataterMovingDecor.extinguishEffects(server,state,base);
        }
        if(changed)publishBlocks();
    }

    private void updateCargoShape(BlockPos relative,BlockState oldState,BlockState nextState) {
        BlockPos oldPos=origin.offset(relative);
        for(AABB box:oldState.getCollisionShape(level(),oldPos).toAabbs()){
            AABB local=box.move(relative); carriedShapes.remove(local); carriedStairShapes.remove(local);
        }
        if(nextState!=null)for(AABB box:nextState.getCollisionShape(level(),oldPos).toAabbs())carriedShapes.add(box.move(relative));
        rebuildCarriedBounds();
    }

    /** Remove a pressure plate's transient power without changing its type or
     *  any other properties. This applies to ordinary AND weighted plates. */
    private static BlockState unpowerPressurePlate(BlockState state) {
        if (state.hasProperty(BlockStateProperties.POWERED)) {
            return state.setValue(BlockStateProperties.POWERED, false);
        }
        if (state.hasProperty(BlockStateProperties.POWER)) {
            return state.setValue(BlockStateProperties.POWER, 0);
        }
        return state;
    }

    /** Authoritative ray validation for controls on a fractional-position carrier.
     * Tests vanilla stationary blocks AND other cargo blocks, while excluding the
     * control itself from the latter test. Called only on control packets. */
    private boolean canSeeMovingControl(ServerLevel server, ServerPlayer player, BlockPos control,
                                        Vec3 requestedEye, Vec3 requestedLook) {
        BlockState state = serverBlocks.get(control);
        if (state == null) return false;
        Vec3 anchor = position(), actualEye = player.getEyePosition();
        Vec3 actualLocalEye = actualEye.subtract(anchor), actualLook = player.getLookAngle();

        // Prefer the click in the player's carrier-local frame. The player's
        // movement packet can precede their post-tick carry and the carrier
        // can advance again before processing this click. Do not trust an
        // arbitrary remote origin: allow a small bounded timing discrepancy.
        Vec3 eyeLocal = actualLocalEye, look = actualLook;
        if (FloataterControlTarget.finite(requestedEye) && FloataterControlTarget.finite(requestedLook)
                && requestedEye.distanceToSqr(actualLocalEye) <= 1.75D*1.75D
                && requestedLook.lengthSqr() >= .99D && requestedLook.lengthSqr() <= 1.01D
                && requestedLook.dot(actualLook) >= .5D) {
            eyeLocal = requestedEye;
            look = requestedLook.normalize();
        }
        if (validateControlRay(server,player,control,state,anchor,actualEye,eyeLocal,look)) return true;
        // Fallback when server rotation/position already matches the click.
        if (!eyeLocal.equals(actualLocalEye) || !look.equals(actualLook))
            return validateControlRay(server,player,control,state,anchor,actualEye,actualLocalEye,actualLook);
        return false;
    }

    private boolean validateControlRay(ServerLevel server,ServerPlayer player,BlockPos control,BlockState state,
                                       Vec3 anchor,Vec3 actualEye,Vec3 eyeLocal,Vec3 look) {
        Vec3 hitLocal = FloataterControlTarget.hit(control,state,eyeLocal,eyeLocal.add(look.scale(6.0D)));
        if (hitLocal == null) return false;
        double localDistance = eyeLocal.distanceToSqr(hitLocal);
        Vec3 contact = anchor.add(hitLocal);
        double actualDistance = actualEye.distanceToSqr(contact);
        if (actualDistance > 36.0D || localDistance > 36.0D) return false;
        // Always check stationary blocks from the actual server eye; no
        // client-provided anchor can bypass a world wall or extend reach.
        var stationaryHit = server.clip(new net.minecraft.world.level.ClipContext(actualEye,contact,
                net.minecraft.world.level.ClipContext.Block.COLLIDER,
                net.minecraft.world.level.ClipContext.Fluid.NONE,player));
        if (stationaryHit.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK
                && actualEye.distanceToSqr(stationaryHit.getLocation()) + 1.0E-5D < actualDistance) return false;
        AABB rayRegion = new AABB(eyeLocal,hitLocal).inflate(1.0D);
        for (Map.Entry<BlockPos,BlockState> entry : serverBlocks.entrySet()) {
            BlockPos at = entry.getKey();
            if (at.equals(control) || !new AABB(at).intersects(rayRegion)) continue;
            for (AABB shape : entry.getValue().getCollisionShape(server,origin.offset(at)).toAabbs()) {
                AABB box = shape.move(at);
                Vec3 blockHit = box.clip(eyeLocal,hitLocal).orElse(null);
                if (blockHit != null && eyeLocal.distanceToSqr(blockHit) + 1.0E-5D < localDistance) return false;
            }
        }
        return true;
    }

    /** Banner patterns are public world decorations. Transmit ONLY their
     *  pattern list, not the full server-only Block Entity snapshot. This
     *  keeps custom banners visible while moving without leaking inventories,
     *  custom names or unrelated private NBT into SynchedEntityData. */
    private void copyPublicBannerPatterns(CompoundTag packed, BlockPos relative,
                                          BlockState state) {
        if (!(state.getBlock() instanceof net.minecraft.world.level.block.AbstractBannerBlock)) return;
        CompoundTag saved = serverBlockEntities.get(relative);
        if (saved == null) return;
        if (saved.contains("patterns", Tag.TAG_LIST)) {
            packed.put("BannerPatterns", saved.get("patterns").copy());
        } else if (saved.contains("Patterns", Tag.TAG_LIST)) {
            packed.put("BannerPatterns", saved.get("Patterns").copy());
        }
    }

    private record SignSession(java.util.UUID player, java.util.UUID ticket, boolean front, long expires, boolean pending) {}
    private final Map<BlockPos, SignSession> signSessions = new java.util.HashMap<>();
    private boolean signReach(ServerPlayer player, BlockPos relative) {
        if (!isAlive() || waitingForRestore || failedTakeoffRecoveryLock || player.level()!=level()
                || !player.isAlive() || player.isSpectator() || !player.mayBuild()) return false;
        Vec3 center=position().add(relative.getX()+.5,relative.getY()+.5,relative.getZ()+.5);
        return player.getEyePosition().distanceToSqr(center)<=36
                && ((ServerLevel)level()).mayInteract(player,BlockPos.containing(center));
    }
    boolean signBusy(BlockPos relative, ServerPlayer player) {
        SignSession session=signSessions.get(relative);
        if(session==null)return false;
        ServerPlayer editor=player.serverLevel().getServer().getPlayerList().getPlayer(session.player());
        if(session.expires()<level().getGameTime() || editor==null || !signReach(editor,relative)) {
            signSessions.remove(relative); return false;
        }
        return session.pending() || !session.player().equals(player.getUUID());
    }
    void clearSignEdit(BlockPos relative){signSessions.remove(relative);}
    void openSignEdit(ServerPlayer player,BlockPos relative,boolean front,net.minecraft.world.level.block.entity.SignBlockEntity sign){
        if(!signReach(player,relative)||signBusy(relative,player))return;
        var ticket=java.util.UUID.randomUUID();
        signSessions.put(relative,new SignSession(player.getUUID(),ticket,front,level().getGameTime()+6000,false));
        CompoundTag visual = new CompoundTag();
        copyPublicSign(visual,relative,serverBlocks.get(relative));
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,new FloataterSignPayload.Open(
                getId(),getUUID(),relative,ticket,front,visual.getCompound("SignVisual")));
    }
    void saveSignEdit(ServerPlayer player,FloataterSignPayload.Save msg){
        var relative=msg.relative(); var session=signSessions.get(relative);
        if(session==null||session.pending()||!session.player().equals(player.getUUID())||!session.ticket().equals(msg.ticket())
                ||session.expires()<level().getGameTime()||!signReach(player,relative))return;
        var pending=new SignSession(session.player(),session.ticket(),session.front(),session.expires(),true);
        signSessions.put(relative,pending);
        ServerLevel server=player.serverLevel();
        var lines=msg.lines().stream().map(line->{StringBuilder b=new StringBuilder();line.codePoints().filter(c->!Character.isISOControl(c)&&c!=167).forEach(b::appendCodePoint);return b.toString();}).toList();
        player.getTextFilter().processMessageBundle(lines).whenComplete((filtered,error)->server.getServer().execute(()->{
            if(signSessions.get(relative)!=pending)return;
            signSessions.remove(relative);
            if(error!=null||filtered==null||filtered.size()!=4||!signReach(player,relative)||pending.expires()<level().getGameTime()
                    ||server.getServer().getPlayerList().getPlayer(player.getUUID())!=player)return;
            BlockState state=serverBlocks.get(relative); CompoundTag data=serverBlockEntities.get(relative);
            if(state==null||data==null)return;
            var sign=FloataterMovingDecor.detached(server,relative,state,data);
            if(!FloataterMovingDecor.editable(sign,pending.front()))return;
            var text=sign.getText(pending.front());
            for(int i=0;i<4;i++){
                var line=filtered.get(i); var style=text.getMessage(i,player.isTextFilteringEnabled()).getStyle();
                var raw=net.minecraft.network.chat.Component.literal(player.isTextFilteringEnabled()?line.filteredOrEmpty():line.raw()).withStyle(style);
                var safe=net.minecraft.network.chat.Component.literal(line.filteredOrEmpty()).withStyle(style);
                text=text.setMessage(i,raw,safe);
            }
            if(FloataterMovingDecor.writeText(server,data,pending.front(),text))publishBlocks();
        }));
    }
    private void copyPublicRecord(CompoundTag packed,BlockPos relative,BlockState state){
        if(!state.is(Blocks.JUKEBOX))return;
        CompoundTag data=serverBlockEntities.get(relative);
        if(data==null||!data.contains(FloataterMovingDecor.PLAY))return;
        CompoundTag play=data.getCompound(FloataterMovingDecor.PLAY);
        if(!play.hasUUID("Serial"))return;
        packed.putUUID("RecordSerial",play.getUUID("Serial")); packed.putString("RecordSound",play.getString("Sound"));
    }

    private void copyPublicSign(CompoundTag packed, BlockPos relative, BlockState state) {
        if (!(state.getBlock() instanceof net.minecraft.world.level.block.SignBlock)) return;
        CompoundTag saved = serverBlockEntities.get(relative);
        if (saved == null) return;
        CompoundTag visual = new CompoundTag();
        for (String key : new String[]{"front_text", "back_text", "is_waxed"}) {
            if (saved.contains(key)) visual.put(key, saved.get(key).copy());
        }
        packed.put("SignVisual", visual);
    }

    /** Only public cosmetic block states, never the stored inventory or network data. */
    private void copyCreateVisual(CompoundTag packed, BlockPos relative, BlockState state) {
        var blockId = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        boolean wheel = blockId.toString().equals("offroad:wheel_mount");
        if (!wheel && !blockId.getNamespace().equals("create")) return;
        CompoundTag saved=serverBlockEntities.get(relative);
        if (saved==null) return;
        CompoundTag cosmetic=new CompoundTag();
        for (String key : new String[]{"Material", "Bracket"}) {
            if (!saved.contains(key,Tag.TAG_COMPOUND)) continue;
            try {
                BlockState material=NbtUtils.readBlockState(level().registryAccess().lookupOrThrow(Registries.BLOCK),saved.getCompound(key));
                cosmetic.put(key,NbtUtils.writeBlockState(material));
            } catch (RuntimeException ignored) { /* invalid optional visual */ }
        }
        if (wheel && saved.contains("CurrentStack", Tag.TAG_COMPOUND)) {
            // The one visibly mounted tire is public geometry, not an inventory dump.
            // Send only its registered item ID; the client draws this public geometry separately.
            CompoundTag stack = saved.getCompound("CurrentStack");
            // Do not decode arbitrary item components just to identify a visible tire.
            // The original complete item NBT remains in the server-only snapshot.
            String itemId = stack.getString("id");
            if (Set.of("offroad:small_tire", "offroad:tire", "offroad:large_tire", "offroad:monstrous_tire").contains(itemId))
                cosmetic.putString("TireItem", itemId);
        }
        if (!cosmetic.isEmpty()) packed.put("CreateVisual",cosmetic);
    }

    private void publishBlocks() {
        ListTag entries = new ListTag();
        for (Map.Entry<BlockPos, BlockState> entry : serverBlocks.entrySet()) {
            BlockPos relative = entry.getKey();
            CompoundTag value = new CompoundTag();
            value.putInt("X", relative.getX());
            value.putInt("Y", relative.getY());
            value.putInt("Z", relative.getZ());
            value.put("State", NbtUtils.writeBlockState(entry.getValue()));
            copyPublicBannerPatterns(value, relative, entry.getValue());
            copyPublicSign(value, relative, entry.getValue());
            copyPublicRecord(value, relative, entry.getValue());
            copyCreateVisual(value, relative, entry.getValue());
            entries.add(value);
        }
        CompoundTag packed = new CompoundTag();
        packed.put("Entries", entries);
        entityData.set(DATA_BLOCKS, packed);
    }

    private static boolean isFragileAttachment(BlockState state) {
        // Decor has to be placed after the structural blocks it attaches to.
        // Nylium is itself a supporting full block, so place it first.
        return (com.maksimys.neeblocks.block.ShiftcoreBlock.isMovablePlantOrDecoration(state)
                    && !state.is(Blocks.CRIMSON_NYLIUM) && !state.is(Blocks.WARPED_NYLIUM)
                    && !state.is(Blocks.SCULK_CATALYST))
                || state.getBlock() instanceof LeverBlock
                || state.getBlock() instanceof FlowerPotBlock
                || state.getBlock() instanceof CropBlock
                || state.getBlock() instanceof NetherWartBlock
                || state.getBlock() instanceof ButtonBlock
                || state.getBlock() instanceof BasePressurePlateBlock
                || state.is(Blocks.REDSTONE_WIRE)
                || state.is(Blocks.TRIPWIRE) || state.is(Blocks.TRIPWIRE_HOOK)
                || state.is(Blocks.RAIL) || state.is(Blocks.POWERED_RAIL)
                || state.is(Blocks.DETECTOR_RAIL) || state.is(Blocks.ACTIVATOR_RAIL)
                || (FloataterModdedBlockSupport.isModded(state)
                    && state.getBlock() instanceof net.minecraft.world.level.block.BaseRailBlock)
                || state.is(Blocks.REDSTONE_TORCH)
                || state.is(Blocks.REDSTONE_WALL_TORCH)
                || state.is(Blocks.TORCH)
                || state.is(Blocks.WALL_TORCH)
                || state.is(Blocks.REPEATER)
                || state.is(Blocks.COMPARATOR)
                || state.is(Blocks.NETHER_PORTAL)
                || state.is(Blocks.LANTERN) || state.is(Blocks.SOUL_LANTERN)
                || state.getBlock() instanceof LadderBlock
                || state.getBlock() instanceof FenceGateBlock
                || state.getBlock() instanceof DoorBlock
                || state.getBlock() instanceof BedBlock;
    }

    private static boolean isSecondHalf(BlockState state) {
        return (com.maksimys.neeblocks.block.ShiftcoreBlock.isMovableDoublePlant(state)
                    && state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF)
                            == DoubleBlockHalf.UPPER)
                || state.getBlock() instanceof DoorBlock
                && state.getValue(DoorBlock.HALF) == DoubleBlockHalf.UPPER
                || state.getBlock() instanceof BedBlock
                && state.getValue(BedBlock.PART) == BedPart.HEAD;
    }

    /** State changes caused by vanilla neighbor/redstone logic are not
     *  evidence that another mod replaced our block. Redstone wire recalculates
     *  both POWER and its four connection shapes as supports arrive; the
     *  Floatater engine can also reset its TRIGGERED latch at landing.
     *  All other block states keep the strict equality requirement. */
    private static BlockState resetLandingPower(BlockState state) {
        state = settledSculkState(state);
        if (state.is(Blocks.REDSTONE_WIRE)) return state.setValue(BlockStateProperties.POWER, 0);
        if (state.getBlock() instanceof BasePressurePlateBlock) return unpowerPressurePlate(state);
        if ((state.getBlock() instanceof LeverBlock || state.getBlock() instanceof ButtonBlock
                || state.is(Blocks.REPEATER) || state.is(Blocks.COMPARATOR)
                || state.is(Blocks.TRIPWIRE) || state.is(Blocks.TRIPWIRE_HOOK)
                || state.is(Blocks.DETECTOR_RAIL) || state.is(Blocks.POWERED_RAIL)
                || state.is(Blocks.ACTIVATOR_RAIL)) && state.hasProperty(BlockStateProperties.POWERED)) {
            return state.setValue(BlockStateProperties.POWERED, false);
        }
        return state;
    }

    private static boolean matchesLandingState(BlockState expected, BlockState current) {
        if (expected.equals(current)) return true;
        if (expected.getBlock() != current.getBlock()) return false;
        if (expected.is(Blocks.REDSTONE_WIRE)) return true;
        // Vanilla callbacks may change only transient redstone properties as
        // supports and adjacent sources are removed or restored. Compare all
        // non-transient properties exactly; never accept a different block.
        if ((expected.getBlock() instanceof ButtonBlock || expected.getBlock() instanceof LeverBlock
                || expected.is(Blocks.REPEATER) || expected.is(Blocks.COMPARATOR)
                || expected.is(Blocks.TRIPWIRE) || expected.is(Blocks.TRIPWIRE_HOOK)
                || expected.is(Blocks.DETECTOR_RAIL) || expected.is(Blocks.POWERED_RAIL)
                || expected.is(Blocks.ACTIVATOR_RAIL)) && expected.hasProperty(BlockStateProperties.POWERED)) {
            return expected.setValue(BlockStateProperties.POWERED, current.getValue(BlockStateProperties.POWERED)).equals(current);
        }
        if ((expected.is(Blocks.REDSTONE_TORCH) || expected.is(Blocks.REDSTONE_WALL_TORCH))
                && expected.hasProperty(BlockStateProperties.LIT)) {
            return expected.setValue(BlockStateProperties.LIT, current.getValue(BlockStateProperties.LIT)).equals(current);
        }
        // After landing, nearby entities may immediately update a plate's
        // transient redstone output. Such a change is not a failed placement
        // or a foreign block, just as with redstone dust.
        if (expected.getBlock() instanceof BasePressurePlateBlock) {
            if (expected.hasProperty(BlockStateProperties.POWERED)) {
                return expected.setValue(BlockStateProperties.POWERED,
                        current.getValue(BlockStateProperties.POWERED)).equals(current);
            }
            if (expected.hasProperty(BlockStateProperties.POWER)) {
                return expected.setValue(BlockStateProperties.POWER,
                        current.getValue(BlockStateProperties.POWER)).equals(current);
            }
        }
        if (expected.getBlock() instanceof com.maksimys.neeblocks.block.ShiftcoreBlock) {
            return expected.setValue(com.maksimys.neeblocks.block.ShiftcoreBlock.TRIGGERED,
                    current.getValue(com.maksimys.neeblocks.block.ShiftcoreBlock.TRIGGERED))
                    .equals(current);
        }
        // Redstone Hands machines also recalculate their input latch in
        // onPlace/neighborChanged, even during a staged restore with neighbor
        // updates suppressed. Accept only the transient TRIGGERED change.
        // Keep the block identity and every other property (e.g. FACING)
        // strict for both transaction verification and rollback ownership.
        if (expected.hasProperty(BlockStateProperties.TRIGGERED)
                && current.hasProperty(BlockStateProperties.TRIGGERED)) {
            var id = BuiltInRegistries.BLOCK.getKey(expected.getBlock());
            if (id.getNamespace().equals("redstonehands") && switch (id.getPath()) {
                case "gravity_block", "levitation_block", "pickaxe_block", "place_block" -> true;
                default -> false;
            }) {
                return expected.setValue(BlockStateProperties.TRIGGERED,
                        current.getValue(BlockStateProperties.TRIGGERED)).equals(current);
            }
        }
        return FloataterModdedBlockSupport.matchesTransientState(expected, current);
    }

    /** Verify each placement immediately. Mods may veto or rewrite a setBlock
     * operation. Natural redstone updates must not strand the entire carrier. */
    private static void placeChecked(ServerLevel server, BlockPos pos, BlockState expected,
                                     Map<BlockPos, BlockState> attempted,
                                     Map<BlockPos, BlockEntity> ours) {
        attempted.put(pos.immutable(), expected);
        boolean placed = server.setBlock(pos, expected,
                Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        BlockState current = server.getBlockState(pos);
        if (!placed || !matchesLandingState(expected, current)) {
            throw new IllegalStateException("Floatater restore rejected or changed block at " + pos
                    + " (wanted=" + expected + ", now=" + current + ")");
        }
        BlockEntity created = server.getBlockEntity(pos);
        if (created != null) ours.put(pos.immutable(), created);
    }

    /** Best-effort rollback of only our OWN staged states. Cargo/NBT stays in
     * the carrier. Never replace foreign blocks created by another mod/player. */
    private void rollbackPartialRestore(ServerLevel server, Map<BlockPos, BlockState> attempted,
                                        Map<BlockPos, BlockEntity> ours) {
        List<Map.Entry<BlockPos, BlockState>> reversed = new ArrayList<>(attempted.entrySet());
        java.util.Collections.reverse(reversed);
        for (Map.Entry<BlockPos, BlockState> entry : reversed) {
            BlockPos pos = entry.getKey();
            try {
                BlockState current = server.getBlockState(pos);
                if (!matchesLandingState(entry.getValue(), current)) {
                    if (!current.isAir()) {
                        com.maksimys.neeblocks.NeeblocksMod.LOGGER.error(
                                "Floatater {} rollback kept FOREIGN state {} at {}; cargo remains in carrier",
                                getUUID(), current, pos);
                    }
                    continue;
                }
                BlockEntity currentBE = server.getBlockEntity(pos);
                if (currentBE != null && currentBE != ours.get(pos)) {
                    com.maksimys.neeblocks.NeeblocksMod.LOGGER.error(
                            "Floatater {} rollback kept FOREIGN Block Entity at {}; manual cleanup needed",
                            getUUID(), pos);
                    continue;
                }
                if (currentBE instanceof net.minecraft.world.Container container) {
                    // Avoid vanilla drops: the authoritative items are still
                    // saved in serverBlockEntities, never duplicate them.
                    FloataterBlockEntitySupport.clearForRemoval(currentBE, currentBE.saveWithFullMetadata(server.registryAccess()));
                }
                if (currentBE != null) server.removeBlockEntity(pos);
                boolean removed = server.setBlock(pos, Blocks.AIR.defaultBlockState(),
                        Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE
                        | Block.UPDATE_SUPPRESS_DROPS | Block.UPDATE_MOVE_BY_PISTON);
                if (!removed || !server.getBlockState(pos).isAir()) {
                    com.maksimys.neeblocks.NeeblocksMod.LOGGER.error(
                            "Floatater {} could not roll back staged block at {}. Cargo retained; intervention required.",
                            getUUID(), pos);
                }
            } catch (RuntimeException ex) {
                com.maksimys.neeblocks.NeeblocksMod.LOGGER.error(
                        "Floatater {} rollback failed at {}; cargo kept for manual recovery",
                        getUUID(), pos, ex);
            }
        }
    }

    private void restore(ServerLevel server, BlockPos anchor) {
        // Validate every Block Entity BEFORE changing destination blocks.
        Map<BlockPos, BlockEntity> restoredBEs = FloataterBlockEntitySupport.prepareRestore(
                server, anchor, serverBlocks, serverBlockEntities);
        if (restoredBEs == null) {
            // A malformed BE must never be converted into a default empty chest.
            // Retry occasionally: keeps the whole structure intact and avoids
            // flooding logs with the same exception 20 times per second.
            retryBlockEntitiesAtGameTime = server.getGameTime() + 200L;
            com.maksimys.neeblocks.NeeblocksMod.LOGGER.error(
                    "Floatater {} cannot restore at {} ({} blocks, {} BE snapshots). Cargo is SAFE in the persisted carrier; correct the data/mod issue or restore a backup. Retrying in 200 ticks.",
                    getUUID(), anchor, serverBlocks.size(), serverBlockEntities.size());
            return;
        }
        retryBlockEntitiesAtGameTime = 0L;

        // Put all flying levers in the OFF position on arrival, preventing
        // a still-powered lever from launching the newly restored Floatater
        // again immediately. During flight, interaction can turn it off earlier.
        serverBlocks.replaceAll((relative, rawState) -> {
            BlockState state = resetLandingPower(rawState);
            if (state.getBlock() instanceof com.maksimys.neeblocks.block.ShiftcoreBlock)
                return state.setValue(com.maksimys.neeblocks.block.ShiftcoreBlock.TRIGGERED, true);
            return state;
        });

        for (Map.Entry<BlockPos, BlockState> entry : serverBlocks.entrySet()) {
            if (entry.getValue().getBlock() instanceof com.maksimys.neeblocks.block.ShiftcoreBlock)
                com.maksimys.neeblocks.block.ShiftcoreBlock.suppressLandingRetrigger(
                        server, anchor.offset(entry.getKey()));
        }

        // Restore all supports before attachments and second halves. Do not
        // complete landing unless EVERY block and BE was accepted by the world.
        // In case a mod interferes, remove only the stages we can prove are ours.
        Map<BlockPos, BlockState> attempted = new LinkedHashMap<>();
        Map<BlockPos, BlockEntity> ours = new LinkedHashMap<>();
        try {
            for (Map.Entry<BlockPos, BlockState> entry : serverBlocks.entrySet()) {
                BlockState state = entry.getValue();
                if (!isFragileAttachment(state))
                    placeChecked(server, anchor.offset(entry.getKey()), state, attempted, ours);
            }
            for (Map.Entry<BlockPos, BlockState> entry : serverBlocks.entrySet()) {
                BlockState state = entry.getValue();
                if (isFragileAttachment(state) && !isSecondHalf(state))
                    placeChecked(server, anchor.offset(entry.getKey()), state, attempted, ours);
            }
            for (Map.Entry<BlockPos, BlockState> entry : serverBlocks.entrySet()) {
                BlockState state = entry.getValue();
                if (isSecondHalf(state))
                    placeChecked(server, anchor.offset(entry.getKey()), state, attempted, ours);
            }
            // Replace new default BEs with instances prepared from complete NBT.
            for (Map.Entry<BlockPos, BlockEntity> entry : restoredBEs.entrySet()) {
                if (FloataterModdedBlockSupport.genericEntityType(entry.getValue())) {
                    BlockState actual = server.getBlockState(entry.getKey());
                    BlockState expected = attempted.get(entry.getKey());
                    if (expected == null || !matchesLandingState(expected, actual)
                            || !entry.getValue().getType().isValid(actual)) {
                        throw new IllegalStateException("Floatater external BE destination changed at " + entry.getKey());
                    }
                    entry.getValue().setBlockState(actual);
                }
                server.setBlockEntity(entry.getValue());
                ours.put(entry.getKey(), entry.getValue());
                entry.getValue().setChanged();
                if (server.getBlockEntity(entry.getKey()) != entry.getValue()) {
                    throw new IllegalStateException("Floatater Block Entity installation did not persist at "
                            + entry.getKey());
                }
                BlockState newState = server.getBlockState(entry.getKey());
                server.sendBlockUpdated(entry.getKey(), newState, newState, Block.UPDATE_CLIENTS);
            }
            for (Map.Entry<BlockPos, BlockState> entry : attempted.entrySet()) {
                if (!matchesLandingState(entry.getValue(), server.getBlockState(entry.getKey()))) {
                    throw new IllegalStateException("Floatater destination was modified during restore at "
                            + entry.getKey());
                }
            }
        } catch (RuntimeException ex) {
            com.maksimys.neeblocks.NeeblocksMod.LOGGER.error(
                    "Floatater {} staged restore failed at {}. Keeping cargo in carrier; attempting to roll back {} placements.",
                    getUUID(), anchor, attempted.size(), ex);
            rollbackPartialRestore(server, attempted, ours);
            for (Map.Entry<BlockPos, BlockState> entry : serverBlocks.entrySet()) {
                if (entry.getValue().getBlock() instanceof com.maksimys.neeblocks.block.ShiftcoreBlock)
                    com.maksimys.neeblocks.block.ShiftcoreBlock.clearLandingLatchIfAbsent(server, anchor.offset(entry.getKey()));
            }
            waitingForRestore = true;
            entityData.set(DATA_STOPPED, true);
            publishBlocks();
            retryBlockEntitiesAtGameTime = server.getGameTime() + 200L;
            return;
        }
        // The world owns the cargo now. Post-commit side effects must never
        // reopen the landing transaction or leave a second copy in flight.
        landingCompleted = true;
        try {
        // Catch up furnaces AFTER placing the entire structure. We never tick a
        // virtual furnace at a position currently occupied by AIR, since vanilla
        // furnace logic reads the world and can change its LIT state.
        // One simulated tick per elapsed flight tick (not per movement substep).
        int catchUpTicks = Math.min(elapsedTicks, 1280);
        for (Map.Entry<BlockPos, BlockEntity> entry : restoredBEs.entrySet()) {
            if (entry.getValue() instanceof AbstractFurnaceBlockEntity furnace) {
                BlockPos destination = entry.getKey();
                for (int i = 0; i < catchUpTicks; i++) {
                    AbstractFurnaceBlockEntity.serverTick(server, destination,
                            server.getBlockState(destination), furnace);
                }
                furnace.setChanged();
                BlockState newState = server.getBlockState(destination);
                server.sendBlockUpdated(destination, newState, newState, Block.UPDATE_CLIENTS);
            }
        }
        // A jukebox loaded mid-song can keep emitting notes without music:
        // reissue a real play event at its new position. Only jukeboxes that
        // were playing at capture are restarted. Music begins from the start.
        for (Map.Entry<BlockPos, BlockEntity> entry : restoredBEs.entrySet()) {
            if (entry.getValue() instanceof JukeboxBlockEntity jukebox) {
                BlockPos relative = entry.getKey().subtract(anchor);
                CompoundTag saved = serverBlockEntities.get(relative);
                if (saved != null && saved.getBoolean("NeeblocksFloataterJukeboxWasPlaying")) {
                    BlockState state = server.getBlockState(entry.getKey());
                    jukebox.getSongPlayer().stop(server, state);
                    jukebox.tryForcePlaySong();
                    jukebox.setChanged();
                }
            }
        }
        for (Map.Entry<BlockPos, BlockState> entry : serverBlocks.entrySet()) {
            BlockPos pos = anchor.offset(entry.getKey());
            try {
                server.updateNeighborsAt(pos, entry.getValue().getBlock());
                BlockState landed = server.getBlockState(pos);
                if (landed.is(Blocks.REDSTONE_TORCH) || landed.is(Blocks.REDSTONE_WALL_TORCH)
                        || landed.is(Blocks.REPEATER) || landed.is(Blocks.COMPARATOR)) {
                    server.scheduleTick(pos, landed.getBlock(), 2);
                }
            } catch (RuntimeException ex) {
                com.maksimys.neeblocks.NeeblocksMod.LOGGER.warn(
                        "Floatater {} landed but neighbor update failed at {}", getUUID(), pos, ex);
            }
        }
        } catch (RuntimeException ex) {
            com.maksimys.neeblocks.NeeblocksMod.LOGGER.error(
                    "Floatater {} landed; post-commit block update failed at {}", getUUID(), anchor, ex);
        } finally {
            try {
                // If the carrier rolled back, attached entities must use the
                // restored anchor, not the last fractional carrier position.
                updateCrystalsOnServer(server, new Vec3(anchor.getX(), anchor.getY(), anchor.getZ()));
                releaseAttached(server, anchor);
            } catch (RuntimeException ex) {
                com.maksimys.neeblocks.NeeblocksMod.LOGGER.error(
                        "Floatater {} landed; attached entity release failed", getUUID(), ex);
            } finally {
                discard();
            }
        }
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        origin = BlockPos.of(tag.getLong("FloataterOrigin"));
        direction = Direction.from3DDataValue(tag.getInt("FloataterDirection"));
        elapsedTicks = tag.contains("FloataterTicks")
                ? tag.getInt("FloataterTicks") : tag.getInt("FloataterElapsed");
        poweredEngines = tag.contains("FloataterPoweredEngines", Tag.TAG_INT)
                ? Math.max(1, tag.getInt("FloataterPoweredEngines")) : 1;
        pendingSubsteps = Mth.clamp(tag.getDouble("FloataterPendingSubsteps"), 0.0D, 0.999999D);
        distanceTenths = tag.contains("FloataterDistanceTenths", Tag.TAG_INT)
                ? tag.getInt("FloataterDistanceTenths") : elapsedTicks;
        distanceExact = tag.contains("FloataterDistanceExact", Tag.TAG_DOUBLE)
                ? Math.max(0.0D, tag.getDouble("FloataterDistanceExact"))
                : distanceTenths * SPEED;
        startGameTime = tag.getLong("FloataterStartTime");
        waitingForRestore = tag.getBoolean("FloataterWaitingForRestore");
        emergencyLandingRequested = tag.getBoolean("FloataterEmergencyLandingRequested");
        publishExactDistance();
        landingCompleted = false;
        failedTakeoffRecoveryLock = tag.getBoolean("FloataterFailedTakeoffRecoveryLock");
        retryBlockEntitiesAtGameTime = 0L;
        stopRequested = tag.getBoolean("FloataterStopRequested");
        entityData.set(DATA_BLOCKS, tag.getCompound("FloataterBlocks").copy());
        entityData.set(DATA_COMPLETED_BLOCKS, (int)Math.floor(distanceExact + 1.0E-8D));
        entityData.set(DATA_STOPPED, waitingForRestore);
        entityData.set(DATA_CRYSTALS, tag.getCompound("FloataterCrystalAttachments").copy());
        entityData.set(DATA_ATTACHED, tag.getCompound("FloataterAttachedEntities").copy());
        syncMotionDescription();
        serverBlocks.clear();
        serverBlockEntities.clear();
        ListTag storedBEs = tag.getList("FloataterBlockEntitySnapshots", Tag.TAG_COMPOUND);
        for (int i = 0; i < storedBEs.size(); i++) {
            CompoundTag entry = storedBEs.getCompound(i);
            BlockPos relative = new BlockPos(entry.getInt("X"), entry.getInt("Y"), entry.getInt("Z"));
            serverBlockEntities.put(relative, entry.getCompound("Data").copy());
        }
        carriedShapes.clear();
        carriedStairShapes.clear();
        carriedBounds = null;
        ListTag boxes = tag.getList("FloataterSupportBoxes", Tag.TAG_COMPOUND);
        for (int i = 0; i < boxes.size(); i++) {
            CompoundTag box = boxes.getCompound(i);
            carriedShapes.add(new AABB(box.getDouble("X1"), box.getDouble("Y1"), box.getDouble("Z1"),
                    box.getDouble("X2"), box.getDouble("Y2"), box.getDouble("Z2")));
        }
        rebuildCarriedBounds();
        // Now that persisted collision shapes are available, rebuild the
        // deck descriptor that also synchronizes to clients.
        syncMotionDescription();
        rebaseClockAfterLoad = true;
        visualsNeedPublish = true;
        fieldMachines = null;
        setPos(origin.getX() + direction.getStepX() * distanceExact,
                origin.getY() + direction.getStepY() * distanceExact,
                origin.getZ() + direction.getStepZ() * distanceExact);
        refreshDeckBoundingBox();
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putLong("FloataterOrigin", origin.asLong());
        tag.putInt("FloataterDirection", direction.get3DDataValue());
        tag.putInt("FloataterTicks", elapsedTicks);
        tag.putInt("FloataterDistanceTenths", distanceTenths);
        tag.putDouble("FloataterDistanceExact", distanceExact);
        tag.putInt("FloataterPoweredEngines", poweredEngines);
        tag.putDouble("FloataterPendingSubsteps", pendingSubsteps);
        tag.putLong("FloataterStartTime", startGameTime);
        tag.putBoolean("FloataterWaitingForRestore", waitingForRestore);
        tag.putBoolean("FloataterEmergencyLandingRequested", emergencyLandingRequested);
        tag.putBoolean("FloataterFailedTakeoffRecoveryLock", failedTakeoffRecoveryLock);
        tag.putBoolean("FloataterStopRequested", stopRequested);
        tag.put("FloataterBlocks", entityData.get(DATA_BLOCKS).copy());
        tag.put("FloataterCrystalAttachments", entityData.get(DATA_CRYSTALS).copy());
        tag.put("FloataterAttachedEntities", entityData.get(DATA_ATTACHED).copy());
        ListTag storedBEs = new ListTag();
        serverBlockEntities.forEach((relative, data) -> {
            CompoundTag value = new CompoundTag();
            value.putInt("X", relative.getX());
            value.putInt("Y", relative.getY());
            value.putInt("Z", relative.getZ());
            value.put("Data", data.copy());
            storedBEs.add(value);
        });
        tag.put("FloataterBlockEntitySnapshots", storedBEs);
        ListTag shapeList = new ListTag();
        for (AABB box : carriedShapes) {
            CompoundTag item = new CompoundTag();
            item.putDouble("X1", box.minX); item.putDouble("Y1", box.minY); item.putDouble("Z1", box.minZ);
            item.putDouble("X2", box.maxX); item.putDouble("Y2", box.maxY); item.putDouble("Z2", box.maxZ);
            shapeList.add(item);
        }
        tag.put("FloataterSupportBoxes", shapeList);
    }
}

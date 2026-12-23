package com.maksimys.neeblocks.floatater;

import java.util.Map;
import java.util.HashMap;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.game.ClientboundTeleportEntityPacket;
import com.maksimys.neeblocks.NeeblocksMod;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.decoration.HangingEntity;
import net.minecraft.world.entity.decoration.Painting;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.decoration.BlockAttachedEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.BaseRailBlock;
import net.minecraft.world.entity.monster.Shulker;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Stage 17: UUID-bound block-attached entities, independent of rider collisions. */
public final class FloataterAttachedEntitySupport {
    private static final String CARRIER_TAG = "NeeblocksFloataterAttachedCarrier";
    private static final String LAST_CARRIER_POS = "NeeblocksFloataterLastCarrierPos";
    private static final String OWNER_MISSING_SINCE = "NeeblocksFloataterOwnerMissingSince";
    private static final String MINECART_OLD_GRAVITY = "NeeblocksFloataterMinecartWasNoGravity";
    private static final String BOAT_OLD_GRAVITY = "NeeblocksFloataterBoatWasNoGravity";
    private static final long ORPHAN_GRACE_TICKS = 200L;
    private static final int MAX_ATTACHED = 256;
    private static final Map<Integer, Long> CLIENT_ATTACHED_IDS = new HashMap<>();
    private static Level clientLevel;
    // Client-only render anchor history. Never used for physics or server steering.
    // Keying by entity ID is safe here because entries are cleared per world and
    // verified against both the boat entity and its current carrier.
    private record ClientBoatRenderAnchor(Boat boat, FloataterCarrierEntity carrier,
            Vec3 previousAnchor, Vec3 currentAnchor, long tick) {}
    private static final Map<Integer, ClientBoatRenderAnchor> CLIENT_BOAT_RENDER_ANCHORS = new HashMap<>();
    private record BoatInput(int keys, long tick) {}
    private static final Map<UUID, BoatInput> BOAT_CONTROLS = new HashMap<>();

    /** Validate the exact mounted boat; never trust client-supplied movement. */
    public static void receiveBoatInput(ServerPlayer player, int id, int keys) {
        Entity vehicle = player.getVehicle();
        if (!(vehicle instanceof Boat boat) || boat.getId() != id
                || boat.getControllingPassenger() != player
                || !isFlyingAttached(boat)) return;
        BOAT_CONTROLS.put(boat.getUUID(), new BoatInput(keys & 15,
                player.level().getGameTime()));
    }

    /** A boat is navigable ON its captured support, not over empty air beside
     * the Floatater. Movements are computed by the server and clipped by
     * vanilla collision + the moving blocks collision Mixin. */
    private static boolean driveBoat(ServerLevel server, FloataterCarrierEntity carrier,
                                     Boat boat, CompoundTag record, Vec3 anchor) {
        if (!carrier.canSteerAttachedBoats()) return false;
        if (!(boat.getControllingPassenger() instanceof ServerPlayer player)
                || player.getVehicle() != boat) return false;
        BoatInput input = BOAT_CONTROLS.get(boat.getUUID());
        long now = server.getGameTime();
        if (input == null || now - input.tick() > 2L || input.tick() > now) return false;
        // The carrier may call updateServer during retry/restoration; process
        // player input at most once per game tick per physical boat.
        if (record.getLong("LastSteerTick") == now) return false;
        record.putLong("LastSteerTick", now);
        int keys = input.keys();
        boolean forward = (keys & 1) != 0 || (keys & 2) != 0;
        boat.setPaddleState(forward || (keys & 8) != 0, forward || (keys & 4) != 0);
        // 20.9.23.6: a turn without throttle is still a real state change.
        // Otherwise the old client never received A/D rotation, while the
        // server already used the changed yaw for W/S translation.
        float yaw = boat.getYRot();
        if ((keys & 4) != 0 && (keys & 8) == 0) yaw -= 3.0F;
        if ((keys & 8) != 0 && (keys & 4) == 0) yaw += 3.0F;
        boolean turned = Float.compare(yaw, boat.getYRot()) != 0;
        if (turned) {
            boat.setYRot(yaw);
            record.putFloat("BoatYaw", yaw);
        }
        float throttle = ((keys & 1) != 0 ? 1.0F : 0.0F)
                - ((keys & 2) != 0 ? 0.5F : 0.0F);
        if (Math.abs(throttle) < 0.01F) return turned;
        double radians = Math.toRadians(yaw);
        Vec3 step = new Vec3(-Math.sin(radians) * (0.13D * throttle), 0.0D,
                Math.cos(radians) * (0.13D * throttle));
        if (!carrier.hasCapturedBoatSupport(boat.getBoundingBox().move(step))) return turned;
        Vec3 before = boat.position();
        boat.move(MoverType.SELF, step);
        Vec3 after = boat.position();
        if (after.distanceToSqr(before) < 1.0E-10D) return turned;
        Vec3 relative = after.subtract(anchor);
        record.putDouble("OffsetX", relative.x);
        record.putDouble("OffsetY", relative.y);
        record.putDouble("OffsetZ", relative.z);
        return true;
    }
    public static boolean isClientAttached(Entity entity) {
        return entity.level().isClientSide && entity.level() == clientLevel && entity.isAlive()
                && CLIENT_ATTACHED_IDS.getOrDefault(entity.getId(), Long.MIN_VALUE)
                >= entity.level().getGameTime() - 2L;
    }

    private FloataterAttachedEntitySupport() {}

    /** Return every wall cell underneath a painting (including large art).
     * Avoid capturing an art entity if only part of its supporting wall moves. */
    private static java.util.Set<BlockPos> paintingSupports(Painting painting) {
        java.util.Set<BlockPos> result = new java.util.HashSet<>();
        BlockPos center = painting.getPos().relative(painting.getDirection().getOpposite());
        AABB box = painting.getBoundingBox();
        final double epsilon = 0.001D;
        int minY = Mth.floor(box.minY + epsilon);
        int maxY = Mth.floor(box.maxY - epsilon);
        if (painting.getDirection().getAxis() == Direction.Axis.Z) {
            for (int x = Mth.floor(box.minX + epsilon); x <= Mth.floor(box.maxX - epsilon); x++) {
                for (int y = minY; y <= maxY; y++) result.add(new BlockPos(x, y, center.getZ()));
            }
        } else {
            for (int z = Mth.floor(box.minZ + epsilon); z <= Mth.floor(box.maxZ - epsilon); z++) {
                for (int y = minY; y <= maxY; y++) result.add(new BlockPos(center.getX(), y, z));
            }
        }
        return result;
    }

    /** Refuse partial-painting capture before mutating any blocks. */
    public static boolean canCapturePaintings(ServerLevel server, Map<BlockPos, BlockState> captured) {
        if (captured.isEmpty()) return true;
        BlockPos min = null, max = null;
        for (BlockPos pos : captured.keySet()) {
            if (min == null) { min = pos; max = pos; }
            else {
                min = new BlockPos(Math.min(pos.getX(), min.getX()), Math.min(pos.getY(), min.getY()), Math.min(pos.getZ(), min.getZ()));
                max = new BlockPos(Math.max(pos.getX(), max.getX()), Math.max(pos.getY(), max.getY()), Math.max(pos.getZ(), max.getZ()));
            }
        }
        AABB region = new AABB(min.getX() - 2, min.getY() - 2, min.getZ() - 2,
                max.getX() + 3, max.getY() + 3, max.getZ() + 3);
        for (Painting painting : server.getEntitiesOfClass(Painting.class, region)) {
            java.util.Set<BlockPos> supports = paintingSupports(painting);
            boolean touchesCargo = supports.stream().anyMatch(captured::containsKey);
            if (touchesCargo && !supports.stream().allMatch(captured::containsKey)) {
                NeeblocksMod.LOGGER.warn("Floatater refused partial painting at {} (uuid={}, supports={}, captured={})",
                        painting.getPos(), painting.getUUID(), supports.size(),
                        supports.stream().filter(captured::containsKey).count());
                return false;
            }
        }
        return true;
    }

    /** Bind only carts actually resting on one of the captured rail cells.
     * Rails have very small collision shapes, so generic rider support cannot
     * reliably detect a minecart standing on them. Slopes can place the cart
     * center one block above the underlying rail. */
    private static BlockPos capturedMinecartRail(AbstractMinecart cart,
                                                 Map<BlockPos, BlockState> captured) {
        BlockPos at = BlockPos.containing(cart.position());
        BlockState exact = captured.get(at);
        if (exact != null && BaseRailBlock.isRail(exact)) return at;
        BlockPos below = at.below();
        BlockState lower = captured.get(below);
        return lower != null && BaseRailBlock.isRail(lower) ? below : null;
    }

    /** Find a real, captured support beneath the hull, not merely any nearby
     * block. Boats and bamboo rafts have wide hulls and frequently straddle
     * block boundaries. They can rest on a captured solid surface or float on
     * a captured source-water cell; open-water lakes are never promoted to
     * cargo by this lookup. The boat itself (and its passengers/inventory) is
     * always retained as the original entity. */
    private static BlockPos capturedBoatSupport(Boat boat, Map<BlockPos, BlockState> captured) {
        AABB hull = boat.getBoundingBox();
        double feet = hull.minY;
        BlockPos result = null;
        double bestScore = 0.0D;
        int minX = Mth.floor(hull.minX + 0.02D);
        int maxX = Mth.floor(hull.maxX - 0.02D);
        int minZ = Mth.floor(hull.minZ + 0.02D);
        int maxZ = Mth.floor(hull.maxZ - 0.02D);
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                double overlapX = Math.min(hull.maxX, x + 1.0D) - Math.max(hull.minX, x);
                double overlapZ = Math.min(hull.maxZ, z + 1.0D) - Math.max(hull.minZ, z);
                if (overlapX <= 0.15D || overlapZ <= 0.15D) continue;
                double area = overlapX * overlapZ;
                if (area < 0.16D) continue;
                for (int y = Mth.floor(feet - 1.25D); y <= Mth.floor(feet + 0.12D); y++) {
                    BlockPos cell = new BlockPos(x, y, z);
                    BlockState state = captured.get(cell);
                    if (state == null) continue;
                    double score = 0.0D;
                    if (state.getFluidState().is(FluidTags.WATER)
                            && state.getFluidState().isSource()
                            && feet >= y + 0.30D && feet <= y + 1.25D) {
                        // The source block must already be in the captured
                        // structure; an adjacent outside pool is not enough.
                        score = area * (1.0D - Math.min(0.5D, Math.abs(feet - (y + 0.85D))));
                    }
                    for (AABB local : state.getCollisionShape(boat.level(), cell).toAabbs()) {
                        double top = y + local.maxY;
                        double gap = feet - top;
                        if (gap < -0.20D || gap > 0.25D) continue;
                        AABB shape = local.move(x, y, z);
                        double contactX = Math.min(hull.maxX, shape.maxX) - Math.max(hull.minX, shape.minX);
                        double contactZ = Math.min(hull.maxZ, shape.maxZ) - Math.max(hull.minZ, shape.minZ);
                        if (contactX <= 0.15D || contactZ <= 0.15D) continue;
                        double contact = contactX * contactZ;
                        if (contact >= 0.16D) score = Math.max(score, contact * (1.0D - Math.abs(gap)));
                    }
                    if (score > bestScore) {
                        bestScore = score;
                        result = cell;
                    }
                }
            }
        }
        return result;
    }

    /** Safety preflight: no blocks or entities have been modified yet.
     * The flight payload has a strict entity budget.  A partial attachment
     * would let excess hanging entities fall when their wall disappears. */
    public static boolean canCaptureAll(ServerLevel server, Map<BlockPos, BlockState> captured) {
        if (captured.isEmpty()) return true;
        BlockPos min = null, max = null;
        for (BlockPos at : captured.keySet()) {
            if (min == null) { min = at; max = at; }
            else {
                min = new BlockPos(Math.min(at.getX(), min.getX()),
                        Math.min(at.getY(), min.getY()), Math.min(at.getZ(), min.getZ()));
                max = new BlockPos(Math.max(at.getX(), max.getX()),
                        Math.max(at.getY(), max.getY()), Math.max(at.getZ(), max.getZ()));
            }
        }
        AABB region = new AABB(min.getX() - 2, min.getY() - 2, min.getZ() - 2,
                max.getX() + 3, max.getY() + 3, max.getZ() + 3);
        int count = 0;
        for (Entity entity : FloataterGlueSupport.withGlues(server, region, server.getEntitiesOfClass(Entity.class, region,
                e -> (e instanceof HangingEntity || e instanceof Shulker
                        || e instanceof AbstractMinecart || e instanceof Boat || FloataterGlueSupport.isGlue(e)) && e.isAlive()))) {
            BlockPos support;
            if (FloataterGlueSupport.isGlue(entity)) {
                if (!FloataterGlueSupport.intersectsCapture(entity, captured)) continue;
                if (isFlyingAttached(entity)) return false;
                if (!FloataterGlueSupport.whollyCaptured(server, entity, captured)) {
                    NeeblocksMod.LOGGER.warn("Floatater refused partial glue capture at {}",entity.blockPosition());
                    return false;
                }
                support = FloataterGlueSupport.support(entity,captured);
            } else if (entity instanceof HangingEntity hanging) {
                support = hanging.getPos().relative(hanging.getDirection().getOpposite());
                if (entity instanceof Painting painting
                        && !paintingSupports(painting).stream().allMatch(captured::containsKey)) continue;
            } else if (entity instanceof Shulker shulker) {
                support = shulker.blockPosition().relative(shulker.getAttachFace());
            } else if (entity instanceof AbstractMinecart cart) {
                support = capturedMinecartRail(cart, captured);
            } else if (entity instanceof Boat boat) {
                support = capturedBoatSupport(boat, captured);
            } else continue;
            if (!captured.containsKey(support)
                    || entity.getPersistentData().hasUUID(CARRIER_TAG)) continue;
            count++;
            if (count > MAX_ATTACHED) {
                NeeblocksMod.LOGGER.warn(
                        "Floatater refused takeoff: more than {} attached entities; first excess type={}, at={}. Keep the wall and entities intact.",
                        MAX_ATTACHED, entity.getType(), entity.blockPosition());
                return false;
            }
        }
        return true;
    }

    /** Called before the original blocks are replaced with air. */
    public static CompoundTag capture(FloataterCarrierEntity carrier,
                                       Map<BlockPos, BlockState> captured) {
        CompoundTag payload = new CompoundTag();
        ListTag entries = new ListTag();
        payload.put("Entries", entries);
        if (!(carrier.level() instanceof ServerLevel server) || captured.isEmpty()) return payload;

        BlockPos min = null, max = null;
        for (BlockPos at : captured.keySet()) {
            if (min == null) { min = at; max = at; }
            else {
                min = new BlockPos(Math.min(at.getX(), min.getX()),
                        Math.min(at.getY(), min.getY()), Math.min(at.getZ(), min.getZ()));
                max = new BlockPos(Math.max(at.getX(), max.getX()),
                        Math.max(at.getY(), max.getY()), Math.max(at.getZ(), max.getZ()));
            }
        }
        AABB region = new AABB(min.getX() - 2, min.getY() - 2, min.getZ() - 2,
                max.getX() + 3, max.getY() + 3, max.getZ() + 3);
        for (Entity entity : FloataterGlueSupport.withGlues(server, region, server.getEntities(carrier, region,
                e -> (e instanceof HangingEntity || e instanceof Shulker
                        || e instanceof AbstractMinecart || e instanceof Boat || FloataterGlueSupport.isGlue(e)) && e.isAlive()))) {
            BlockPos support;
            String kind;
            if (FloataterGlueSupport.isGlue(entity)) {
                if (!FloataterGlueSupport.whollyCaptured(server,entity,captured)) continue;
                support = FloataterGlueSupport.support(entity,captured);
                kind = "Glue";
            } else if (entity instanceof HangingEntity hanging) {
                // For paintings the backing wall can span several blocks.
                support = hanging.getPos().relative(hanging.getDirection().getOpposite());
                kind = entity instanceof Painting ? "Painting" : "Frame";
                if (entity instanceof Painting painting
                        && !paintingSupports(painting).stream().allMatch(captured::containsKey)) continue;
            } else if (entity instanceof Shulker shulker) {
                // getAttachFace() points from the shulker to its solid support.
                support = shulker.blockPosition().relative(shulker.getAttachFace());
                kind = "Shulker";
            } else if (entity instanceof AbstractMinecart cart) {
                support = capturedMinecartRail(cart, captured);
                kind = "Minecart";
            } else if (entity instanceof Boat boat) {
                support = capturedBoatSupport(boat, captured);
                kind = "Boat";
            } else continue;

            if (!captured.containsKey(support)) continue;
            CompoundTag persistent = entity.getPersistentData();
            if (persistent.hasUUID(CARRIER_TAG)) continue; // other carrier owns it
            persistent.putUUID(CARRIER_TAG, carrier.getUUID());
            persistent.putLong(LAST_CARRIER_POS, carrier.blockPosition().asLong());
            persistent.remove(OWNER_MISSING_SINCE);
            Vec3 offset = entity.position().subtract(carrier.position());
            CompoundTag record = new CompoundTag();
            record.putString("Kind", kind);
            record.putUUID("UUID", entity.getUUID());
            record.putInt("EntityId", entity.getId());
            record.putDouble("OffsetX", offset.x);
            record.putDouble("OffsetY", offset.y);
            record.putDouble("OffsetZ", offset.z);
            if (FloataterGlueSupport.isGlue(entity)) FloataterGlueSupport.saveBounds(entity,record,carrier.position());
            if (entity instanceof AbstractMinecart cart) {
                // Keep the REAL cart, its passengers and inventory. Store only
                // movement state; all contents remain on the original entity.
                record.putBoolean("WasNoGravity", cart.isNoGravity());
                record.putDouble("MotionX", cart.getDeltaMovement().x);
                record.putDouble("MotionY", cart.getDeltaMovement().y);
                record.putDouble("MotionZ", cart.getDeltaMovement().z);
                persistent.putBoolean(MINECART_OLD_GRAVITY, cart.isNoGravity());
                cart.setNoGravity(true);
                cart.setDeltaMovement(Vec3.ZERO);
                cart.setOnGround(true);
            }
            if (entity instanceof Boat boat) {
                record.putBoolean("WasNoGravity", boat.isNoGravity());
                record.putFloat("BoatYaw", boat.getYRot());
                record.putDouble("MotionX", boat.getDeltaMovement().x);
                record.putDouble("MotionY", boat.getDeltaMovement().y);
                record.putDouble("MotionZ", boat.getDeltaMovement().z);
                persistent.putBoolean(BOAT_OLD_GRAVITY, boat.isNoGravity());
                boat.setNoGravity(true);
                boat.setDeltaMovement(Vec3.ZERO);
                boat.setOnGround(true);
            }
            if (entity instanceof HangingEntity frame) {
                // BlockAttachedEntity has a discrete attachment cell in addition
                // to Entity.position(). Store that cell, not just the fractional
                // rendering position, so landing can reconstruct the vanilla
                // facing-dependent bounding box exactly.
                BlockPos anchor = frame.getPos().subtract(carrier.blockPosition());
                record.putInt("FrameAnchorX", anchor.getX());
                record.putInt("FrameAnchorY", anchor.getY());
                record.putInt("FrameAnchorZ", anchor.getZ());
            }
            entries.add(record);
            if (entries.size() >= MAX_ATTACHED) break;
        }
        return payload;
    }

    private static String kindOf(HangingEntity frame) {
        return frame instanceof Painting ? "painting" : "item_frame";
    }

    /** The Mixins suppress vanilla detachment and teleportation during flight. */
    public static boolean isFlyingAttached(Entity entity) {
        if (!(entity.level() instanceof ServerLevel server)) return false;
        CompoundTag data = entity.getPersistentData();
        if (!data.hasUUID(CARRIER_TAG)) return false;
        Entity owner = server.getEntity(data.getUUID(CARRIER_TAG));
        if (owner instanceof FloataterCarrierEntity && owner.isAlive()) {
            data.remove(OWNER_MISSING_SINCE);
            return true;
        }
        // A missing owner might be merely chunk-unloaded. Never detach while
        // its last known chunk is unloaded, even if the frame's chunk is active.
        if (!data.contains(LAST_CARRIER_POS, Tag.TAG_LONG)
                || !server.hasChunkAt(BlockPos.of(data.getLong(LAST_CARRIER_POS)))) {
            data.remove(OWNER_MISSING_SINCE);
            return true;
        }
        long now = server.getGameTime();
        if (!data.contains(OWNER_MISSING_SINCE, Tag.TAG_LONG)
                || data.getLong(OWNER_MISSING_SINCE) > now) {
            data.putLong(OWNER_MISSING_SINCE, now);
            return true;
        }
        if (now - data.getLong(OWNER_MISSING_SINCE) < ORPHAN_GRACE_TICKS) return true;
        UUID missingUuid = data.getUUID(CARRIER_TAG);
        data.remove(CARRIER_TAG);
        data.remove(LAST_CARRIER_POS);
        data.remove(OWNER_MISSING_SINCE);
        if (entity instanceof AbstractMinecart cart) {
            if (data.contains(MINECART_OLD_GRAVITY, Tag.TAG_BYTE))
                cart.setNoGravity(data.getBoolean(MINECART_OLD_GRAVITY));
            data.remove(MINECART_OLD_GRAVITY);
            cart.setDeltaMovement(Vec3.ZERO);
        }
        if (entity instanceof Boat boat) {
            BOAT_CONTROLS.remove(boat.getUUID());
            if (data.contains(BOAT_OLD_GRAVITY, Tag.TAG_BYTE))
                boat.setNoGravity(data.getBoolean(BOAT_OLD_GRAVITY));
            data.remove(BOAT_OLD_GRAVITY);
            boat.setDeltaMovement(Vec3.ZERO);
        }
        NeeblocksMod.LOGGER.warn("Floatater removed stale attachment marker: entity={}, absentCarrier={}, pos={} (carrier chunk loaded, absent >= {} ticks)",
                entity.getUUID(), missingUuid, entity.blockPosition(), ORPHAN_GRACE_TICKS);
        return false;
    }

    /** Set the exact moving-world position without snapping hanging entities
     *  to BlockPos boundaries.  BlockAttachedEntity#setPos is unsuitable here:
     *  its attachment position is integral and recalculates a snapped AABB.
     *  The ordinary setPos() is used only when the real blocks return. */
    public static void moveExactly(Entity entity, Vec3 destination) {
        Vec3 old = entity.position();
        Vec3 delta = destination.subtract(old);
        if (delta.lengthSqr() < 1.0E-14D) return;
        AABB oldBox = entity.getBoundingBox();
        if (entity.level().isClientSide) {
            // Vanilla entity renderers interpolate old/current coordinates.
            // Cancelled frame ticks would otherwise leave 'old' at takeoff.
            entity.xo = old.x;
            entity.yo = old.y;
            entity.zo = old.z;
            entity.xOld = old.x;
            entity.yOld = old.y;
            entity.zOld = old.z;
        }
        entity.setPosRaw(destination.x, destination.y, destination.z);
        entity.setBoundingBox(oldBox.move(delta));
    }

    /** Register an item that actually rests on a captured collision surface.
     *  Unlike generic entity support, a bound item does not fight gravity and
     *  network tracking every tick. Items remain real and can be picked up. */
    public static void captureDroppedItem(ServerLevel server, FloataterCarrierEntity carrier,
                                          ItemEntity entity, Vec3 oldAnchor) {
        if (readCarrier(entity) != null || !entity.isAlive()) return;
        CompoundTag payload = carrier.getAttachedEntityPayload();
        ListTag entries = payload.getList("Entries", Tag.TAG_COMPOUND);
        if (entries.size() >= MAX_ATTACHED) return;
        CompoundTag record = new CompoundTag();
        Vec3 offset = entity.position().subtract(oldAnchor);
        record.putString("Kind", "Item");
        record.putUUID("UUID", entity.getUUID());
        record.putInt("EntityId", entity.getId());
        record.putDouble("OffsetX", offset.x);
        record.putDouble("OffsetY", offset.y);
        record.putDouble("OffsetZ", offset.z);
        record.putBoolean("WasNoGravity", entity.isNoGravity());
        entries.add(record);
        CompoundTag updated = payload.copy();
        updated.put("Entries", entries);
        entity.getPersistentData().putUUID(CARRIER_TAG, carrier.getUUID());
        entity.getPersistentData().putLong(LAST_CARRIER_POS, carrier.blockPosition().asLong());
        entity.getPersistentData().remove(OWNER_MISSING_SINCE);
        entity.setNoGravity(true);
        entity.setDeltaMovement(Vec3.ZERO);
        carrier.setAttachedEntityPayload(updated);
    }

    public static boolean isBoundItem(ItemEntity item) {
        return readCarrier(item) != null;
    }

    private static Vec3 target(Vec3 anchor, CompoundTag record) {
        return anchor.add(record.getDouble("OffsetX"),
                record.getDouble("OffsetY"), record.getDouble("OffsetZ"));
    }

    public static void updateServer(ServerLevel server, FloataterCarrierEntity carrier,
                                    CompoundTag payload, Vec3 anchor) {
        ListTag entries = payload.getList("Entries", Tag.TAG_COMPOUND);
        boolean changedIds = false;
        ListTag refreshed = new ListTag();
        for (int i = 0; i < entries.size(); i++) {
            CompoundTag item = entries.getCompound(i).copy();
            if (!item.hasUUID("UUID")) continue;
            Entity entity = server.getEntity(item.getUUID("UUID"));
            if (entity != null && entity.isAlive()
                    && carrier.getUUID().equals(readCarrier(entity))) {
                entity.getPersistentData().putLong(LAST_CARRIER_POS, BlockPos.containing(anchor).asLong());
                entity.getPersistentData().remove(OWNER_MISSING_SINCE);
                Vec3 pos = target(anchor, item);
                if (entity instanceof HangingEntity frame && item.contains("FrameAnchorX", Tag.TAG_INT)) {
                    repairMovingFrame(frame, item, anchor, pos);
                } else if (FloataterGlueSupport.isGlue(entity)) {
                    FloataterGlueSupport.move(entity,item,anchor,pos);
                } else {
                    moveExactly(entity, pos);
                }
                if (entity instanceof Boat boat && driveBoat(server, carrier, boat, item, anchor)) {
                    changedIds = true; // refresh the authoritative relative offset
                }
                // Do not let residual velocity pull the attached shulker away.
                if (entity instanceof Shulker || entity instanceof ItemEntity
                        || entity instanceof AbstractMinecart || entity instanceof Boat)
                    entity.setDeltaMovement(Vec3.ZERO);
                if (entity instanceof AbstractMinecart cart) {
                    cart.setNoGravity(true);
                    cart.setOnGround(true);
                }
                if (entity instanceof Boat boat) {
                    boat.setNoGravity(true);
                    boat.setOnGround(true);
                }
                if (item.getInt("EntityId") != entity.getId()) {
                    item.putInt("EntityId", entity.getId());
                    changedIds = true;
                }
            }
            refreshed.add(item);
        }
        if (changedIds) {
            CompoundTag updated = new CompoundTag();
            updated.put("Entries", refreshed);
            carrier.setAttachedEntityPayload(updated);
        }
    }

    private static UUID readCarrier(Entity entity) {
        CompoundTag data = entity.getPersistentData();
        return data.hasUUID(CARRIER_TAG) ? data.getUUID(CARRIER_TAG) : null;
    }

    public static void updateClient(FloataterCarrierEntity carrier, CompoundTag payload,
                                    Vec3 anchor) {
        if (clientLevel != carrier.level()) {
            CLIENT_ATTACHED_IDS.clear();
            CLIENT_BOAT_RENDER_ANCHORS.clear();
            clientLevel = carrier.level();
        }
        CLIENT_ATTACHED_IDS.entrySet().removeIf(entry ->
                entry.getValue() < carrier.level().getGameTime() - 4L);
        CLIENT_BOAT_RENDER_ANCHORS.entrySet().removeIf(entry ->
                entry.getValue().tick() < carrier.level().getGameTime() - 4L);
        ListTag entries = payload.getList("Entries", Tag.TAG_COMPOUND);
        for (int i = 0; i < entries.size(); i++) {
            CompoundTag item = entries.getCompound(i);
            Entity entity = carrier.level().getEntity(item.getInt("EntityId"));
            if (entity == null || !entity.isAlive()) continue;
            // Client moves only the real tracked entity, not a fake render clone.
            CLIENT_ATTACHED_IDS.put(entity.getId(), carrier.level().getGameTime());
            Vec3 dest = target(anchor, item);
            // No cosmetic normal-axis nudge. That moved the CLIENT hitbox
            // away from the server hitbox; for some frame orientations it even
            // moved the entity center across a whole BlockPos boundary.
            // The frame and moving backing block share the exact same anchor.
            if (entity instanceof HangingEntity frame && item.contains("FrameAnchorX", Tag.TAG_INT)) {
                repairMovingFrame(frame, item, anchor, dest);
            } else if (FloataterGlueSupport.isGlue(entity)) {
                FloataterGlueSupport.move(entity,item,anchor,dest);
            } else if (entity instanceof Boat boat) {
                rememberClientBoatAnchor(boat, carrier, anchor);
                // Locally piloted boats are predicted in the same carrier
                // coordinate system. Remote boats follow the synchronized
                // authoritative offset and yaw from the server.
                if (!com.maksimys.neeblocks.client.FloataterBoatInputClient.followCarrier(
                        boat, carrier, item, anchor)) {
                    moveExactly(entity, dest);
                    if (item.contains("BoatYaw", Tag.TAG_FLOAT))
                        boat.setYRot(item.getFloat("BoatYaw"));
                }
            } else {
                moveExactly(entity, dest);
            }
        }
    }

    /** Save the exact carrier tick anchors associated with the client's boat
     * update, not a guessed network entity position. The carrier renderer
     * renders at partial ticks, while boat ticking is only 20 times/second. */
    private static void rememberClientBoatAnchor(Boat boat, FloataterCarrierEntity carrier,
                                                  Vec3 anchor) {
        long now = carrier.level().getGameTime();
        ClientBoatRenderAnchor old = CLIENT_BOAT_RENDER_ANCHORS.get(boat.getId());
        Vec3 previous = old != null && old.boat() == boat && old.carrier() == carrier
                && old.tick() == now - 1L
                ? old.currentAnchor() : carrier.getSmoothRenderPosition(-1.0F);
        CLIENT_BOAT_RENDER_ANCHORS.put(boat.getId(),
                new ClientBoatRenderAnchor(boat, carrier, previous, anchor, now));
    }

    /** Render-only compensation for a boat sitting on Floatater blocks.
     * Vanilla boat rendering lerps the last two client-tick locations;
     * Floatater block rendering evaluates its anchor again each render frame.
     * Their clocks differ by a tick even when the logical positions are right.
     * Translate the boat model into the SAME fractional carrier frame.
     * No change to boat/entity hitbox, rider camera, or authoritative input. */
    public static Vec3 getClientBoatRenderShift(Boat boat, float partialTick) {
        if (!isClientAttached(boat)) return Vec3.ZERO;
        ClientBoatRenderAnchor track = CLIENT_BOAT_RENDER_ANCHORS.get(boat.getId());
        if (track == null || track.boat() != boat || !track.carrier().isAlive()
                || track.carrier().level() != boat.level()
                || track.tick() != boat.level().getGameTime()) return Vec3.ZERO;
        float t = Mth.clamp(partialTick, 0.0F, 1.0F);
        Vec3 actualCarrierLerp = track.previousAnchor().lerp(track.currentAnchor(), t);
        Vec3 drawnCarrier = track.carrier().getSmoothRenderPosition(t);
        Vec3 shift = drawnCarrier.subtract(actualCarrierLerp);
        // Discontinuities (stop/restore, chunks, teleports) should NOT cause
        // a huge render-only boat jump. Landing has its own authoritative sync.
        return shift.lengthSqr() <= 1.0D ? shift : Vec3.ZERO;
    }

    /** Recalculate vanilla facing-dependent frame AABB from its current
     *  integral attachment cell, then translate that box to the precise
     *  fractional flight position. Prevent accumulated raw-position/AABB drift. */
    private static void repairMovingFrame(HangingEntity frame, CompoundTag item, Vec3 movingAnchor, Vec3 destination) {
        BlockPos cell = BlockPos.containing(movingAnchor).offset(
                item.getInt("FrameAnchorX"), item.getInt("FrameAnchorY"), item.getInt("FrameAnchorZ"));
        frame.setPos(cell.getX() + 0.5D, cell.getY() + 0.5D, cell.getZ() + 0.5D);
        moveExactly(frame, destination);
    }

    /** Clear client interpolation exclusions on level change. */
    public static void clearClientEntities() {
        CLIENT_ATTACHED_IDS.clear();
        CLIENT_BOAT_RENDER_ANCHORS.clear();
        clientLevel = null;
    }

    /** End the flight-only interpolation exemption before the landing fix. */
    public static void clearClientBoat(int entityId) {
        CLIENT_ATTACHED_IDS.remove(entityId);
        CLIENT_BOAT_RENDER_ANCHORS.remove(entityId);
    }

    /** Release the real entities only AFTER their source blocks are restored. */
    public static void release(ServerLevel server, FloataterCarrierEntity carrier,
                               CompoundTag payload, Vec3 landing) {
        ListTag entries = payload.getList("Entries", Tag.TAG_COMPOUND);
        for (int i = 0; i < entries.size(); i++) {
            CompoundTag item = entries.getCompound(i);
            if (!item.hasUUID("UUID")) continue;
            Entity entity = server.getEntity(item.getUUID("UUID"));
            if (entity == null || !carrier.getUUID().equals(readCarrier(entity))) continue;
            Vec3 dest = target(landing, item);
            // Remove the flight marker BEFORE calling Shulker#setPos.
            // The flight-only Mixin blocks vanilla grid snapping; landing
            // must be allowed to restore the original vanilla attachment.
            entity.getPersistentData().remove(CARRIER_TAG);
            entity.getPersistentData().remove(LAST_CARRIER_POS);
            entity.getPersistentData().remove(OWNER_MISSING_SINCE);
            if (entity instanceof AbstractMinecart cart) {
                cart.setNoGravity(item.getBoolean("WasNoGravity"));
                entity.getPersistentData().remove(MINECART_OLD_GRAVITY);
            }
            if (entity instanceof Boat boat) {
                BOAT_CONTROLS.remove(boat.getUUID());
                boat.setNoGravity(item.getBoolean("WasNoGravity"));
                entity.getPersistentData().remove(BOAT_OLD_GRAVITY);
            }
            if (entity instanceof HangingEntity frame
                    && item.contains("FrameAnchorX", Tag.TAG_INT)
                    && item.contains("FrameAnchorY", Tag.TAG_INT)
                    && item.contains("FrameAnchorZ", Tag.TAG_INT)) {
                // Let vanilla derive the exact frame plane/AABB from the
                // integer hanging cell and facing direction. Feeding it the
                // fractional in-flight position can leave the attachment
                // stale or snapped to the wrong face after landing.
                BlockPos anchor = BlockPos.containing(landing).offset(
                        item.getInt("FrameAnchorX"), item.getInt("FrameAnchorY"),
                        item.getInt("FrameAnchorZ"));
                frame.setPos(anchor.getX() + 0.5D, anchor.getY() + 0.5D,
                        anchor.getZ() + 0.5D);
                // setPos restores the BLOCK-ATTACHMENT CELL, not merely
                // the visual center. Keep this exact vanilla AABB for all
                // six possible directions, including ceilings and floors.
                if (!frame.getPos().equals(anchor)) {
                    NeeblocksMod.LOGGER.warn("Floatater item frame landing anchor mismatch: expected={}, actual={}, face={}",
                            anchor, frame.getPos(), frame.getDirection());
                }
                // The carrier moved frames with setPosRaw, which bypasses
                // BlockAttachedEntity.pos. The client may hold a stale cell
                // despite receiving ordinary relative-movement packets.
                // Explicit authoritative vanilla teleport resynchronizes
                // BOTH the position and the hanging attachment on clients.
                server.getChunkSource().broadcast(frame, new ClientboundTeleportEntityPacket(frame));
                // Entity teleports alone do not guarantee that a client rebuilds
                // BlockAttachedEntity's discrete attachment cell and its AABB.
                // Send the final SERVER cell; the client retries until the real
                // support block arrives, independently of carrier removal.
                FloataterFrameLandingPayload landingPacket = new FloataterFrameLandingPayload(
                        frame.getId(), frame.getUUID(), anchor);
                for (ServerPlayer viewer : server.players()) {
                    if (viewer.distanceToSqr(frame) <= 192.0D * 192.0D) {
                        PacketDistributor.sendToPlayer(viewer, landingPacket);
                    }
                }
            } else if (FloataterGlueSupport.isGlue(entity)) {
                FloataterGlueSupport.finishLanding(entity,item,landing,dest);
                server.getChunkSource().broadcast(entity,new ClientboundTeleportEntityPacket(entity));
            } else {
                // Retain compatibility with carriers captured by old versions.
                entity.setPos(dest.x, dest.y, dest.z);
            }
            entity.xo = entity.getX();
            entity.yo = entity.getY();
            entity.zo = entity.getZ();
            entity.xOld = entity.getX();
            entity.yOld = entity.getY();
            entity.zOld = entity.getZ();
            if (entity instanceof ItemEntity) entity.setNoGravity(item.getBoolean("WasNoGravity"));
            if (entity instanceof AbstractMinecart cart) {
                cart.setDeltaMovement(item.getDouble("MotionX"),
                        item.getDouble("MotionY"), item.getDouble("MotionZ"));
            }
            if (entity instanceof Boat boat) {
                // Never re-apply an old pre-takeoff velocity to a newly landed
                // boat. The player can resume normal steering on the next tick.
                boat.setDeltaMovement(Vec3.ZERO);
                if (item.contains("BoatYaw", Tag.TAG_FLOAT))
                    boat.setYRot(item.getFloat("BoatYaw"));
                // The generic interpolation mixin can temporarily suppress
                // vanilla correction packets during the final flight tick.
                // Give clients an explicit landing position/rotation as well.
                server.getChunkSource().broadcast(boat, new ClientboundTeleportEntityPacket(boat));
                FloataterBoatLandingPayload packet = new FloataterBoatLandingPayload(
                        boat.getId(), boat.getUUID(), boat.getX(), boat.getY(), boat.getZ(),
                        boat.getYRot(), boat.getXRot());
                for (ServerPlayer viewer : server.players()) {
                    if (viewer.distanceToSqr(boat) <= 192.0D * 192.0D)
                        PacketDistributor.sendToPlayer(viewer, packet);
                }
            }
        }
    }
}

package com.maksimys.neeblocks.floatater;

import java.util.List;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Stage 4.2: server-side support for non-player living entities on Floatater.
 * The carrier has no conventional solid hitbox, so this checks the top of each
 * captured collision voxel instead. It does NOT implement full moving-world
 * collision physics (walls, ceilings, ladders, sides, complex redstone, etc.).
 */
public final class FloataterRiderSupport {
    // Allow limited vertical drift caused by one tick of gravity/network input.
    private static final double ABOVE_SURFACE_TOLERANCE = 0.23;
    private static final double BELOW_SURFACE_TOLERANCE = 0.25;
    private static final double HORIZONTAL_OVERLAP = 0.015;
    private static final double JUMP_THRESHOLD = 0.12;
    private static final double EPS = 0.0001;

    private FloataterRiderSupport() {}

    /** Called once, on the server, after the carrier advances a tenth of a block. */
    public static void moveStandingEntities(ServerLevel level, FloataterCarrierEntity carrier,
                                             List<AABB> localShapes, Vec3 oldPosition, Vec3 newPosition) {
        if (localShapes.isEmpty()) return;
        Vec3 movement = newPosition.subtract(oldPosition);
        if (movement.lengthSqr() < 1.0E-10) return;

        // The list contains shapes in coordinates relative to the origin.
        // Search on both the old and new location: includes vertical platform travel.
        AABB search = null;
        for (AABB local : localShapes) {
            AABB oldBox = local.move(oldPosition).inflate(0.45, 0.35, 0.45);
            AABB newBox = local.move(newPosition).inflate(0.45, 0.35, 0.45);
            AABB both = oldBox.minmax(newBox);
            search = (search == null) ? both : search.minmax(both);
        }
        if (search == null) return;

        for (Entity entity : level.getEntities(carrier, search, candidate ->
                (candidate instanceof LivingEntity || candidate instanceof ItemEntity)
                        && !candidate.isSpectator() && !candidate.isPassenger() && candidate.isAlive())) {
            // Let players/mobs jump OFF the platform without being dragged back.
            // The local client predicts its OWN player's deck displacement.
            // Let the regular player movement packets carry that position to
            // the server. Do not forcibly teleport server players every tick:
            // repeated teleports override WASD input and feel like glue.
            if (entity instanceof ServerPlayer) continue;
            if (!(entity instanceof ItemEntity)
                    && entity.getDeltaMovement().y > JUMP_THRESHOLD) continue;

            AABB riderBox = entity.getBoundingBox();
            double feet = riderBox.minY;
            double bestTop = Double.NEGATIVE_INFINITY;
            for (AABB shape : localShapes) {
                AABB oldShape = shape.move(oldPosition);
                if (riderBox.maxX < oldShape.minX + HORIZONTAL_OVERLAP
                        || riderBox.minX > oldShape.maxX - HORIZONTAL_OVERLAP
                        || riderBox.maxZ < oldShape.minZ + HORIZONTAL_OVERLAP
                        || riderBox.minZ > oldShape.maxZ - HORIZONTAL_OVERLAP) {
                    continue;
                }
                double top = oldShape.maxY;
                if (feet >= top - BELOW_SURFACE_TOLERANCE
                        && feet <= top + ABOVE_SURFACE_TOLERANCE
                        && top > bestTop) {
                    bestTop = top;
                }
            }
            if (bestTop == Double.NEGATIVE_INFINITY) continue;

            if (entity instanceof ItemEntity item) {
                // Only support-bound items become synchronized moving cargo.
                FloataterAttachedEntitySupport.captureDroppedItem(level, carrier, item, oldPosition);
            }

            // Snap the feet onto the MOVING upper surface, preserving horizontal
            // player/mob movement in addition to the carrier's displacement.
            double targetFeet = bestTop + movement.y;
            Vec3 shift = new Vec3(movement.x, targetFeet - feet, movement.z);
            if (shift.lengthSqr() < EPS * EPS) {
                entity.fallDistance = 0.0F;
                entity.setOnGround(true);
                continue;
            }

            // Prevent pushing an entity into a REAL (stationary) block.
            // A failed shift deliberately leaves the entity in its old position.
            // Only check STATIONARY blocks here: checking entity collisions would
            // count our own moving collision deck and block the carry.
            if (!level.noBlockCollision(entity, riderBox.move(shift))) continue;

            entity.setPos(entity.getX() + shift.x,
                    entity.getY() + shift.y, entity.getZ() + shift.z);
            Vec3 velocity = entity.getDeltaMovement();
            if (velocity.y < 0.0) {
                entity.setDeltaMovement(velocity.x, 0.0, velocity.z);
            }
            entity.fallDistance = 0.0F;
            entity.setOnGround(true);
        }
    }
}

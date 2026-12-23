package com.maksimys.neeblocks.floatater;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Collect moving BLOCK shapes rather than using the carrier as a solid entity. */
public final class FloataterMovingCollision {
    private FloataterMovingCollision() {}

    public static List<VoxelShape> collect(Entity movingEntity, Level level, AABB query) {
        if (movingEntity == null || movingEntity instanceof FloataterCarrierEntity
                || movingEntity.isSpectator()) {
            return List.of();
        }
        List<VoxelShape> shapes = new ArrayList<>();
        // Large Stage 13 assemblies may span up to MAX_SPAN along each axis.
        // Expand to find the small carrier anchor even if the
        // player stands at the far edge of the platform.
        for (FloataterCarrierEntity carrier : level.getEntitiesOfClass(
                FloataterCarrierEntity.class, query.inflate(FloataterStructure.MAX_SPAN + 3.0D))) {
            if (carrier.isAlive()) {
                shapes.addAll(carrier.getMovingCollisionShapes(query));
            }
        }
        return shapes;
    }
}

package com.maksimys.neeblocks.floatater;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Generous outline targets, shared by client and server; walls are checked separately. */
public final class FloataterControlTarget {
    private FloataterControlTarget() {}
    public static boolean redstone(BlockState state) {
        return state.getBlock() instanceof LeverBlock || state.getBlock() instanceof ButtonBlock
                || state.getBlock() instanceof BasePressurePlateBlock || state.is(Blocks.REDSTONE_TORCH)
                || state.is(Blocks.REDSTONE_WALL_TORCH) || state.is(Blocks.REDSTONE_BLOCK)
                || state.is(Blocks.REDSTONE_WIRE);
    }
    public static AABB box(BlockPos pos,BlockState state) {
        // Wall torches, wall levers and buttons can lie against the cell edge.
        double inset = state.is(Blocks.REDSTONE_BLOCK) ? 0.0D : 0.02D;
        return new AABB(pos.getX()+inset,pos.getY()+inset,pos.getZ()+inset,
                pos.getX()+1-inset,pos.getY()+1-inset,pos.getZ()+1-inset);
    }
    public static Vec3 hit(AABB box,Vec3 eye,Vec3 end) {
        return box.contains(eye) ? eye : box.clip(eye,end).orElse(null);
    }
    /** Enlarge each real outline, but never extend into a neighbouring cell. */
    public static Vec3 hit(BlockPos pos, BlockState state, Vec3 eye, Vec3 end) {
        if (!redstone(state)) return hit(box(pos, state), eye, end);
        try {
            var shape = state.getShape(EmptyBlockGetter.INSTANCE, pos, CollisionContext.empty());
            if (shape.isEmpty()) return hit(box(pos, state), eye, end);
            AABB cell = new AABB(pos);
            // Dust is often only one pixel high and its arms change with the
            // connections. Give it a stable floor target as well as its outline.
            Vec3 nearest = state.is(Blocks.REDSTONE_WIRE) ? hit(new AABB(
                    pos.getX(), pos.getY(), pos.getZ(),
                    pos.getX()+1.0D, pos.getY()+0.32D, pos.getZ()+1.0D), eye, end) : null;
            double distance = nearest == null ? Double.POSITIVE_INFINITY : eye.distanceToSqr(nearest);
            for (AABB part : shape.toAabbs()) {
                // A quarter-block tolerance for the thin moving controls.
                // Clip to the original cell so adjacent controls remain separate.
                AABB local = part.move(pos).inflate(0.25D).intersect(cell);
                Vec3 contact = hit(local, eye, end);
                if (contact != null && eye.distanceToSqr(contact) < distance) {
                    nearest = contact;
                    distance = eye.distanceToSqr(contact);
                }
            }
            return nearest;
        } catch (RuntimeException incompatibleOutline) {
            return hit(box(pos, state), eye, end);
        }
    }

    public static boolean finite(Vec3 v) {
        return v != null && Double.isFinite(v.x) && Double.isFinite(v.y) && Double.isFinite(v.z);
    }
}

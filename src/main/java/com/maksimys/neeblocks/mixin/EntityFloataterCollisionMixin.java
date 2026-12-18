package com.maksimys.neeblocks.mixin;

import java.util.ArrayList;
import java.util.List;

import com.maksimys.neeblocks.floatater.FloataterMovingCollision;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Adds moving Floatater block shapes to the same list vanilla movement uses.
 * Scope is narrow: affects only nearby entities with active carriers.
 */
@Mixin(Entity.class)
public abstract class EntityFloataterCollisionMixin {
    @Inject(method = "collectColliders", at = @At("RETURN"), cancellable = true)
    private static void neeblocks$addFloataterCollisions(Entity entity, Level level,
            List<VoxelShape> collisions, AABB boundingBox,
            CallbackInfoReturnable<List<VoxelShape>> cir) {
        List<VoxelShape> extra = FloataterMovingCollision.collect(entity, level, boundingBox);
        if (extra.isEmpty()) return;
        List<VoxelShape> result = new ArrayList<>(cir.getReturnValue());
        result.addAll(extra);
        cir.setReturnValue(result);
    }
}

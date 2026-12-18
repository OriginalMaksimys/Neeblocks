package com.maksimys.neeblocks.mixin;

import com.maksimys.neeblocks.floatater.FloataterCandleEvents;
import com.maksimys.neeblocks.floatater.FloataterCarrierEntity;
import com.maksimys.neeblocks.floatater.FloataterStructure;
import java.util.function.Predicate;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.entity.projectile.ThrownPotion;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Only water splash bottles see Shiftcore cargo as projectile targets.
 * Do not change arrows, other potions or the original projectile raycast. */
@Mixin(ProjectileUtil.class)
abstract class FloataterWaterBottleRayMixin {
    @Inject(method = "getHitResultOnMoveVector(Lnet/minecraft/world/entity/Entity;Ljava/util/function/Predicate;)Lnet/minecraft/world/phys/HitResult;",
            at = @At("RETURN"), cancellable = true)
    private static void neeblocks$clipMovingWaterBottle(Entity projectile, Predicate<Entity> filter,
                                                       CallbackInfoReturnable<HitResult> cir) {
        if (!(projectile instanceof ThrownPotion potion) || !(potion.level() instanceof ServerLevel level)
                || !FloataterCandleEvents.isSplashWater(potion)) return;
        Vec3 start = potion.position(), end = start.add(potion.getDeltaMovement());
        if (start.distanceToSqr(end) < 1.0E-12D) return;
        HitResult vanilla = cir.getReturnValue();
        // Never replace a nearer vanilla hit (world wall, mob, or another mod's target).
        double best = vanilla.getType() == HitResult.Type.MISS ? start.distanceToSqr(end)+1.0E-8D
                : start.distanceToSqr(vanilla.getLocation());
        EntityHitResult nearest = null;
        AABB region = new AABB(start,end).inflate(FloataterStructure.MAX_SPAN+3.0D);
        for (FloataterCarrierEntity carrier : level.getEntitiesOfClass(FloataterCarrierEntity.class, region)) {
            Vec3 contact = carrier.clipWaterBottle(start,end);
            if (contact == null) continue;
            double distance = start.distanceToSqr(contact);
            if (distance + 1.0E-9D < best) {
                best = distance;
                // A carrier hit uses vanilla potion impact handling, not a fake
                // block in the world. The event receives the actual cargo contact.
                nearest = new EntityHitResult(carrier, contact);
            }
        }
        if (nearest != null) cir.setReturnValue(nearest);
    }
}

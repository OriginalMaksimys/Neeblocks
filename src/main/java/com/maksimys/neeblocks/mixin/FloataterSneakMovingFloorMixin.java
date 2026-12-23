package com.maksimys.neeblocks.mixin;

import com.maksimys.neeblocks.floatater.FloataterCarrierEntity;
import com.maksimys.neeblocks.client.FloataterClientRiderSupport;
import net.minecraft.world.phys.Vec3;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Stage 20.9.19.1: vanilla sneak-edge protection must see the moving deck.
 *
 * Apply the moving-deck check at the end of Player.canFallAtLeast instead of
 * redirecting Level.noCollision. This leaves collision redirects from other
 * mods (such as Sable) intact and adds the moving Floatater collision only
 * when the original collision check says that the projected space is empty.
 *
 * This Mixin is client-only and must be registered in the 'client' list.
 */
@Mixin(Player.class)
public abstract class FloataterSneakMovingFloorMixin {

    @Inject(method = "canFallAtLeast", at = @At("RETURN"), cancellable = true)
    private void neeblocks$considerMovingDeck(
            double offsetX,
            double offsetZ,
            float distance,
            CallbackInfoReturnable<Boolean> cir
    ) {
        // Preserve vanilla and other-mod collision results.
        if (!cir.getReturnValue()) return;

        // Only local movement prediction needs this: no server-player teleports,
        // no overriding the normal behavior of other players or entities.
        Player self = (Player) (Object) this;
        if (!(self instanceof LocalPlayer player) || !player.isShiftKeyDown()) return;

        Minecraft minecraft = Minecraft.getInstance();
        Level level = player.level();
        if (minecraft.player != player || minecraft.level != level
                || !(level instanceof ClientLevel clientLevel)) {
            return;
        }

        // Recreate the vanilla future-footprint AABB shifted down by the
        // distance tested by canFallAtLeast.
        AABB probe = player.getBoundingBox().move(offsetX, -distance, offsetZ);

        // Query already-rendered carriers rather than scanning a huge volume
        // of world chunks on every 0.05-block sneak correction attempt.
        for (Entity candidate : clientLevel.entitiesForRendering()) {
            if (!(candidate instanceof FloataterCarrierEntity carrier) || !carrier.isAlive()) {
                continue;
            }

            Vec3 pendingCarry = FloataterClientRiderSupport.pendingDeckShift(player, carrier);
            AABB deckProbe = probe.move(pendingCarry);
            for (VoxelShape movingShape : carrier.getMovingCollisionShapes(deckProbe)) {
                for (AABB movingBox : movingShape.toAabbs()) {
                    if (movingBox.intersects(deckProbe)) {
                        cir.setReturnValue(false);
                        return;
                    }
                }
            }
        }

        // No moving support under the projected feet: keep the original result.
    }
}

package com.maksimys.neeblocks.mixin;

import com.maksimys.neeblocks.floatater.FloataterAttachedEntitySupport;
import net.minecraft.network.protocol.game.ServerboundMoveVehiclePacket;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.network.protocol.PacketUtils;
import net.minecraft.world.entity.vehicle.Boat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Ignore stale client absolute boat positions for bound vehicles only.
 * The control input packet updates the server's carrier-relative position. */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class FloataterFlyingBoatVehiclePacketMixin {
    @Shadow public ServerPlayer player;

    @Inject(method = "handleMoveVehicle", at = @At("HEAD"), cancellable = true)
    private void neeblocks$ignoreFlyingBoatMovement(ServerboundMoveVehiclePacket packet, CallbackInfo ci) {
        // Network packet handlers may enter on a Netty thread. Perform the
        // same vanilla scheduling check before accessing server world state.
        PacketUtils.ensureRunningOnSameThread(packet,
                (ServerGamePacketListenerImpl)(Object)this, player.serverLevel());
        if (player.getVehicle() instanceof Boat boat
                && FloataterAttachedEntitySupport.isFlyingAttached(boat)) ci.cancel();
    }
}

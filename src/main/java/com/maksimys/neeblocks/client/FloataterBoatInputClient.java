package com.maksimys.neeblocks.client;

import com.maksimys.neeblocks.floatater.FloataterAttachedEntitySupport;
import com.maksimys.neeblocks.floatater.FloataterBoatInputPayload;
import com.maksimys.neeblocks.floatater.FloataterCarrierEntity;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.phys.Vec3;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.vehicle.Boat;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** Forward the mounted player's controls while vanilla boat physics is paused.
 * Driving remains server-authoritative; only key flags cross the network. */
@EventBusSubscriber(modid = "neeblocks", value = Dist.CLIENT)
public final class FloataterBoatInputClient {
    private FloataterBoatInputClient() {}

    private static final Map<Integer, Prediction> PREDICTIONS = new HashMap<>();
    private static net.minecraft.world.level.Level predictionLevel;
    private static final class Prediction {
        final UUID carrier;
        Vec3 offset;
        float yaw;
        long lastTick = Long.MIN_VALUE;
        Prediction(UUID carrier, Vec3 offset, float yaw) {
            this.carrier = carrier; this.offset = offset; this.yaw = yaw;
        }
    }

    /** Called after marking the boat attached, within the carrier's client tick.
     * Predict ONLY the controlling local player's boat. No changes to remote
     * boats, carts, passengers or other kinds of attached entities. */
    public static boolean followCarrier(Boat boat, FloataterCarrierEntity carrier,
                                        CompoundTag record, Vec3 anchor) {
        Minecraft mc = Minecraft.getInstance();
        if (predictionLevel != boat.level()) {
            PREDICTIONS.clear();
            predictionLevel = boat.level();
        }
        LocalPlayer player = mc.player;
        if (player == null || player.getVehicle() != boat
                || boat.getControllingPassenger() != player) {
            PREDICTIONS.remove(boat.getId());
            return false;
        }
        Vec3 serverOffset = new Vec3(record.getDouble("OffsetX"),
                record.getDouble("OffsetY"), record.getDouble("OffsetZ"));
        Prediction state = PREDICTIONS.get(boat.getId());
        if (state == null || !state.carrier.equals(carrier.getUUID())) {
            state = new Prediction(carrier.getUUID(), serverOffset,
                    record.contains("BoatYaw") ? record.getFloat("BoatYaw") : boat.getYRot());
            PREDICTIONS.put(boat.getId(), state);
        }
        long now = boat.level().getGameTime();
        // The server snapshot can be a few ticks behind the client's keys.
        // Do not snap back to it every tick: that caused the repeated jerks.
        // Correct significant divergence (e.g. a blocked movement at an edge)
        // only after locally held keys have stopped.
        int keys = keys(mc);
        double discrepancy = state.offset.distanceToSqr(serverOffset);
        if (keys == 0 && discrepancy > 0.14D)
            state.offset = state.offset.lerp(serverOffset, 0.30D);
        else if (keys != 0 && discrepancy > 1.44D)
            state.offset = state.offset.lerp(serverOffset, 0.18D);
        Vec3 wanted = anchor.add(state.offset);
        FloataterAttachedEntitySupport.moveExactly(boat, wanted);
        boat.setYRot(state.yaw);
        if (state.lastTick != now) {
            state.lastTick = now;
            if ((keys & 4) != 0 && (keys & 8) == 0) state.yaw -= 3.0F;
            if ((keys & 8) != 0 && (keys & 4) == 0) state.yaw += 3.0F;
            boat.setYRot(state.yaw);
            float throttle = ((keys & 1) != 0 ? 1.0F : 0.0F)
                    - ((keys & 2) != 0 ? 0.5F : 0.0F);
            if (Math.abs(throttle) > 0.01F) {
                double angle = Math.toRadians(state.yaw);
                Vec3 step = new Vec3(-Math.sin(angle) * (0.13D * throttle), 0,
                        Math.cos(angle) * (0.13D * throttle));
                if (carrier.hasCapturedBoatSupport(boat.getBoundingBox().move(step))) {
                    boat.move(MoverType.SELF, step);
                }
            }
            state.offset = boat.position().subtract(anchor);
        }
        return true;
    }

    private static int keys(Minecraft mc) {
        return (mc.options.keyUp.isDown() ? 1 : 0)
                | (mc.options.keyDown.isDown() ? 2 : 0)
                | (mc.options.keyLeft.isDown() ? 4 : 0)
                | (mc.options.keyRight.isDown() ? 8 : 0);
    }

    public static void clearPrediction(int boatId) {
        PREDICTIONS.remove(boatId);
    }

    @SubscribeEvent
    public static void afterTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (mc.level == null || player == null || !(player.getVehicle() instanceof Boat boat)
                || !FloataterAttachedEntitySupport.isClientAttached(boat)
                || boat.getControllingPassenger() != player) return;
        int keys = keys(mc);
        boolean rowing = (keys & 3) != 0;
        boat.setPaddleState(rowing || (keys & 8) != 0,
                rowing || (keys & 4) != 0);
        PacketDistributor.sendToServer(new FloataterBoatInputPayload(boat.getId(), keys));
    }
}

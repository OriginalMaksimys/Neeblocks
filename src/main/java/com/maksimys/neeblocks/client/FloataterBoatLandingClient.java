package com.maksimys.neeblocks.client;

import com.maksimys.neeblocks.floatater.FloataterBoatLandingPayload;
import com.maksimys.neeblocks.floatater.FloataterAttachedEntitySupport;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.Level;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/** Explicit, short-lived client resync on landing, including local riders. */
@EventBusSubscriber(modid = "neeblocks", value = Dist.CLIENT)
public final class FloataterBoatLandingClient {
    private FloataterBoatLandingClient() {}
    private static final Map<UUID, Pending> PENDING = new HashMap<>();
    private static Level previousLevel;
    private static final class Pending {
        final FloataterBoatLandingPayload packet;
        int attempts = 0;
        int expiry = 40;
        Pending(FloataterBoatLandingPayload packet) { this.packet = packet; }
    }
    public static void receive(FloataterBoatLandingPayload packet) {
        Level level = Minecraft.getInstance().level;
        if (level == null) return;
        if (previousLevel != level) { PENDING.clear(); previousLevel = level; }
        PENDING.put(packet.boatUuid(), new Pending(packet));
        FloataterBoatInputClient.clearPrediction(packet.entityId());
        FloataterAttachedEntitySupport.clearClientBoat(packet.entityId());
    }
    @SubscribeEvent
    public static void afterTick(ClientTickEvent.Post event) {
        Level level = Minecraft.getInstance().level;
        if (previousLevel != level) { PENDING.clear(); previousLevel = level; }
        if (level == null) return;
        Iterator<Pending> it = PENDING.values().iterator();
        while (it.hasNext()) {
            Pending pending = it.next();
            if (--pending.expiry < 0) { it.remove(); continue; }
            FloataterBoatLandingPayload p = pending.packet;
            Entity entity = level.getEntity(p.entityId());
            if (!(entity instanceof Boat boat) || !p.boatUuid().equals(entity.getUUID())) continue;
            // A one-tick carrier update may race the landing packet; reassert
            // the final pose briefly, as already done for hanging entities.
            FloataterBoatInputClient.clearPrediction(boat.getId());
            FloataterAttachedEntitySupport.clearClientBoat(boat.getId());
            boat.setPos(p.x(), p.y(), p.z());
            boat.setYRot(p.yaw());
            boat.setXRot(p.pitch());
            boat.xo = boat.getX(); boat.yo = boat.getY(); boat.zo = boat.getZ();
            boat.xOld = boat.getX(); boat.yOld = boat.getY(); boat.zOld = boat.getZ();
            boat.setDeltaMovement(Vec3.ZERO);
            if (++pending.attempts >= 3) it.remove();
        }
    }
}

package com.maksimys.neeblocks.client;

import com.maksimys.neeblocks.NeeblocksMod;
import com.maksimys.neeblocks.floatater.FloataterFrameLandingPayload;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.HangingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/** Applies the exact server landing cell after the real backing blocks are visible.
 * Does not depend on carrier removal, rendering interpolation, or packet timing. */
@EventBusSubscriber(modid = "neeblocks", value = Dist.CLIENT)
public final class FloataterFrameLandingClient {
    private static final Map<UUID, Pending> PENDING = new HashMap<>();
    private static Level trackedLevel;

    private static final class Pending {
        final FloataterFrameLandingPayload packet;
        int ticksLeft = 80;
        int appliedTicks = 0;
        Pending(FloataterFrameLandingPayload packet) { this.packet = packet; }
    }

    private FloataterFrameLandingClient() {}

    public static void receive(FloataterFrameLandingPayload packet) {
        Level level = Minecraft.getInstance().level;
        if (level == null) return;
        if (trackedLevel != level) {
            PENDING.clear();
            trackedLevel = level;
        }
        PENDING.put(packet.frameUuid(), new Pending(packet));
        // The final block and entity updates might follow the payload in a different
        // client tick. Application is deferred until the actual support exists.
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Level level = Minecraft.getInstance().level;
        if (trackedLevel != level) {
            PENDING.clear();
            trackedLevel = level;
        }
        if (level == null || PENDING.isEmpty()) return;
        Iterator<Pending> it = PENDING.values().iterator();
        while (it.hasNext()) {
            Pending pending = it.next();
            FloataterFrameLandingPayload packet = pending.packet;
            if (--pending.ticksLeft < 0) {
                NeeblocksMod.LOGGER.warn("Floatater 20.9.11 client landing expired: uuid={}, cell={}, appliedTicks={}",
                        packet.frameUuid(), packet.hangingCell(), pending.appliedTicks);
                it.remove();
                continue;
            }
            Entity entity = level.getEntity(packet.entityId());
            if (!(entity instanceof HangingEntity frame) || !packet.frameUuid().equals(entity.getUUID())) {
                continue;
            }
            BlockPos cell = packet.hangingCell();
            BlockPos support = cell.relative(frame.getDirection().getOpposite());
            if (level.getBlockState(support).isAir()) continue;

            // BlockAttachedEntity#setPos recomputes both the discrete hanging cell
            // and the direction-dependent bounding box. setPosRaw does neither.
            frame.setPos(cell.getX() + 0.5D, cell.getY() + 0.5D, cell.getZ() + 0.5D);
            frame.xo = frame.getX();
            frame.yo = frame.getY();
            frame.zo = frame.getZ();
            frame.xOld = frame.getX();
            frame.yOld = frame.getY();
            frame.zOld = frame.getZ();
            pending.appliedTicks++;
            // Reapply briefly in case a delayed vanilla entity-interpolation
            // packet arrives during the next tick. Then resume vanilla behavior.
            if (pending.appliedTicks >= 4) it.remove();
        }
    }
}

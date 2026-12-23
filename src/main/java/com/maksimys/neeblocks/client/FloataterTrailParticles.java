package com.maksimys.neeblocks.client;

import java.util.HashSet;
import java.util.Set;

import com.maksimys.neeblocks.floatater.FloataterCarrierEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/**
 * Floatater Stage 7: client-only cloud exhaust, based on the Floatater block
 * particle callback in Minecraft 24w14potato (dih.class).
 *
 * The carrier contains the original BlockStates as NBT while moving.
 * This class only reads that data and creates particles; it does not change
 * movement, block collision, redstone, or player carrying.
 */
@EventBusSubscriber(modid = "neeblocks", value = Dist.CLIENT)
public final class FloataterTrailParticles {
    private static final double SEARCH_RADIUS = 96.0D;
    private static final double VISIBLE_RADIUS_SQUARED = 64.0D * 64.0D;
    private static final int MAX_PARTICLES_PER_TICK = 16;
    private static final String SHIFTCORE_ID = "neeblocks:shiftcore";

    private FloataterTrailParticles() {}

    private static boolean isExhaustBlocker(String id) {
        return !id.equals("minecraft:lever") && !id.endsWith("_button")
                && !id.endsWith("_pressure_plate")
                && !id.equals("minecraft:redstone_wire")
                && !id.equals("minecraft:redstone_torch")
                && !id.equals("minecraft:redstone_wall_torch")
                && !id.equals("minecraft:torch")
                && !id.equals("minecraft:wall_torch")
                && !id.equals("minecraft:repeater")
                && !id.equals("minecraft:comparator");
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel level = minecraft.level;
        if (level == null || minecraft.player == null) return;
        // Two out of every three ticks: about one-third fewer white CLOUD particles.
        if (level.getGameTime() % 3L == 0L) return;

        int spawned = 0;
        Vec3 viewer = minecraft.player.position();

        for (FloataterCarrierEntity carrier : level.getEntitiesOfClass(
                FloataterCarrierEntity.class,
                minecraft.player.getBoundingBox().inflate(SEARCH_RADIUS))) {
            if (!carrier.isAlive()) continue;

            // Use the same predicted position as the renderer and Stage 5 collisions.
            Vec3 anchor = carrier.getSmoothRenderPosition(0.0F);
            Vec3 step = anchor.subtract(carrier.getSmoothRenderPosition(-1.0F));
            if (step.lengthSqr() < 1.0E-8) continue;

            ListTag entries = carrier.getPackedBlocks().getList("Entries", Tag.TAG_COMPOUND);
            if (entries.isEmpty()) continue;

            // An occupied block immediately behind the engine suppresses the
            // exhaust particle, as in the original Floatater particle callback.
            Set<BlockPos> occupied = new HashSet<>();
            for (int i = 0; i < entries.size(); i++) {
                CompoundTag entry = entries.getCompound(i);
                // Thin controls, levers, dust and torches do not hide the engine's
                // exhaust; unlike full blocks they should not occlude CLOUD.
                String blockId = entry.getCompound("State").getString("Name");
                if (!isExhaustBlocker(blockId)) continue;
                occupied.add(new BlockPos(entry.getInt("X"),
                        entry.getInt("Y"), entry.getInt("Z")));
            }

            for (int i = 0; i < entries.size(); i++) {
                CompoundTag entry = entries.getCompound(i);
                CompoundTag state = entry.getCompound("State");
                if (!SHIFTCORE_ID.equals(state.getString("Name"))) continue;

                CompoundTag properties = state.getCompound("Properties");
                if (!"true".equals(properties.getString("triggered"))) continue;

                Direction facing = Direction.byName(properties.getString("facing"));
                if (facing == null) continue;

                // A powered Floatater points along the moving structure's travel.
                double alongFacing = step.x * facing.getStepX()
                        + step.y * facing.getStepY()
                        + step.z * facing.getStepZ();
                if (alongFacing < 1.0E-5) continue;

                BlockPos relative = new BlockPos(entry.getInt("X"),
                        entry.getInt("Y"), entry.getInt("Z"));
                if (occupied.contains(relative.relative(facing.getOpposite()))) continue;

                // Original offset: center of the engine, plus half a block
                // opposite FACING. CLOUD has zero initial velocity.
                double x = anchor.x + relative.getX() + 0.5D - facing.getStepX() * 0.5D;
                double y = anchor.y + relative.getY() + 0.5D - facing.getStepY() * 0.5D;
                double z = anchor.z + relative.getZ() + 0.5D - facing.getStepZ() * 0.5D;

                if (viewer.distanceToSqr(x, y, z) > VISIBLE_RADIUS_SQUARED) continue;
                level.addParticle(ParticleTypes.CLOUD, x, y, z, 0.0D, 0.0D, 0.0D);

                if (++spawned >= MAX_PARTICLES_PER_TICK) return;
            }
        }
    }
}

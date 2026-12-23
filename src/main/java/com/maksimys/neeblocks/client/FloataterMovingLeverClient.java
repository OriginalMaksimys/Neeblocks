package com.maksimys.neeblocks.client;

import com.maksimys.neeblocks.floatater.FloataterCarrierEntity;
import com.maksimys.neeblocks.floatater.FloataterControlPayload;
import com.maksimys.neeblocks.floatater.FloataterControlTarget;
import com.maksimys.neeblocks.floatater.FloataterMovingDecor;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** Client ray selection for controls mounted on a flying Floatater. */
@EventBusSubscriber(modid = "neeblocks", value = Dist.CLIENT)
public final class FloataterMovingLeverClient {
    private FloataterMovingLeverClient() {}

    @SubscribeEvent
    public static void onClick(InputEvent.InteractionKeyMappingTriggered event) {
        if (!event.isUseItem() && !event.isAttack()) return;
        if (event.isUseItem() && event.getHand() != InteractionHand.MAIN_HAND) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.player.isSpectator()) return;

        Vec3 eye = mc.player.getEyePosition();
        Vec3 look = mc.player.getViewVector(1.0F);
        Vec3 end = eye.add(look.scale(5.0));
        double nearest = Double.MAX_VALUE;
        FloataterCarrierEntity targetCarrier = null;
        BlockPos targetRelative = null;
        Vec3 targetAnchor = null;

        // Iterate tracked carriers rather than looking only 9 blocks around
        // their tiny engine-anchor hitboxes. The clicked moving control can
        // be far from its engine even when it is next to the player.
        for (net.minecraft.world.entity.Entity candidate : mc.level.entitiesForRendering()) {
            if (!(candidate instanceof FloataterCarrierEntity carrier) || !carrier.isAlive()) continue;
            Vec3 anchor = carrier.getSmoothRenderPosition(0.0F);
            ListTag entries = carrier.getPackedBlocks().getList("Entries", Tag.TAG_COMPOUND);
            for (int i = 0; i < entries.size(); i++) {
                CompoundTag entry = entries.getCompound(i);
                int x = entry.getInt("X"), y = entry.getInt("Y"), z = entry.getInt("Z");
                // Large houses can contain 12k blocks. Discard far-away blocks
                // before decoding the BlockState identifier or clipping the ray.
                if (Math.abs(anchor.x + x + 0.5D - eye.x) > 6.0D
                        || Math.abs(anchor.y + y + 0.5D - eye.y) > 6.0D
                        || Math.abs(anchor.z + z + 0.5D - eye.z) > 6.0D) continue;
                CompoundTag serialized = entry.getCompound("State");
                BlockState state = net.minecraft.nbt.NbtUtils.readBlockState(mc.level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.BLOCK), serialized);
                // Dust is breakable in flight, not a right-click switch. Do not
                // intercept use-item actions (including throwing a water bottle).
                if (state.is(net.minecraft.world.level.block.Blocks.REDSTONE_WIRE) && !event.isAttack()) continue;
                boolean redstone = FloataterControlTarget.redstone(state);
                if (!redstone && (event.isAttack() || !FloataterMovingDecor.supports(state)
                        || !FloataterMovingDecor.canUse(state,mc.player))) continue;
                BlockPos relative = new BlockPos(x,y,z);
                Vec3 eyeLocal = eye.subtract(anchor);
                Vec3 hit = FloataterControlTarget.hit(relative, state, eyeLocal, end.subtract(anchor));
                if (hit == null) continue;
                double distance = eyeLocal.distanceToSqr(hit);
                if (distance < nearest) {
                    nearest = distance;
                    targetCarrier = carrier;
                    targetRelative = relative;
                    targetAnchor = anchor;
                }
            }
        }
        if (targetCarrier == null) return;

        // Do not steal clicks from actual world blocks closer to the player.
        var stationary = mc.level.clip(new net.minecraft.world.level.ClipContext(eye,end,
                net.minecraft.world.level.ClipContext.Block.COLLIDER,
                net.minecraft.world.level.ClipContext.Fluid.NONE,mc.player));
        if (stationary.getType() == HitResult.Type.BLOCK
                && eye.distanceToSqr(stationary.getLocation()) + .01D < nearest) return;
        if (mc.hitResult instanceof EntityHitResult entityHit
                && !(entityHit.getEntity() instanceof FloataterCarrierEntity)
                && eye.distanceToSqr(entityHit.getLocation()) + .01D < nearest) return;

        event.setCanceled(true);
        event.setSwingHand(true);
        PacketDistributor.sendToServer(new FloataterControlPayload(
                targetCarrier.getId(),targetCarrier.getUUID(),targetRelative,event.isAttack(),eye.subtract(targetAnchor),look));
    }
}

package com.maksimys.neeblocks.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/** Offroad 1.3.3: a tire is item geometry, not the Wheel Mount baked model. */
final class OffroadCarrierTireRender {
    private static final Set<String> TIRES = Set.of("small_tire", "tire", "large_tire", "monstrous_tire");
    private OffroadCarrierTireRender() {}

    static ItemStack read(BlockState state, CompoundTag packed) {
        if (!BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString().equals("offroad:wheel_mount")) return ItemStack.EMPTY;
        CompoundTag cosmetic = packed.getCompound("CreateVisual");
        // Also accept carriers published by the preceding version.
        String id = cosmetic.getString("TireItem");
        if (id.isEmpty() && cosmetic.contains("CurrentStack", Tag.TAG_COMPOUND)) {
            id = cosmetic.getCompound("CurrentStack").getString("id");
        }
        ResourceLocation key = ResourceLocation.tryParse(id);
        if (key == null || !key.getNamespace().equals("offroad") || !TIRES.contains(key.getPath())
                || !BuiltInRegistries.ITEM.containsKey(key)) return ItemStack.EMPTY;
        return new ItemStack(BuiltInRegistries.ITEM.get(key));
    }

    static void render(ItemStack tire, BlockState state, Level real, PoseStack pose,
            MultiBufferSource buffers, int light) {
        if (tire.isEmpty() || !state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) return;
        Direction direction = state.getValue(BlockStateProperties.HORIZONTAL_FACING).getOpposite();
        // Catnip AngleHelper.horizontalAngle, matching WheelMountRenderer.
        float yaw = direction.toYRot();
        if (direction.getAxis() == Direction.Axis.X) yaw = -yaw;
        pose.pushPose();
        try {
            pose.translate(0.5, 0.5, 0.5);
            pose.mulPose(Axis.YP.rotationDegrees(yaw));
            pose.translate(-0.5, -0.5, -0.5);
            // Detached mount default extension = 0.5; default steering/spin = 0.
            // Original WheelMountRenderer: extension, center, then z -1.625.
            pose.translate(0.0, -0.5, 0.25);
            pose.translate(0.5, 0.5, 0.5);
            pose.translate(0.0, 0.0, -1.625);
            // All four built-in TireLike components use (90,0,0), offset ZERO.
            pose.mulPose(Axis.XP.rotationDegrees(90.0F));
            Minecraft.getInstance().getItemRenderer().renderStatic(tire, ItemDisplayContext.NONE,
                    light, OverlayTexture.NO_OVERLAY, pose, buffers, real, 0);
        } finally { pose.popPose(); }
    }
}

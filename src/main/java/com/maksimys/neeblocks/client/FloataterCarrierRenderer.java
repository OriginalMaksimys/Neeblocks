package com.maksimys.neeblocks.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.neoforged.neoforge.client.model.data.ModelData;
import com.maksimys.neeblocks.NeeblocksMod;
import java.util.Set;
import com.maksimys.neeblocks.snow.Snowlogging;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import com.maksimys.neeblocks.floatater.FloataterCarrierEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BedBlockEntity;
import net.minecraft.world.level.block.entity.LecternBlockEntity;
import net.minecraft.world.level.block.entity.SkullBlockEntity;
import net.minecraft.world.level.block.entity.EnchantingTableBlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.HangingSignBlockEntity;
import net.minecraft.world.level.block.entity.BellBlockEntity;
import net.minecraft.world.level.block.entity.ConduitBlockEntity;
import net.minecraft.world.level.block.entity.EnderChestBlockEntity;
import net.minecraft.world.level.block.entity.BannerBlockEntity;
import net.minecraft.world.level.block.AbstractBannerBlock;
import net.minecraft.world.level.block.SignBlock;
import net.minecraft.world.level.block.BellBlock;
import net.minecraft.world.level.block.ConduitBlock;
import net.minecraft.world.level.block.CeilingHangingSignBlock;
import net.minecraft.world.level.block.WallHangingSignBlock;
import net.minecraft.world.level.block.LecternBlock;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.SkullBlock;
import net.minecraft.world.level.block.WallSkullBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.Level;
import net.minecraft.client.renderer.LevelRenderer;

public final class FloataterCarrierRenderer extends EntityRenderer<FloataterCarrierEntity> {
    private final BlockRenderDispatcher blocks;
    // Renderers may be shared by multiple carriers. Cache each entity separately;
    // weak keys allow an unloaded carrier to be reclaimed.
    private final Map<FloataterCarrierEntity, RenderCache> caches = new WeakHashMap<>();
    private final Set<ResourceLocation> visualFailures = new HashSet<>();
    private final Set<ResourceLocation> modelDataFailures = new HashSet<>();
    private static boolean external(BlockState state) {
        String ns = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace();
        return !ns.equals("minecraft") && !ns.equals("neeblocks");
    }
    private void visualFailure(BlockState state, Throwable error) {
        ResourceLocation id=BuiltInRegistries.BLOCK.getKey(state.getBlock());
        if (visualFailures.add(id)) NeeblocksMod.LOGGER.warn("Floatater external block entity visual unavailable: {}", id, error);
    }
    private ModelData externalModelData(RenderedBlock entry, BlockAndTintGetter view) {
        ResourceLocation id=BuiltInRegistries.BLOCK.getKey(entry.state().getBlock());
        try {
            ModelData data=entry.visual()==null?ModelData.EMPTY:entry.visual().getModelData();
            return blocks.getBlockModel(entry.state()).getModelData(view,entry.offset(),entry.state(),data);
        } catch (RuntimeException | LinkageError error) {
            if (modelDataFailures.add(id)) NeeblocksMod.LOGGER.warn("Floatater external model data unavailable: {}",id,error);
            return ModelData.EMPTY;
        }
    }

    private record RenderedBlock(BlockPos offset, BlockState state, BlockEntity visual, ItemStack tire) {}
    private record RenderCache(CompoundTag packed, List<RenderedBlock> blocks,
                               Map<BlockPos, BlockState> states, Map<Long, Integer> roofs, Map<BlockPos, BlockEntity> visuals,
                               List<BlockPos> candidates, Set<BlockPos> windCandidates, List<BlockPos> wet, Level createWorld,
                               Set<BlockPos> failedModels, Set<BlockPos> failedRenderers) {}

    /** Temporary client-only visuals; no private inventory/book NBT is synced. */
    private BlockEntity makeVisual(BlockState state, BlockPos worldPos, CompoundTag publicVisual) {
        if (state.getBlock() instanceof AbstractBannerBlock) {
            BannerBlockEntity banner = new BannerBlockEntity(worldPos, state);
            if (publicVisual.contains("BannerPatterns", Tag.TAG_LIST)) {
                CompoundTag cosmetic = new CompoundTag();
                cosmetic.put("patterns", publicVisual.get("BannerPatterns").copy());
                // Client-side banner render state only: no private BE data.
                try {
                    banner.loadCustomOnly(cosmetic,
                            Minecraft.getInstance().level.registryAccess());
                } catch (RuntimeException ignored) {
                    // Fall back to the base-colour banner instead of breaking
                    // the carrier renderer when a cosmetic pattern is invalid.
                }
            }
            return banner;
        }
        // Beds are entity-animated blocks: renderSingleBlock alone cannot draw
        // their world model. Render each captured half via the vanilla BedRenderer.
        // This cosmetic Block Entity contains no saved or private NBT.
        if (state.getBlock() instanceof BedBlock) {
            return new BedBlockEntity(worldPos, state);
        }
        if (state.getBlock() instanceof SkullBlock || state.getBlock() instanceof WallSkullBlock) {
            return new SkullBlockEntity(worldPos, state);
        }
        if (state.is(Blocks.LECTERN)
                && state.getValue(LecternBlock.HAS_BOOK)) {
            LecternBlockEntity lectern = new LecternBlockEntity(worldPos, state);
            lectern.setBook(new ItemStack(Items.WRITTEN_BOOK));
            return lectern;
        }
        if (state.getBlock() instanceof SignBlock signBlock) {
            BlockEntity sign = signBlock.newBlockEntity(worldPos, state);
            if (sign != null && publicVisual.contains("SignVisual", Tag.TAG_COMPOUND)) {
                try { sign.loadCustomOnly(publicVisual.getCompound("SignVisual"), Minecraft.getInstance().level.registryAccess()); } catch (RuntimeException ignored) { /* malformed visual must not crash rendering */ }
            }
            return sign;
        }
        if (state.getBlock() instanceof BellBlock) {
            return new BellBlockEntity(worldPos, state);
        }
        if (state.getBlock() instanceof ConduitBlock) {
            return new ConduitBlockEntity(worldPos, state);
        }
        if (state.is(Blocks.ENDER_CHEST)) {
            return new EnderChestBlockEntity(worldPos, state);
        }
        if (state.is(Blocks.ENCHANTING_TABLE)) {
            return new EnchantingTableBlockEntity(worldPos, state);
        }
        // The server intentionally sends no arbitrary modded BE NBT. Build a
        // client-only default visual; never install it into the actual world.
        if (external(state) && state.getBlock() instanceof EntityBlock factory) {
            try {
                BlockEntity visual = factory.newBlockEntity(worldPos, state);
                return visual!=null && visual.getType().isValid(state) ? visual : null;
            } catch (RuntimeException | LinkageError error) { visualFailure(state,error); }
        }
        return null;
    }

    public FloataterCarrierRenderer(EntityRendererProvider.Context context) {
        super(context);
        this.blocks = context.getBlockRenderDispatcher();
        this.shadowRadius = 0;
    }

    @Override
    public ResourceLocation getTextureLocation(FloataterCarrierEntity entity) {
        return TextureAtlas.LOCATION_BLOCKS;
    }

    @Override
    public void render(FloataterCarrierEntity entity, float yaw, float partialTick,
                       PoseStack poseStack, MultiBufferSource buffers, int packedLight) {
        CompoundTag packed = entity.getPackedBlocks();
        RenderCache snapshot = caches.get(entity);
        if (snapshot == null || snapshot.packed() != packed) {
            List<RenderedBlock> parsed = new ArrayList<>();
            ListTag entries = packed.getList("Entries", Tag.TAG_COMPOUND);
            Map<BlockPos, BlockState> states = new HashMap<>();
            Map<BlockPos, CompoundTag> tags = new HashMap<>();
            for (int i = 0; i < entries.size(); i++) {
                CompoundTag data = entries.getCompound(i);
                BlockPos offset = new BlockPos(data.getInt("X"), data.getInt("Y"), data.getInt("Z"));
                BlockState state = NbtUtils.readBlockState(
                        entity.level().registryAccess().lookupOrThrow(Registries.BLOCK), data.getCompound("State"));
                states.put(offset,state);
                tags.put(offset,data);
            }
            BlockPos anchor = BlockPos.containing(entity.position());
            Level createWorld = CreateCarrierRender.create(entity.level(),anchor,states);
            Map<BlockPos, BlockEntity> visuals = new HashMap<>();
            List<BlockPos> candidates = new ArrayList<>();
            Set<BlockPos> windCandidates = new HashSet<>();
            List<BlockPos> wet = new ArrayList<>();
            // Keep packed order, including translucent geometry ordering.
            for (int i = 0; i < entries.size(); i++) {
                CompoundTag data=entries.getCompound(i);
                BlockPos offset=new BlockPos(data.getInt("X"),data.getInt("Y"),data.getInt("Z"));
                BlockState state=states.get(offset);
                boolean virtual=createWorld!=null && CreateCarrierRender.family(state);
                BlockEntity visual=makeVisual(state,virtual?offset:anchor.offset(offset),data);
                if (visual!=null) {
                    try {
                        visual.setLevel(virtual?createWorld:entity.level());
                        if (virtual) createWorld.setBlockEntity(visual);
                    } catch (RuntimeException | LinkageError error) { visualFailure(state,error); visual=null; }
                }
                parsed.add(new RenderedBlock(offset,state,visual,OffroadCarrierTireRender.read(state,data)));
                if (visual!=null) visuals.put(offset,visual);
                if (visual==null && SnowyPlantRender.carrierCandidate(state)) {
                    candidates.add(offset);
                    if (!SnowyPlantRender.isGround(state) && Snowlogging.layers(state)<8
                            && state.getRenderShape()==RenderShape.MODEL) windCandidates.add(offset);
                }
                if (!state.getFluidState().isEmpty()) wet.add(offset);
            }
            // Only cosmetic block-state data is transmitted. Apply it after the
            // entire virtual neighbourhood exists, never load inventory/kinetic NBT.
            if (createWorld!=null) for (RenderedBlock entry:parsed) {
                BlockEntity visual=entry.visual();
                CompoundTag data=tags.get(entry.offset());
                if (visual==null || visual.getLevel()!=createWorld || !data.contains("CreateVisual",Tag.TAG_COMPOUND)) continue;
                try {
                    CompoundTag cosmetic = data.getCompound("CreateVisual").copy();
                    // The detached WheelMountRenderer draws the suspension but not
                    // the tire; render it independently below, even if BER fails.
                    if (!entry.tire().isEmpty()) {
                        cosmetic.remove("CurrentStack");
                        cosmetic.remove("TireItem");
                    }
                    if (!cosmetic.isEmpty()) visual.handleUpdateTag(cosmetic,createWorld.registryAccess());
                }
                catch (RuntimeException | LinkageError error) { visualFailure(entry.state(),error); }
            }
            snapshot = new RenderCache(packed, List.copyOf(parsed), Map.copyOf(states),
                    CarrierRenderView.roofs(states), Map.copyOf(visuals), List.copyOf(candidates), Set.copyOf(windCandidates), List.copyOf(wet),createWorld,new HashSet<>(),new HashSet<>());
            caches.put(entity, snapshot);
        }

        // STAGE 3 SMOOTHING RESTORED:
        // Minecraft's dispatcher placed this pose stack at the network-interpolated
        // entity position. Offset it to the per-render-frame predicted anchor,
        // consistent with Stage 5 moving block collisions and Stage 6 player carry.
        Vec3 smooth = entity.getSmoothRenderPosition(partialTick);
        Set<BlockPos> terrainRendered = CarrierTerrainRender.collect(entity.getId(), entity.level(), smooth,
                snapshot.states(), snapshot.roofs(), snapshot.candidates(), snapshot.wet(), blocks);
        CarrierRenderView modelView = new CarrierRenderView(entity.level(), BlockPos.containing(smooth),
                snapshot.states(), snapshot.roofs(), snapshot.visuals());
        // Sodium/Iris own the terrain pass; their shaders never see Shiftcore's
        // immediate block models. Animate only this fallback on the CPU.
        CarrierWindRender.Frame carrierWind = !WavingWaterShader.carrierRenderingEnabled()
                && (!snapshot.windCandidates().isEmpty() || !snapshot.wet().isEmpty())
                ? new CarrierWindRender.Frame(smooth) : null;
        double baseX = Mth.lerp(partialTick, entity.xOld, entity.getX());
        double baseY = Mth.lerp(partialTick, entity.yOld, entity.getY());
        double baseZ = Mth.lerp(partialTick, entity.zOld, entity.getZ());
        poseStack.pushPose();
        poseStack.translate(smooth.x - baseX, smooth.y - baseY, smooth.z - baseZ);

        BlockEntityRenderDispatcher blockEntityRenderer =
                Minecraft.getInstance().getBlockEntityRenderDispatcher();
        Level virtualWorld=snapshot.createWorld();
        Set<BlockPos> failedModels=snapshot.failedModels(), failedRenderers=snapshot.failedRenderers();
        for (RenderedBlock entry : snapshot.blocks()) {
            Level entryWorld=virtualWorld!=null && CreateCarrierRender.family(entry.state()) ? virtualWorld : null;
            int entryLight=entryWorld==null?packedLight:LevelRenderer.getLightColor(entity.level(),BlockPos.containing(smooth).offset(entry.offset()));
            poseStack.pushPose();
            poseStack.translate(entry.offset().getX(), entry.offset().getY(), entry.offset().getZ());
            // BedRenderer owns the complete bed geometry. Rendering its ordinary
            // block model as well would draw coplanar surfaces twice (z-fighting).
            if (!(entry.state().getBlock() instanceof BedBlock)
                    && !(entry.state().getBlock() instanceof SignBlock)
                    && !(entry.state().getBlock() instanceof AbstractBannerBlock)
                    && !(entry.state().getBlock() instanceof BellBlock)
                    && !(entry.state().getBlock() instanceof ConduitBlock)) {
                if (!terrainRendered.contains(entry.offset())) {
                    if (external(entry.state()) && entry.state().getRenderShape()==RenderShape.MODEL) {
                        if (!failedModels.contains(entry.offset())) {
                            try {
                                PoseStack isolated=new PoseStack();
                                isolated.last().pose().set(poseStack.last().pose());
                                isolated.last().normal().set(poseStack.last().normal());
                                MultiBufferSource modelBuffers = carrierWind == null || !snapshot.windCandidates().contains(entry.offset())
                                        ? buffers : carrierWind.plantBuffers(buffers, entry.state(), entry.offset(), modelView);
                                CreateCarrierRender.render(entryWorld,entryLight,() ->
                                        blocks.renderSingleBlock(entry.state(),isolated,modelBuffers,entryLight,OverlayTexture.NO_OVERLAY,
                                                externalModelData(entry,entryWorld==null?modelView:entryWorld),null));
                            } catch (RuntimeException | LinkageError error) {
                                failedModels.add(entry.offset()); visualFailure(entry.state(),error);
                            }
                        }
                    } else if (!(external(entry.state()) && entry.state().getRenderShape()==RenderShape.ENTITYBLOCK_ANIMATED
                            && entry.visual()!=null && !failedRenderers.contains(entry.offset())
                            && blockEntityRenderer.getRenderer(entry.visual())!=null)) {
                        MultiBufferSource modelBuffers = carrierWind == null || !snapshot.windCandidates().contains(entry.offset())
                                ? buffers : carrierWind.plantBuffers(buffers, entry.state(), entry.offset(), modelView);
                        blocks.renderSingleBlock(entry.state(), poseStack, modelBuffers, packedLight, OverlayTexture.NO_OVERLAY);
                    }
                } else {
                    // The plant will be rendered in the BLOCK pass. Keep the snow overlay in
                    // the original entity pass exactly once, including full burial.
                    int snow = Snowlogging.layers(entry.state());
                    if (snow > 0) blocks.renderSingleBlock(Snowlogging.snow(snow), poseStack, buffers, packedLight, OverlayTexture.NO_OVERLAY);
                }
            }
            // The vanilla terrain batch already owns fluids when available.
            // Otherwise use the same neighbourhood-aware liquid tessellator
            // with an entity-buffer adapter; render waterlogged contents once.
            if (carrierWind != null && !entry.state().getFluidState().isEmpty()) {
                carrierWind.fluid(blocks, entry.state(), entry.offset(), modelView, poseStack, buffers);
            }
            if (entry.visual() instanceof SignBlockEntity sign) {
                // The detached sign's BlockPos is the position where this cache
                // was built, not its current position on the ship. The vanilla
                // dispatcher uses that stale position for its distance culling.
                // Render the sign directly, like Redstone Hands: the carrier's
                // pose stack already contains the current world-relative position.
                var renderer = blockEntityRenderer.getRenderer(sign);
                if (renderer != null) {
                    renderer.render(sign, partialTick, poseStack, buffers, packedLight, OverlayTexture.NO_OVERLAY);
                }
            } else if (entry.visual() != null && external(entry.state())) {
                if (!failedRenderers.contains(entry.offset())) try {
                    var renderer=blockEntityRenderer.getRenderer(entry.visual());
                    if (renderer!=null) {
                        PoseStack isolated=new PoseStack();
                        isolated.last().pose().set(poseStack.last().pose());
                        isolated.last().normal().set(poseStack.last().normal());
                        CreateCarrierRender.render(entryWorld,entryLight,() ->
                                renderer.render(entry.visual(),partialTick,isolated,buffers,entryLight,OverlayTexture.NO_OVERLAY));
                    }
                } catch (RuntimeException | LinkageError error) {
                    failedRenderers.add(entry.offset()); visualFailure(entry.state(),error);
                }
            } else if (entry.visual() != null) {
                blockEntityRenderer.render(entry.visual(), partialTick, poseStack, buffers);
            }
            if (!entry.tire().isEmpty()) {
                try {
                    OffroadCarrierTireRender.render(entry.tire(),entry.state(),entity.level(),poseStack,buffers,entryLight);
                } catch (RuntimeException | LinkageError error) { visualFailure(entry.state(),error); }
            }
            poseStack.popPose();
        }
        poseStack.popPose();
        super.render(entity, yaw, partialTick, poseStack, buffers, packedLight);
    }
}

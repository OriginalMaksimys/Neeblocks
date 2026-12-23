package com.maksimys.neeblocks.client;

import com.maksimys.neeblocks.snow.Snowlogging;
import com.mojang.blaze3d.shaders.Uniform;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.model.data.ModelData;

/** Render the selected carrier blocks using BLOCK vertices and the existing terrain programs.
 * Nothing here changes the captured states, server collision or carrier movement. */
@EventBusSubscriber(modid = "neeblocks", value = Dist.CLIENT)
public final class CarrierTerrainRender {
    private CarrierTerrainRender() {}
    private static final Map<Integer, Batch> PENDING = new LinkedHashMap<>();
    // This subscriber may be initialized on a mod-loading thread. Do not initialize
    // RenderType here: Iris/Sodium/Veil also transform the renderer during bootstrap.
    private static RenderType[] opaqueLayers() {
        return new RenderType[] {RenderType.solid(), RenderType.cutoutMipped(), RenderType.cutout()};
    }
    private static boolean collecting;
    private record ModelJob(BlockPos offset, BlockState state, RenderType layer) {}
    private record FluidJob(BlockPos offset, BlockState state, RenderType layer) {}
    private record Batch(Level level, Vec3 smooth, CarrierRenderView view, List<ModelJob> models, List<FluidJob> fluids) {}

    /** Called only by the carrier renderer. Other blocks keep their original entity render path. */
    static Set<BlockPos> collect(int id, Level level, Vec3 smooth, Map<BlockPos, BlockState> states,
            Map<Long, Integer> roofs, List<BlockPos> candidates, List<BlockPos> wet, BlockRenderDispatcher dispatcher) {
        if (!collecting || level != Minecraft.getInstance().level || !WavingWaterShader.carrierRenderingEnabled()) return Set.of();
        if (candidates.isEmpty() && wet.isEmpty()) return Set.of();
        CarrierRenderView view = new CarrierRenderView(level, BlockPos.containing(smooth.x,smooth.y,smooth.z), states, roofs);
        List<ModelJob> models = new ArrayList<>();
        List<FluidJob> fluids = new ArrayList<>();
        Set<BlockPos> replaced = new HashSet<>();
        for (BlockPos offset : candidates) {
            BlockState original = states.get(offset);
            if (original.getRenderShape() != RenderShape.MODEL || Snowlogging.layers(original) == 8) continue;
            BlockState state = Snowlogging.layers(original) > 0 ? Snowlogging.withLayers(original, 0) : original;
            List<RenderType> layers = new ArrayList<>();
            boolean supported = true;
            for (RenderType layer : dispatcher.getBlockModel(state).getRenderTypes(state,
                    RandomSource.create(state.getSeed(offset)), ModelData.EMPTY)) {
                if (!WavingWaterShader.carrierEffects(layer)) { supported = false; break; }
                layers.add(layer);
            }
            // Do not partially replace custom/multilayer models.
            if (!supported || layers.isEmpty()) continue;
            for (RenderType layer : layers) models.add(new ModelJob(offset, state, layer));
            replaced.add(offset);
        }
        for (BlockPos offset : wet) {
            BlockState state = states.get(offset);
            FluidState fluid = state.getFluidState();
            if (fluid.is(FluidTags.WATER)) fluids.add(new FluidJob(offset, state, RenderType.translucent()));
            else if (fluid.is(FluidTags.LAVA)) fluids.add(new FluidJob(offset, state, RenderType.solid()));
        }
        if (!models.isEmpty() || !fluids.isEmpty()) PENDING.put(id, new Batch(level, smooth, view, models, fluids));
        return replaced;
    }

    @SubscribeEvent
    public static void onStage(RenderLevelStageEvent event) {
        // An alternative renderer owns its own terrain pipeline. Never queue or draw
        // custom BLOCK batches in that pipeline, even when shaderpacks are disabled.
        if (!WavingWaterShader.carrierRenderingEnabled()) {
            PENDING.clear();
            collecting = false;
            return;
        }
        var stage = event.getStage();
        if (stage == RenderLevelStageEvent.Stage.AFTER_SKY) {
            PENDING.clear();
            collecting = true;
            return;
        }
        if (stage == RenderLevelStageEvent.Stage.AFTER_LEVEL) {
            PENDING.clear(); collecting = false; return;
        }
        if (stage == RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
            collecting = false;
            if (!PENDING.isEmpty()) draw(event, false);
        } else if (stage == RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
            try { if (!PENDING.isEmpty()) draw(event, true); }
            finally { PENDING.clear(); collecting = false; }
        }
    }

    private static void draw(RenderLevelStageEvent event, boolean translucent) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        Vec3 camera = event.getCamera().getPosition();
        BlockRenderDispatcher dispatcher = mc.getBlockRenderer();
        ShaderInstance previous = RenderSystem.getShader();
        // Use the same view rotation as the terrain; all positions below remain carrier-local.
        var matrix = RenderSystem.getModelViewStack();
        matrix.pushMatrix();
        matrix.set(event.getModelViewMatrix());
        RenderSystem.applyModelViewMatrix();
        try (ByteBufferBuilder storage = new ByteBufferBuilder(65536)) {
            if (translucent) {
                List<Batch> sorted = new ArrayList<>(PENDING.values());
                sorted.sort(Comparator.comparingDouble((Batch b) -> b.smooth().distanceToSqr(camera)).reversed());
                // The NeoForge AFTER_TRANSLUCENT_BLOCKS event runs before the vanilla
                // translucent layer's clearRenderState, including Fabulous' render target.
                for (Batch batch : sorted) if (batch.level() == mc.level)
                    drawBatch(dispatcher, batch, RenderType.translucent(), storage, camera);
            } else {
                for (RenderType layer : opaqueLayers()) {
                    boolean any = PENDING.values().stream().anyMatch(b -> hasJobs(b, layer));
                    if (!any) continue;
                    layer.setupRenderState();
                    try {
                        for (Batch batch : PENDING.values()) if (batch.level() == mc.level)
                            drawBatch(dispatcher, batch, layer, storage, camera);
                    } finally { layer.clearRenderState(); }
                }
            }
        } finally {
            matrix.popMatrix(); RenderSystem.applyModelViewMatrix();
            RenderSystem.setShader(() -> previous);
        }
    }

    private static boolean hasJobs(Batch batch, RenderType layer) {
        for (ModelJob job : batch.models()) if (job.layer() == layer) return true;
        for (FluidJob job : batch.fluids()) if (job.layer() == layer) return true;
        return false;
    }

    private static void drawBatch(BlockRenderDispatcher dispatcher, Batch batch, RenderType layer,
            ByteBufferBuilder storage, Vec3 camera) {
        if (!hasJobs(batch, layer)) return;
        ShaderInstance shader = WavingWaterShader.carrierShader(layer, camera.x, camera.y, camera.z);
        if (shader == null) return;
        Uniform offset = shader.getUniform("ChunkOffset");
        if (offset == null) return;
        BufferBuilder builder = new BufferBuilder(storage, VertexFormat.Mode.QUADS, DefaultVertexFormat.BLOCK);
        PoseStack pose = new PoseStack();
        for (ModelJob job : batch.models()) {
            if (job.layer() != layer) continue;
            BlockPos p = job.offset();
            pose.pushPose();
            pose.translate(p.getX(), p.getY(), p.getZ());
            VertexConsumer target = SnowyPlantRender.wrapCarrier(job.state(), p, batch.view(), builder, layer);
            // No culling of animated model faces, just as in the old renderSingleBlock path.
            dispatcher.renderBatched(job.state(), p, batch.view(), pose, target, false,
                    RandomSource.create(job.state().getSeed(p)), ModelData.EMPTY, layer);
            pose.popPose();
        }
        for (FluidJob job : batch.fluids()) {
            if (job.layer() != layer) continue;
            BlockPos p = job.offset();
            // Vanilla fluid tessellation emits coordinates local to a 16^3 section.
            VertexConsumer translated = new FluidOffsetConsumer(builder, p.getX()-(p.getX() & 15),
                    p.getY()-(p.getY() & 15), p.getZ()-(p.getZ() & 15));
            dispatcher.renderLiquid(p, batch.view(), translated, job.state(), job.state().getFluidState());
        }
        MeshData mesh = builder.build();
        if (mesh == null) return;
        float x = (float)(batch.smooth().x-camera.x), y = (float)(batch.smooth().y-camera.y), z = (float)(batch.smooth().z-camera.z);
        if (layer == RenderType.translucent()) {
            try { mesh.sortQuads(storage, VertexSorting.byDistance(-x,-y,-z)); }
            catch (RuntimeException e) { mesh.close(); throw e; }
        }
        // A separate draw per carrier keeps fract(Position.y) local to the moving blocks.
        // Never put a fractional carrier translation in the vertex positions themselves.
        offset.set(x,y,z);
        RenderSystem.setShader(() -> shader);
        try { BufferUploader.drawWithShader(mesh); }
        finally { offset.set(0f,0f,0f); }
    }

    private static final class FluidOffsetConsumer implements VertexConsumer {
        private final VertexConsumer out;
        private final int x,y,z;
        FluidOffsetConsumer(VertexConsumer out,int x,int y,int z) {this.out=out;this.x=x;this.y=y;this.z=z;}
        @Override public VertexConsumer addVertex(float px,float py,float pz) {out.addVertex(px+x,py+y,pz+z);return this;}
        @Override public VertexConsumer setColor(int r,int g,int b,int a) {out.setColor(r,g,b,a);return this;}
        @Override public VertexConsumer setUv(float u,float v) {out.setUv(u,v);return this;}
        @Override public VertexConsumer setUv1(int u,int v) {out.setUv1(u,v);return this;}
        @Override public VertexConsumer setUv2(int u,int v) {out.setUv2(u,v);return this;}
        @Override public VertexConsumer setNormal(float nx,float ny,float nz) {out.setNormal(nx,ny,nz);return this;}
    }
}

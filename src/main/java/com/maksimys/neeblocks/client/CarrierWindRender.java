package com.maksimys.neeblocks.client;

import com.maksimys.neeblocks.snow.Snowlogging;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/** Alternate-renderer fallback for Shiftcore's immediate/entity render path.
 * Never bind a terrain shader or change a shared baked quad, world state or
 * vertex format. Only visual positions of known animated sprites are displaced. */
final class CarrierWindRender {
    private static final Map<ResourceLocation, Integer> PROFILES = WavingPlantAtlas.profiles();
    private static final ResourceLocation[] WATER = sprites("water_still", "water_flow", "water_overlay");
    private static final ResourceLocation[] LAVA = sprites("lava_still", "lava_flow");

    private CarrierWindRender() {}

    private static ResourceLocation[] sprites(String... names) {
        ResourceLocation[] ids = new ResourceLocation[names.length];
        for (int i=0;i<names.length;i++) ids[i]=ResourceLocation.withDefaultNamespace("block/"+names[i]);
        return ids;
    }

    static final class Frame {
        private final Vec3 anchor;
        private final CarrierWindMotion.Phases phases;
        private final Set<TextureAtlasSprite> marked = Collections.newSetFromMap(new IdentityHashMap<>());
        private boolean waterMarked, lavaMarked;

        Frame(Vec3 anchor) {
            this.anchor = anchor;
            this.phases = CarrierWindMotion.Phases.at(Util.getMillis());
        }

        /** Only known candidate models take the slower per-vertex fallback. */
        MultiBufferSource plantBuffers(MultiBufferSource original, BlockState state,
                BlockPos offset, CarrierRenderView view) {
            if (SnowyPlantRender.isGround(state) || !SnowyPlantRender.carrierCandidate(state)
                    || Snowlogging.layers(state) == 8
                    || SnowyPlantRender.obstructedAzalea(state, offset, view)) return original;
            double x=anchor.x+offset.getX(), y=anchor.y+offset.getY(), z=anchor.z+offset.getZ();
            return layer -> new PlantConsumer(original.getBuffer(layer), this, x, y, z);
        }

        void fluid(BlockRenderDispatcher dispatcher, BlockState state, BlockPos offset,
                CarrierRenderView view, PoseStack pose, MultiBufferSource buffers) {
            FluidState fluid = state.getFluidState();
            boolean water = fluid.is(FluidTags.WATER);
            if (!water && !fluid.is(FluidTags.LAVA)) return;
            markFluid(water);
            // Use the ordinary block-atlas entity sheets, never a Sodium terrain
            // buffer. Both sheets use entity vertices, including overlay UV.
            RenderType layer = water ? Sheets.translucentCullBlockSheet() : Sheets.cutoutBlockSheet();
            VertexConsumer target = new FluidConsumer(buffers.getBuffer(layer), pose.last(), offset,
                    anchor.x+offset.getX(), anchor.z+offset.getZ(), water, phases);
            dispatcher.renderLiquid(offset, view, target, state, fluid);
        }

        private void markFluid(boolean water) {
            if (water ? waterMarked : lavaMarked) return;
            if (water) waterMarked = true; else lavaMarked = true;
            if (!SodiumSprites.available()) return;
            var atlas=Minecraft.getInstance().getTextureAtlas(TextureAtlas.LOCATION_BLOCKS);
            for (ResourceLocation id : water ? WATER : LAVA) mark(atlas.apply(id));
        }

        private void mark(TextureAtlasSprite sprite) {
            if (sprite != null && SodiumSprites.available() && marked.add(sprite)) SodiumSprites.mark(sprite);
        }
    }

    /** Optional texture activation: Sodium may skip animated atlas sprites that
     * occur only in immediate-render geometry rather than an ordinary chunk. */
    private static final class SodiumSprites {
        private static final Object INSTANCE;
        private static final Method MARK;
        private static boolean failed;
        static {
            Object instance=null;
            Method mark=null;
            try {
                Class<?> api=Class.forName("net.caffeinemc.mods.sodium.api.texture.SpriteUtil");
                instance=api.getField("INSTANCE").get(null);
                mark=api.getMethod("markSpriteActive",TextureAtlasSprite.class);
            } catch (ReflectiveOperationException | LinkageError | RuntimeException ignored) { }
            INSTANCE=instance;
            MARK=mark;
        }
        static boolean available() { return !failed && INSTANCE!=null && MARK!=null; }
        static void mark(TextureAtlasSprite sprite) {
            if (!available()) return;
            try { MARK.invoke(INSTANCE,sprite); }
            catch (ReflectiveOperationException | LinkageError | RuntimeException ignored) { failed=true; }
        }
    }

    private abstract static class ForwardingConsumer implements VertexConsumer {
        final VertexConsumer out;
        ForwardingConsumer(VertexConsumer out) { this.out=out; }
        final void emitVanillaQuad(PoseStack.Pose pose, BakedQuad quad, float[] brightness,
                float r,float g,float b,float a,int[] lights,int overlay,boolean readColor) {
            VertexConsumer.super.putBulkData(pose,quad,brightness,r,g,b,a,lights,overlay,readColor);
        }
        @Override public VertexConsumer setColor(int r,int g,int b,int a) { out.setColor(r,g,b,a); return this; }
        @Override public VertexConsumer setUv(float u,float v) { out.setUv(u,v); return this; }
        @Override public VertexConsumer setUv1(int u,int v) { out.setUv1(u,v); return this; }
        @Override public VertexConsumer setUv2(int u,int v) { out.setUv2(u,v); return this; }
        @Override public VertexConsumer setNormal(float nx,float ny,float nz) { out.setNormal(nx,ny,nz); return this; }
    }

    private static final class PlantConsumer extends ForwardingConsumer {
        private final Frame frame;
        private final double worldX,worldY,worldZ;
        private int[] data;
        private int vertex,stride,mode;
        private float vMin,vMax;
        private Matrix4f matrix;
        private float dx,dy,dz;

        PlantConsumer(VertexConsumer out, Frame frame, double x,double y,double z) {
            super(out);
            this.frame=frame;
            worldX=x; worldY=y; worldZ=z;
        }

        private static final float[] FULL_BRIGHTNESS = {1.0F,1.0F,1.0F,1.0F};
        private final int[] uniformLights = new int[4];

        @Override public void putBulkData(PoseStack.Pose pose,BakedQuad quad,float r,float g,float b,float a,
                int light,int overlay) {
            TextureAtlasSprite sprite=quad.getSprite();
            if (sprite==null || !PROFILES.containsKey(sprite.contents().name())) {
                out.putBulkData(pose,quad,r,g,b,a,light,overlay);
                return;
            }
            java.util.Arrays.fill(uniformLights,light);
            putBulkData(pose,quad,FULL_BRIGHTNESS,r,g,b,a,uniformLights,overlay,false);
        }

        @Override public void putBulkData(PoseStack.Pose pose, BakedQuad quad,
                float[] brightness,float r,float g,float b,float a,int[] lights,int overlay,boolean readColor) {
            TextureAtlasSprite sprite=quad.getSprite();
            Integer profile=sprite==null ? null : PROFILES.get(sprite.contents().name());
            int[] vertices=quad.getVertices();
            if (profile==null || vertices.length%4!=0 || vertices.length/4<6 || sprite.getV1()<=sprite.getV0()) {
                // In particular flower pots, their dirt, and snow overlays are
                // emitted with the original geometry and vertex writing path.
                out.putBulkData(pose,quad,brightness,r,g,b,a,lights,overlay,readColor);
                return;
            }
            frame.mark(sprite);
            data=vertices;
            stride=vertices.length/4;
            vertex=0;
            mode=profile;
            vMin=sprite.getV0();vMax=sprite.getV1();
            matrix=pose.pose();
            // The default emitter retains tint, lightmap, normals and UVs.
            // Only our final position calls below change the visual vertices.
            try { emitVanillaQuad(pose,quad,brightness,r,g,b,a,lights,overlay,readColor); }
            finally { data=null; matrix=null; }
        }

        private void displacement() {
            dx=dy=dz=0.0F;
            if (data==null || vertex>=4) return;
            int base=vertex++*stride;
            float x=Float.intBitsToFloat(data[base]);
            float y=Float.intBitsToFloat(data[base+1]);
            float z=Float.intBitsToFloat(data[base+2]);
            float v=Float.intBitsToFloat(data[base+5]);
            if (!Float.isFinite(x)||!Float.isFinite(y)||!Float.isFinite(z)||!Float.isFinite(v)) return;
            float height=Math.max(0.0F,Math.min(1.0F,(vMax-v)/(vMax-vMin)));
            float amplitude=CarrierWindMotion.plantAmplitude(mode,height,y);
            if (amplitude==0.0F) return;
            double angle=CarrierWindMotion.plantAngle(mode,worldY+y,frame.phases);
            float localX=(float)Math.sin(worldX+x+angle)*amplitude;
            float localZ=(float)Math.cos(worldZ+z+angle)*amplitude;
            // Pose already includes the carrier's interpolated translation.
            // Transform only the displacement (w=0), never translate twice.
            dx=matrix.m00()*localX+matrix.m20()*localZ;
            dy=matrix.m01()*localX+matrix.m21()*localZ;
            dz=matrix.m02()*localX+matrix.m22()*localZ;
        }

        @Override public void addVertex(float x,float y,float z,int color,float u,float v,
                int overlay,int light,float nx,float ny,float nz) {
            displacement();
            out.addVertex(x+dx,y+dy,z+dz,color,u,v,overlay,light,nx,ny,nz);
        }

        @Override public VertexConsumer addVertex(float x,float y,float z) {
            displacement();
            out.addVertex(x+dx,y+dy,z+dz);
            return this;
        }
    }

    private static final class FluidConsumer extends ForwardingConsumer {
        private final PoseStack.Pose pose;
        private final int sectionX,sectionY,sectionZ;
        private final double worldX,worldZ;
        private final boolean water;
        private final CarrierWindMotion.Phases phases;

        FluidConsumer(VertexConsumer out,PoseStack.Pose pose,BlockPos offset,double x,double z,
                boolean water,CarrierWindMotion.Phases phases) {
            super(out);
            this.pose=pose;
            sectionX=offset.getX()&15; sectionY=offset.getY()&15; sectionZ=offset.getZ()&15;
            worldX=x;worldZ=z;this.water=water;this.phases=phases;
        }

        @Override public VertexConsumer addVertex(float x,float y,float z) {
            // LiquidBlockRenderer emits section-local coordinates. Our caller
            // has already translated the pose to this block, so remove only
            // that block's within-section origin, including negative offsets.
            float lx=x-sectionX, ly=y-sectionY, lz=z-sectionZ;
            ly+=CarrierWindMotion.fluidOffset(water,ly,worldX+lx,worldZ+lz,phases);
            out.addVertex(pose.pose(),lx,ly,lz);
            out.setUv1(OverlayTexture.NO_OVERLAY & 0xFFFF, OverlayTexture.NO_OVERLAY >>> 16);
            return this;
        }

        @Override public VertexConsumer setNormal(float nx,float ny,float nz) {
            out.setNormal(pose,nx,ny,nz);
            return this;
        }

        @Override public VertexConsumer setUv1(int u,int v) {
            // Terrain fluid vertices have no overlay field. The entity buffer
            // gets NO_OVERLAY exactly once in addVertex instead.
            return this;
        }
    }
}

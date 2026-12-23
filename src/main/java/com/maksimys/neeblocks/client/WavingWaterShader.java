package com.maksimys.neeblocks.client;

import com.maksimys.neeblocks.NeeblocksMod;
import com.mojang.blaze3d.shaders.Uniform;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;

import java.io.IOException;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

/** Client-only terrain shader selection. No changes to block states, collision or chunk meshes. */
@EventBusSubscriber(modid = "neeblocks", value = Dist.CLIENT)
public final class WavingWaterShader {
    private static final ResourceLocation WATER_STILL = sprite("water_still");
    private static final ResourceLocation WATER_FLOW = sprite("water_flow");
    private static final ResourceLocation WATER_OVERLAY = sprite("water_overlay");
    private static final ResourceLocation LAVA_STILL = sprite("lava_still");
    private static final ResourceLocation LAVA_FLOW = sprite("lava_flow");
    private static final double TAU = Math.PI * 2.0;
    private static volatile ShaderInstance water, lava, solid, plants, plantsMipped;
    // Fail closed until shader registration has explicitly selected the vanilla pipeline.
    private static volatile boolean terrainShadersAllowed;
    private static final boolean SNOW_ENABLED = true;
    private static boolean plantsReady, plantsMippedReady, solidReady;
    private static final SnowFrostProgress FROST = new SnowFrostProgress();

    private WavingWaterShader() {}
    private static ResourceLocation sprite(String name) { return ResourceLocation.withDefaultNamespace("block/" + name); }

    @SubscribeEvent
    public static void registerShaders(RegisterShadersEvent event) {
        terrainShadersAllowed = false;
        water = lava = solid = plants = plantsMipped = null;
        plantsReady = plantsMippedReady = solidReady = false;
        if (usesAlternativeRenderer()) {
            return;
        }
        terrainShadersAllowed = true;
        register(event, "waving_water", s -> has(s, "WaterStillUV", "WaterFlowUV", "WaterOverlayUV"), s -> water = s);
        // The solid terrain layer contains lava and, with Fast graphics, leaves.
        // Register a lean lava-only variant and a combined variant for leaf animation.
        if (lavaEnabled()) {
            register(event, "waving_lava", s -> has(s, "LavaStillUV", "LavaFlowUV"), s -> lava = s);
        }
        if (leavesEnabled() || SNOW_ENABLED) {
            register(event, "waving_solid", s -> has(s, "LavaStillUV", "LavaFlowUV", "CameraPhaseY", "SnowFrost") && WavingPlantAtlas.hasUniforms(s, true), s -> solid = s);
        }
        if (plantsEnabled() || leavesEnabled() || SNOW_ENABLED) {
            register(event, "waving_plants_cutout", s -> has(s, "CameraPhaseY", "SnowFrost") && WavingPlantAtlas.hasUniforms(s, false), s -> plants = s);
            register(event, "waving_plants_cutout_mipped", s -> has(s, "CameraPhaseY", "SnowFrost") && WavingPlantAtlas.hasUniforms(s, false), s -> plantsMipped = s);
        }
    }

    /** Advance once per client tick, not once per terrain pass or frame. */
    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (!SNOW_ENABLED || minecraft.level == null) {
            FROST.update(null, 0.0F, false);
            return;
        }
        // The weather level already fades in/out. isRaining() is a threshold
        // on it, not the start/end of the transition. Do not truncate either fade.
        float precipitation = minecraft.level.dimensionType().hasSkyLight()
                ? minecraft.level.getRainLevel(1.0F) : 0.0F;
        FROST.update(minecraft.level, precipitation, minecraft.isPaused());
    }

    private static boolean plantsEnabled() { return true; }
    private static boolean leavesEnabled() { return true; }
    private static boolean lavaEnabled() { return true; }

    private static boolean has(ShaderInstance shader, String... names) {
        for (String name : names) if (shader.getUniform(name) == null) return false;
        return true;
    }

    private static void register(RegisterShadersEvent event, String name, Predicate<ShaderInstance> check,
                                 Consumer<ShaderInstance> accept) {
        try {
            event.registerShader(new ShaderInstance(event.getResourceProvider(),
                    ResourceLocation.fromNamespaceAndPath("neeblocks", name), DefaultVertexFormat.BLOCK), loaded -> {
                if (loaded.GAME_TIME != null && has(loaded, "CameraPhase") && check.test(loaded)) {
                    accept.accept(loaded);
                } else {
                    NeeblocksMod.LOGGER.warn("[Neeblocks] Missing uniforms in {}; using vanilla shader", name);
                }
            });
        } catch (IOException | RuntimeException e) {
            NeeblocksMod.LOGGER.warn("[Neeblocks] Could not load {}; using vanilla shader", name, e);
        }
    }

    private static boolean usesAlternativeRenderer() {
        ModList mods = ModList.get();
        return mods.isLoaded("sodium") || mods.isLoaded("embeddium") || mods.isLoaded("rubidium")
                || mods.isLoaded("iris") || mods.isLoaded("oculus") || mods.isLoaded("optifine");
    }

    public static float frostProgress() { return FROST.amountFor(Minecraft.getInstance().level); }

    /** Called once per matching vanilla terrain pass, before vanilla sets standard uniforms. */
    public static ShaderInstance select(RenderType layer, ShaderInstance vanilla, double cameraX, double cameraY, double cameraZ) {
        if (!terrainShadersAllowed) return vanilla;
        Minecraft minecraft = Minecraft.getInstance();
        if (vanilla == null || minecraft.level == null) return vanilla;
        ShaderInstance active;
        if (layer == RenderType.translucent() && vanilla == GameRenderer.getRendertypeTranslucentShader()) active = water;
        else if (layer == RenderType.solid() && vanilla == GameRenderer.getRendertypeSolidShader()) active = solid != null ? solid : lava;
        else if (layer == RenderType.cutout() && vanilla == GameRenderer.getRendertypeCutoutShader()) active = plants;
        else if (layer == RenderType.cutoutMipped() && vanilla == GameRenderer.getRendertypeCutoutMippedShader()) active = plantsMipped;
        else return vanilla;
        if (active == null) return vanilla;
        Function<ResourceLocation, TextureAtlasSprite> atlas = minecraft.getTextureAtlas(TextureAtlas.LOCATION_BLOCKS);
        if (active == water) {
            setSpriteBounds(active.getUniform("WaterStillUV"), atlas.apply(WATER_STILL), WATER_STILL);
            setSpriteBounds(active.getUniform("WaterFlowUV"), atlas.apply(WATER_FLOW), WATER_FLOW);
            setSpriteBounds(active.getUniform("WaterOverlayUV"), atlas.apply(WATER_OVERLAY), WATER_OVERLAY);
        } else if (active == lava || active == solid) {
            setSpriteBounds(active.getUniform("LavaStillUV"), lavaEnabled() ? atlas.apply(LAVA_STILL) : null, LAVA_STILL);
            setSpriteBounds(active.getUniform("LavaFlowUV"), lavaEnabled() ? atlas.apply(LAVA_FLOW) : null, LAVA_FLOW);
            if (active == solid && !solidReady) {
                WavingPlantAtlas.upload(active, atlas, true, false, leavesEnabled());
                solidReady = true;
            }
        } else if (active == plants && !plantsReady) {
            WavingPlantAtlas.upload(active, atlas, false, plantsEnabled(), leavesEnabled());
            plantsReady = true;
        } else if (active == plantsMipped && !plantsMippedReady) {
            WavingPlantAtlas.upload(active, atlas, false, plantsEnabled(), leavesEnabled());
            plantsMippedReady = true;
        }
        active.getUniform("CameraPhase").set((float) Math.IEEEremainder(cameraX, TAU),
                (float) Math.IEEEremainder(cameraZ, TAU));
        if (active == solid || active == plants || active == plantsMipped) active.getUniform("CameraPhaseY").set((float) Math.IEEEremainder(cameraY, TAU));
        if (active == solid || active == plants || active == plantsMipped) {
            active.getUniform("SnowFrost").set(SNOW_ENABLED ? FROST.amountFor(minecraft.level) : 0.0F);
        }
        return active;
    }

    /** Select exactly the same program for a moving block layer. No shader is swapped globally. */
    static ShaderInstance carrierShader(RenderType layer, double x, double y, double z) {
        if (!terrainShadersAllowed) return null;
        ShaderInstance vanilla = vanillaFor(layer);
        ShaderInstance selected = select(layer, vanilla, x, y, z);
        return selected != null && selected.getUniform("ChunkOffset") != null ? selected : vanilla;
    }

    static boolean carrierEffects(RenderType layer) {
        if (!carrierRenderingEnabled()) return false;
        ShaderInstance active = layer == RenderType.solid() ? solid
                : layer == RenderType.cutout() ? plants
                : layer == RenderType.cutoutMipped() ? plantsMipped : null;
        return active != null && active.getUniform("ChunkOffset") != null;
    }

    static boolean carrierRenderingEnabled() {
        return terrainShadersAllowed
                && (water != null || lava != null || solid != null || plants != null || plantsMipped != null);
    }

    static ShaderInstance vanillaFor(RenderType layer) {
        if (layer == RenderType.solid()) return GameRenderer.getRendertypeSolidShader();
        if (layer == RenderType.cutout()) return GameRenderer.getRendertypeCutoutShader();
        if (layer == RenderType.cutoutMipped()) return GameRenderer.getRendertypeCutoutMippedShader();
        if (layer == RenderType.translucent()) return GameRenderer.getRendertypeTranslucentShader();
        return null;
    }

    /** Chunk workers only mark layers whose frost-capable shader was successfully registered. */
    public static boolean canMarkFrost(RenderType layer) {
        return terrainShadersAllowed && SNOW_ENABLED && hasTerrainMarkers(layer);
    }

    public static boolean canMarkAzalea(RenderType layer) {
        return terrainShadersAllowed && plantsEnabled() && ((layer == RenderType.cutout() && plants != null)
                || (layer == RenderType.cutoutMipped() && plantsMipped != null));
    }

    private static boolean hasTerrainMarkers(RenderType layer) {
        return ((layer == RenderType.solid() && solid != null)
                || (layer == RenderType.cutout() && plants != null)
                || (layer == RenderType.cutoutMipped() && plantsMipped != null));
    }

    private static void setSpriteBounds(Uniform uniform, TextureAtlasSprite sprite, ResourceLocation expected) {
        if (sprite == null || !expected.equals(sprite.contents().name())) uniform.set(2f, 2f, -1f, -1f);
        else uniform.set(sprite.getU0(), sprite.getV0(), sprite.getU1(), sprite.getV1());
    }
}

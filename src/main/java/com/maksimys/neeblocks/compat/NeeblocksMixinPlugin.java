package com.maksimys.neeblocks.compat;

import java.util.List;
import java.util.Set;
import net.neoforged.fml.loading.FMLLoader;
import net.neoforged.fml.loading.LoadingModList;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/** Keeps the vanilla terrain shader hook out of replacement renderers. */
public final class NeeblocksMixinPlugin implements IMixinConfigPlugin {
    private static final String TERRAIN_MIXIN =
            "com.maksimys.neeblocks.mixin.WavingWaterTerrainMixin";
    private static final List<String> ALTERNATIVE_RENDERERS = List.of(
            "sodium", "embeddium", "rubidium", "iris", "oculus", "optifine");
    private static final System.Logger LOGGER = System.getLogger("Neeblocks/MixinCompatibility");

    @Override public void onLoad(String mixinPackage) {}
    @Override public String getRefMapperConfig() { return null; }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        String name = mixinClassName.substring(mixinClassName.lastIndexOf('.') + 1);
        if (name.equals("SodiumWindSourceMixin") || name.equals("SodiumWindUniformMixin")
                || name.equals("SodiumSnowRenderMixin") || name.equals("SodiumRenderContextAccessor")
                || name.equals("SodiumFrostBitsMixin") || name.equals("SodiumFluidRenderMixin")) {
            LoadingModList mods = FMLLoader.getLoadingModList();
            return mods != null && mods.getModFileById("sodium") != null;
        }
        if (name.equals("VeilFrostBitsMixin")) {
            LoadingModList mods = FMLLoader.getLoadingModList();
            return mods != null && mods.getModFileById("veil") != null && mods.getModFileById("sodium") != null;
        }
        if (name.equals("IrisWindSourceMixin") || name.equals("IrisFrostBitsMixin")) {
            LoadingModList mods = FMLLoader.getLoadingModList();
            return mods != null && mods.getModFileById("iris") != null && mods.getModFileById("sodium") != null;
        }
        if (name.equals("FloataterFlywheelFallbackMixin")) {
            LoadingModList mods=FMLLoader.getLoadingModList();
            return mods!=null && mods.getModFileById("create")!=null && mods.getModFileById("flywheel")!=null;
        }
        if (!TERRAIN_MIXIN.equals(mixinClassName)) return true;
        // ModList.get() is not intended for this early loading phase. NeoForge's
        // discovery list is available before the game classes are transformed.
        LoadingModList mods = FMLLoader.getLoadingModList();
        if (mods == null) {
            LOGGER.log(System.Logger.Level.WARNING,
                    "Skipping vanilla terrain shader mixin: loading mod list is unavailable");
            return false;
        }
        for (String id : ALTERNATIVE_RENDERERS) {
            if (mods.getModFileById(id) != null) {
                return false;
            }
        }
        return true;
    }

    @Override public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}
    @Override public List<String> getMixins() {
        // Keep the existing mixins.json intact. Brewing is common to both sides;
        // the optional fluid target exists only when Sodium is installed.
        LoadingModList mods = FMLLoader.getLoadingModList();
        return mods != null && mods.getModFileById("sodium") != null
                ? List.of("SodiumFluidRenderMixin", "PotionBrewingMixin", "PotionContentsColorMixin")
                : List.of("PotionBrewingMixin", "PotionContentsColorMixin");
    }
    @Override public void preApply(String targetClassName, ClassNode targetClass,
            String mixinClassName, IMixinInfo mixinInfo) {}
    @Override public void postApply(String targetClassName, ClassNode targetClass,
            String mixinClassName, IMixinInfo mixinInfo) {}
}

package com.maksimys.neeblocks.client;

import com.mojang.blaze3d.shaders.Uniform;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** Exact atlas rectangles, grouped spatially to avoid a full sprite scan for most vertices. */
final class WavingPlantAtlas {
    private static final int LEAF = 12;
    private static final Map<ResourceLocation, Integer> PROFILES = createProfiles();
    private WavingPlantAtlas() {}

    private static Map<ResourceLocation, Integer> createProfiles() {
        Map<ResourceLocation, Integer> names = new LinkedHashMap<>();
        add(names, 0, "short_grass");
        add(names, 0, "fern");
        add(names, 0, "dead_bush");
        add(names, 0, "dandelion");
        add(names, 0, "poppy");
        add(names, 0, "blue_orchid");
        add(names, 0, "allium");
        add(names, 0, "azure_bluet");
        add(names, 0, "red_tulip");
        add(names, 0, "orange_tulip");
        add(names, 0, "white_tulip");
        add(names, 0, "pink_tulip");
        add(names, 0, "oxeye_daisy");
        add(names, 0, "cornflower");
        add(names, 0, "lily_of_the_valley");
        add(names, 0, "wither_rose");
        add(names, 0, "torchflower");
        add(names, 0, "oak_sapling");
        add(names, 0, "spruce_sapling");
        add(names, 0, "birch_sapling");
        add(names, 0, "jungle_sapling");
        add(names, 0, "acacia_sapling");
        add(names, 0, "dark_oak_sapling");
        add(names, 0, "cherry_sapling");
        add(names, 0, "mangrove_propagule");
        add(names, 0, "red_mushroom");
        add(names, 0, "brown_mushroom");
        add(names, 0, "crimson_fungus");
        add(names, 0, "warped_fungus");
        add(names, 0, "crimson_roots");
        add(names, 0, "warped_roots");
        add(names, 0, "nether_sprouts");
        add(names, 0, "seagrass");
        add(names, 5, "kelp");
        add(names, 5, "twisting_vines");
        add(names, 0, "bamboo_stage0");
        add(names, 0, "wheat_stage0");
        add(names, 0, "wheat_stage1");
        add(names, 0, "wheat_stage2");
        add(names, 0, "wheat_stage3");
        add(names, 0, "wheat_stage4");
        add(names, 0, "wheat_stage5");
        add(names, 0, "wheat_stage6");
        add(names, 0, "wheat_stage7");
        add(names, 0, "carrots_stage0");
        add(names, 0, "carrots_stage1");
        add(names, 0, "carrots_stage2");
        add(names, 0, "carrots_stage3");
        add(names, 0, "potatoes_stage0");
        add(names, 0, "potatoes_stage1");
        add(names, 0, "potatoes_stage2");
        add(names, 0, "potatoes_stage3");
        add(names, 0, "beetroots_stage0");
        add(names, 0, "beetroots_stage1");
        add(names, 0, "beetroots_stage2");
        add(names, 0, "beetroots_stage3");
        add(names, 0, "nether_wart_stage0");
        add(names, 0, "nether_wart_stage1");
        add(names, 0, "nether_wart_stage2");
        add(names, 0, "sweet_berry_bush_stage0");
        add(names, 0, "sweet_berry_bush_stage1");
        add(names, 0, "sweet_berry_bush_stage2");
        add(names, 0, "sweet_berry_bush_stage3");
        add(names, 0, "torchflower_crop_stage0");
        add(names, 0, "torchflower_crop_stage1");
        add(names, 1, "tall_grass_bottom");
        add(names, 1, "large_fern_bottom");
        add(names, 1, "lilac_bottom");
        add(names, 1, "rose_bush_bottom");
        add(names, 1, "peony_bottom");
        add(names, 1, "tall_seagrass_bottom");
        add(names, 1, "sunflower_bottom");
        add(names, 2, "tall_grass_top");
        add(names, 2, "large_fern_top");
        add(names, 2, "lilac_top");
        add(names, 2, "rose_bush_top");
        add(names, 2, "peony_top");
        add(names, 2, "tall_seagrass_top");
        add(names, 2, "sunflower_top");
        add(names, 3, "hanging_roots");
        add(names, 13, "spore_blossom");
        add(names, 5, "weeping_vines");
        add(names, 5, "cave_vines");
        add(names, 5, "cave_vines_lit");
        add(names, 4, "sunflower_front");
        add(names, 4, "sunflower_back");
        add(names, 5, "twisting_vines_plant");
        add(names, 5, "weeping_vines_plant");
        add(names, 5, "cave_vines_plant");
        add(names, 5, "cave_vines_plant_lit");
        add(names, 5, "sugar_cane");
        add(names, 5, "kelp_plant");
        add(names, 5, "big_dripleaf_top");
        add(names, 5, "big_dripleaf_stem");
        add(names, 5, "big_dripleaf_side");
        add(names, 5, "big_dripleaf_tip");
        add(names, 6, "vine");
        add(names, 7, "sea_pickle");
        add(names, 8, "pink_petals");
        add(names, 8, "pink_petals_stem");
        add(names, 9, "azalea_side");
        add(names, 9, "flowering_azalea_side");
        add(names, 10, "azalea_top");
        add(names, 10, "flowering_azalea_top");
        add(names, 0, "azalea_plant");
        add(names, 0, "pitcher_crop_bottom_stage_1");
        add(names, 0, "pitcher_crop_bottom_stage_2");
        add(names, 1, "pitcher_crop_bottom_stage_3");
        add(names, 1, "pitcher_crop_bottom_stage_4");
        add(names, 1, "small_dripleaf_stem_bottom");
        add(names, 2, "pitcher_crop_top_stage_3");
        add(names, 2, "pitcher_crop_top_stage_4");
        add(names, 11, "small_dripleaf_top");
        add(names, 11, "small_dripleaf_side");
        add(names, 11, "small_dripleaf_stem_top");
        add(names, 12, "oak_leaves");
        add(names, 12, "spruce_leaves");
        add(names, 12, "birch_leaves");
        add(names, 12, "jungle_leaves");
        add(names, 12, "acacia_leaves");
        add(names, 12, "dark_oak_leaves");
        add(names, 12, "mangrove_leaves");
        add(names, 12, "cherry_leaves");
        add(names, 12, "azalea_leaves");
        add(names, 12, "flowering_azalea_leaves");
        return names;
    }

    static Map<ResourceLocation, Integer> profiles() { return java.util.Collections.unmodifiableMap(PROFILES); }

    private static void add(Map<ResourceLocation, Integer> names, int mode, String path) {
        names.put(ResourceLocation.withDefaultNamespace("block/" + path), mode);
    }

    static boolean hasUniforms(ShaderInstance shader, boolean solid) {
        int GROUPS = solid ? 4 : 8, PER_GROUP = solid ? 3 : 18;
        for (int i = 0; i < GROUPS; i++) if (shader.getUniform("PlantGroup" + i) == null) return false;
        for (int i = 0; i < GROUPS * PER_GROUP; i++) if (shader.getUniform("PlantRect" + i) == null) return false;
        return true;
    }

    private record Rect(float u0, float v0, float u1, float v1, int mode) {}

    static void upload(ShaderInstance shader, Function<ResourceLocation, TextureAtlasSprite> atlas,
                       boolean solid, boolean plantsEnabled, boolean leavesEnabled) {
        int GROUPS = solid ? 4 : 8, PER_GROUP = solid ? 3 : 18;
        List<Rect> rects = new ArrayList<>();
        for (var entry : PROFILES.entrySet()) {
            boolean leaf = entry.getValue() == LEAF;
            if (leaf ? !leavesEnabled : solid || !plantsEnabled) continue;
            TextureAtlasSprite s = atlas.apply(entry.getKey());
            if (s != null && entry.getKey().equals(s.contents().name()) && s.getU1() > s.getU0() && s.getV1() > s.getV0()) {
                rects.add(new Rect(s.getU0(), s.getV0(), s.getU1(), s.getV1(), entry.getValue()));
            }
        }
        if (rects.size() > GROUPS * PER_GROUP) throw new IllegalStateException("Too many plant sprites");
        partition(shader, rects, 0, GROUPS, PER_GROUP);
    }

    private static void partition(ShaderInstance shader, List<Rect> rects, int start, int count, int PER_GROUP) {
        if (count == 1) {
            float u0 = 2, v0 = 2, u1 = -1, v1 = -1;
            for (int i = 0; i < PER_GROUP; i++) {
                Uniform u = shader.getUniform("PlantRect" + (start * PER_GROUP + i));
                if (i >= rects.size()) { u.set(2f, 2f, -1f, -1f); continue; }
                Rect r = rects.get(i);
                u.set(r.u0 + r.mode, r.v0, r.u1, r.v1);
                u0 = Math.min(u0, r.u0); v0 = Math.min(v0, r.v0);
                u1 = Math.max(u1, r.u1); v1 = Math.max(v1, r.v1);
            }
            shader.getUniform("PlantGroup" + start).set(u0, v0, u1, v1);
            return;
        }
        float minX = 2, minY = 2, maxX = -1, maxY = -1;
        for (Rect r : rects) {
            float x = r.u0 + r.u1, y = r.v0 + r.v1;
            minX = Math.min(minX, x); maxX = Math.max(maxX, x);
            minY = Math.min(minY, y); maxY = Math.max(maxY, y);
        }
        List<Rect> sorted = new ArrayList<>(rects);
        sorted.sort(maxX - minX >= maxY - minY
                ? Comparator.comparingDouble(r -> r.u0 + r.u1)
                : Comparator.comparingDouble(r -> r.v0 + r.v1));
        int half = count / 2, mid = sorted.size() / 2;
        partition(shader, sorted.subList(0, mid), start, half, PER_GROUP);
        partition(shader, sorted.subList(mid, sorted.size()), start + half, half, PER_GROUP);
    }
}

package com.maksimys.neeblocks.init;

import com.maksimys.neeblocks.NeeblocksMod;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;

import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@EventBusSubscriber
public class CreativeTabOrdering {

    private static final CreativeModeTab.TabVisibility VISIBILITY =
            CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS;

    private static final String[] SHAPE_SUFFIXES = {
            "_stairs",
            "_slab",
            "_wall",
            "_fence"
    };

    private static final String[] MATERIAL_PREFIXES = {
            "mossy_",
            "cracked_",
            "polished_",
            "chiseled_",
            "smooth_"
    };

    private static final String[] MATERIAL_SUFFIXES = {
            "_bricks",
            "_tiles"
    };

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void sortCreativeTab(
            BuildCreativeModeTabContentsEvent event
    ) {

        if (event.getTabKey() == CreativeModeTabs.INGREDIENTS) {
            sortIngredients(event);
            return;
        }

        if (event.getTabKey() == CreativeModeTabs.REDSTONE_BLOCKS) {
    		sortRedstoneBlocks(event);
    		return;
	}

        if (!isSortableBlockTab(event)) {
            return;
        }

        sortBlocksInCurrentTab(event);
    }

	private static void sortRedstoneBlocks(
        	BuildCreativeModeTabContentsEvent event
	) {

    	ItemStack shiftcore =
            	NeeblocksModBlocks.SHIFTCORE
                    	.get()
                    	.asItem()
                    	.getDefaultInstance();

    	if (!event.getParentEntries().contains(shiftcore)) {
        	return;
    	}

    	ItemStack stickyPiston =
            	findItem(
                    	event,
                    	"minecraft",
                    	"sticky_piston"
            	);

    	if (stickyPiston == null) {
        	return;
    	}

    	event.remove(
            	shiftcore,
            	VISIBILITY
    	);

    	event.insertAfter(
            	stickyPiston,
            	shiftcore,
            	VISIBILITY
    	);
	}

    private static boolean isSortableBlockTab(
            BuildCreativeModeTabContentsEvent event
    ) {

        return event.getTabKey() == CreativeModeTabs.BUILDING_BLOCKS
                || event.getTabKey() == CreativeModeTabs.COLORED_BLOCKS
                || event.getTabKey() == CreativeModeTabs.NATURAL_BLOCKS;
    }

    private static void sortBlocksInCurrentTab(
            BuildCreativeModeTabContentsEvent event
    ) {

        List<Block> modBlocks =
                new ArrayList<>();

        for (var holder :
                NeeblocksModBlocks.REGISTRY.getEntries()) {

            Block block =
                    holder.get();

            ItemStack stack =
                    block.asItem().getDefaultInstance();

            if (event.getParentEntries().contains(stack)) {
                modBlocks.add(block);
            }
        }

        if (modBlocks.isEmpty()) {
            return;
        }

        Map<String, Block> baseBlocks =
                new LinkedHashMap<>();

        Map<String, List<Block>> shapeFamilies =
                new LinkedHashMap<>();

        for (Block block : modBlocks) {

            String name =
                    getBlockName(block);

            String shapeBase =
                    getShapeBase(name);

            if (shapeBase == null) {

                baseBlocks.put(
                        name,
                        block
                );

            } else {

                shapeFamilies
                        .computeIfAbsent(
                                shapeBase,
                                key -> new ArrayList<>()
                        )
                        .add(block);
            }
        }

        for (Block block : modBlocks) {

            event.remove(
                    block.asItem().getDefaultInstance(),
                    VISIBILITY
            );
        }

        Set<String> insertedBases =
                new HashSet<>();

        List<Block> pendingDerived =
                new ArrayList<>();

        for (Block block :
                baseBlocks.values()) {

            String name =
                    getBlockName(block);

            String parent =
                    getMaterialParent(name);

            if (parent == null) {

                event.accept(
                        block.asItem().getDefaultInstance(),
                        VISIBILITY
                );

                insertedBases.add(name);

            } else {

                pendingDerived.add(block);
            }
        }

        Map<String, ItemStack> lastChildByParent =
                new HashMap<>();

        while (!pendingDerived.isEmpty()) {

            Set<String> availableAtStart =
                    new HashSet<>(insertedBases);

            List<Block> insertedThisRound =
                    new ArrayList<>();

            for (Block block :
                    pendingDerived) {

                String name =
                        getBlockName(block);

                String parentConcept =
                        getMaterialParent(name);

                if (parentConcept == null) {
                    continue;
                }

                String modParentName =
                        findModBaseName(
                                baseBlocks,
                                parentConcept
                        );

                if (modParentName != null) {

                    if (!availableAtStart.contains(modParentName)) {
                        continue;
                    }

                    ItemStack parentStack =
                            findItem(
                                    event,
                                    NeeblocksMod.MODID,
                                    modParentName
                            );

                    if (parentStack == null) {
                        continue;
                    }

                    String parentKey =
                            "mod:" + modParentName;

                    ItemStack anchor =
                            lastChildByParent.getOrDefault(
                                    parentKey,
                                    parentStack
                            );

                    ItemStack stack =
                            block.asItem().getDefaultInstance();

                    event.insertAfter(
                            anchor,
                            stack,
                            VISIBILITY
                    );

                    lastChildByParent.put(
                            parentKey,
                            stack
                    );

                    insertedBases.add(name);
                    insertedThisRound.add(block);

                    continue;
                }

                String vanillaParentPath =
                        findVanillaBasePath(
                                event,
                                parentConcept
                        );

                if (vanillaParentPath == null) {
                    continue;
                }

                relocateVanillaCrackedVariant(
                        event,
                        vanillaParentPath
                );

                ItemStack vanillaTail =
                        findVanillaFamilyTail(
                                event,
                                vanillaParentPath
                        );

                if (vanillaTail == null) {
                    continue;
                }

                String parentKey =
                        "minecraft:" + vanillaParentPath;

                ItemStack anchor =
                        lastChildByParent.getOrDefault(
                                parentKey,
                                vanillaTail
                        );

                ItemStack stack =
                        block.asItem().getDefaultInstance();

                event.insertAfter(
                        anchor,
                        stack,
                        VISIBILITY
                );

                lastChildByParent.put(
                        parentKey,
                        stack
                );

                insertedBases.add(name);
                insertedThisRound.add(block);
            }

            pendingDerived.removeAll(
                    insertedThisRound
            );

            if (insertedThisRound.isEmpty()) {

                Block fallback =
                        pendingDerived.remove(0);

                String name =
                        getBlockName(fallback);

                event.accept(
                        fallback.asItem().getDefaultInstance(),
                        VISIBILITY
                );

                insertedBases.add(name);
            }
        }

        for (Map.Entry<String, List<Block>> entry :
                shapeFamilies.entrySet()) {

            String family =
                    entry.getKey();

            List<Block> shapes =
                    entry.getValue();

            ItemStack baseStack = null;
            String actualBasePath = null;

            String modBaseName =
                    findModBaseName(
                            baseBlocks,
                            family
                    );

            if (modBaseName != null) {

                baseStack =
                        findItem(
                                event,
                                NeeblocksMod.MODID,
                                modBaseName
                        );

                if (baseStack != null) {
                    actualBasePath = modBaseName;
                }
            }

            if (baseStack == null) {

                String vanillaBasePath =
                        findVanillaBasePath(
                                event,
                                family
                        );

                if (vanillaBasePath != null) {

                    relocateVanillaCrackedVariant(
                            event,
                            vanillaBasePath
                    );

                    baseStack =
                            findItem(
                                    event,
                                    "minecraft",
                                    vanillaBasePath
                            );

                    if (baseStack != null) {
                        actualBasePath = vanillaBasePath;
                    }
                }
            }

            if (baseStack == null
                    || actualBasePath == null) {

                continue;
            }

            shapes.sort(
                    (a, b) ->
                            Integer.compare(
                                    shapeOrder(
                                            getBlockName(a)
                                    ),
                                    shapeOrder(
                                            getBlockName(b)
                                    )
                            )
            );

            insertShapesInCorrectOrder(
                    event,
                    baseStack,
                    actualBasePath,
                    shapes
            );
        }
    }

    private static void sortIngredients(
            BuildCreativeModeTabContentsEvent event
    ) {

        ItemStack redNetherBrick =
                NeeblocksModItems.RED_NETHER_BRICK
                        .get()
                        .getDefaultInstance();

        if (!event.getParentEntries().contains(redNetherBrick)) {
            return;
        }

        ItemStack netherBrick =
                findItem(
                        event,
                        "minecraft",
                        "nether_brick"
                );

        if (netherBrick == null) {
            return;
        }

        event.remove(
                redNetherBrick,
                VISIBILITY
        );

        event.insertAfter(
                netherBrick,
                redNetherBrick,
                VISIBILITY
        );
    }

    private static void insertShapesInCorrectOrder(
            BuildCreativeModeTabContentsEvent event,
            ItemStack baseStack,
            String basePath,
            List<Block> shapes
    ) {

        List<String> stems =
                getShapeStems(basePath);

        ItemStack woolCarpet =
                findWoolCarpet(
                        event,
                        basePath
                );

        if (woolCarpet != null) {

            event.remove(
                    woolCarpet,
                    VISIBILITY
            );
        }

        for (Block block : shapes) {

            String modShapeName =
                    getBlockName(block);

            int desiredRank =
                    shapeOrder(modShapeName);

            ItemStack insertBefore = null;
            ItemStack insertAfter = baseStack;

            boolean foundBase = false;

            for (ItemStack current :
                    event.getParentEntries()) {

                if (!foundBase) {

                    if (current.getItem()
                            == baseStack.getItem()) {

                        foundBase = true;
                    }

                    continue;
                }

                ResourceLocation id =
                        BuiltInRegistries.ITEM.getKey(
                                current.getItem()
                        );

                String path =
                        id.getPath();

                int currentRank =
                        getShapeRankForFamily(
                                path,
                                stems
                        );

                if (currentRank < 0) {
                    continue;
                }

                if (currentRank > desiredRank) {

                    insertBefore = current;
                    break;
                }

                insertAfter = current;
            }

            ItemStack newStack =
                    block.asItem().getDefaultInstance();

            if (insertBefore != null) {

                event.insertBefore(
                        insertBefore,
                        newStack,
                        VISIBILITY
                );

            } else {

                event.insertAfter(
                        insertAfter,
                        newStack,
                        VISIBILITY
                );
            }
        }

        if (woolCarpet != null) {

            ItemStack carpetAnchor =
                    findLastFamilyEntryAtOrBelowRank(
                            event,
                            baseStack,
                            stems,
                            2
                    );

            event.insertAfter(
                    carpetAnchor,
                    woolCarpet,
                    VISIBILITY
            );
        }
    }

    private static ItemStack findWoolCarpet(
            BuildCreativeModeTabContentsEvent event,
            String basePath
    ) {

        if (!basePath.endsWith("_wool")) {
            return null;
        }

        String color =
                basePath.substring(
                        0,
                        basePath.length()
                                - "_wool".length()
                );

        return findItem(
                event,
                "minecraft",
                color + "_carpet"
        );
    }

    private static ItemStack findLastFamilyEntryAtOrBelowRank(
            BuildCreativeModeTabContentsEvent event,
            ItemStack baseStack,
            List<String> stems,
            int maximumRank
    ) {

        ItemStack result =
                baseStack;

        boolean foundBase =
                false;

        for (ItemStack current :
                event.getParentEntries()) {

            if (!foundBase) {

                if (current.getItem()
                        == baseStack.getItem()) {

                    foundBase = true;
                }

                continue;
            }

            ResourceLocation id =
                    BuiltInRegistries.ITEM.getKey(
                            current.getItem()
                    );

            int rank =
                    getShapeRankForFamily(
                            id.getPath(),
                            stems
                    );

            if (rank >= 0
                    && rank <= maximumRank) {

                result = current;
            }
        }

        return result;
    }

    private static List<String> getShapeStems(
            String basePath
    ) {

        List<String> stems =
                new ArrayList<>();

        stems.add(basePath);

        if (basePath.endsWith("_bricks")) {

            stems.add(
                    basePath.substring(
                            0,
                            basePath.length() - 1
                    )
            );
        }

        if (basePath.endsWith("_tiles")) {

            stems.add(
                    basePath.substring(
                            0,
                            basePath.length() - 1
                    )
            );
        }

        if (basePath.endsWith("_block")) {

            stems.add(
                    basePath.substring(
                            0,
                            basePath.length()
                                    - "_block".length()
                    )
            );
        }

        return stems;
    }

    private static int getShapeRankForFamily(
            String path,
            List<String> stems
    ) {

        for (String stem :
                stems) {

            if (path.equals(
                    stem + "_stairs"
            )) {

                return 0;
            }

            if (path.equals(
                    stem + "_slab"
            )) {

                return 1;
            }

            if (path.equals(
                    stem + "_wall"
            )) {

                return 2;
            }

            if (path.equals(
                    stem + "_fence"
            )) {

                return 3;
            }
        }

        return -1;
    }

    private static String getBlockName(
            Block block
    ) {

        return BuiltInRegistries.BLOCK
                .getKey(block)
                .getPath();
    }

    private static String getShapeBase(
            String name
    ) {

        for (String suffix :
                SHAPE_SUFFIXES) {

            if (name.endsWith(suffix)) {

                return name.substring(
                        0,
                        name.length()
                                - suffix.length()
                );
            }
        }

        return null;
    }

    private static String getPrefixParent(
            String name
    ) {

        for (String prefix :
                MATERIAL_PREFIXES) {

            if (name.startsWith(prefix)) {

                return name.substring(
                        prefix.length()
                );
            }
        }

        return null;
    }

    private static String getMaterialParent(
            String name
    ) {

        if (name.startsWith(
                "mossy_cracked_"
        )) {

            return "mossy_"
                    + name.substring(
                            "mossy_cracked_".length()
                    );
        }

        String prefixParent =
                getPrefixParent(name);

        if (prefixParent != null) {
            return prefixParent;
        }

        for (String suffix :
                MATERIAL_SUFFIXES) {

            if (name.endsWith(suffix)) {

                return name.substring(
                        0,
                        name.length()
                                - suffix.length()
                );
            }
        }

        return null;
    }

    private static String findModBaseName(
            Map<String, Block> baseBlocks,
            String concept
    ) {

        if (baseBlocks.containsKey(concept)) {
            return concept;
        }

        String plural =
                concept + "s";

        if (baseBlocks.containsKey(plural)) {
            return plural;
        }

        String blockForm =
                concept + "_block";

        if (baseBlocks.containsKey(blockForm)) {
            return blockForm;
        }

        return null;
    }

    private static String findVanillaBasePath(
            BuildCreativeModeTabContentsEvent event,
            String concept
    ) {

		String blockForm =
            	concept + "_block";

    	if (findItem(
            	event,
            	"minecraft",
            	blockForm
    	) != null) {

        	return blockForm;
    	}

        if (findItem(
                event,
                "minecraft",
                concept
        ) != null) {

            return concept;
        }

        String plural =
                concept + "s";

        if (findItem(
                event,
                "minecraft",
                plural
        ) != null) {

            return plural;
        }

        return null;
    }

    private static void relocateVanillaCrackedVariant(
            BuildCreativeModeTabContentsEvent event,
            String vanillaPath
    ) {

        if (!vanillaPath.startsWith(
                "cracked_"
        )) {

            return;
        }

        String parentConcept =
                vanillaPath.substring(
                        "cracked_".length()
                );

        String parentPath =
                findVanillaBasePath(
                        event,
                        parentConcept
                );

        if (parentPath == null) {
            return;
        }

        if (parentPath.equals(vanillaPath)) {
            return;
        }

        ItemStack variant =
                findItem(
                        event,
                        "minecraft",
                        vanillaPath
                );

        if (variant == null) {
            return;
        }

        ItemStack parentTail =
                findVanillaFamilyTail(
                        event,
                        parentPath
                );

        if (parentTail == null) {
            return;
        }

        event.remove(
                variant,
                VISIBILITY
        );

        event.insertAfter(
                parentTail,
                variant,
                VISIBILITY
        );
    }

    private static ItemStack findVanillaFamilyTail(
            BuildCreativeModeTabContentsEvent event,
            String basePath
    ) {

        List<String> stems =
                getShapeStems(basePath);

        ItemStack result =
                null;

        for (ItemStack stack :
                event.getParentEntries()) {

            ResourceLocation id =
                    BuiltInRegistries.ITEM.getKey(
                            stack.getItem()
                    );

            if (!id.getNamespace()
                    .equals("minecraft")) {

                continue;
            }

            String path =
                    id.getPath();

            if (path.equals(basePath)) {

                result = stack;
                continue;
            }

            if (getShapeRankForFamily(
                    path,
                    stems
            ) >= 0) {

                result = stack;
            }
        }

        return result;
    }

    private static ItemStack findItem(
            BuildCreativeModeTabContentsEvent event,
            String namespace,
            String path
    ) {

        for (ItemStack stack :
                event.getParentEntries()) {

            ResourceLocation id =
                    BuiltInRegistries.ITEM.getKey(
                            stack.getItem()
                    );

            if (id.getNamespace()
                    .equals(namespace)
                    && id.getPath()
                    .equals(path)) {

                return stack;
            }
        }

        return null;
    }

    private static int shapeOrder(
            String name
    ) {

        if (name.endsWith(
                "_stairs"
        )) {

            return 0;
        }

        if (name.endsWith(
                "_slab"
        )) {

            return 1;
        }

        if (name.endsWith(
                "_wall"
        )) {

            return 2;
        }

        if (name.endsWith(
                "_fence"
        )) {

            return 3;
        }

        return 100;
    }
}
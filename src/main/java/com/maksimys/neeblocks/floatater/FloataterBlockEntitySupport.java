package com.maksimys.neeblocks.floatater;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import com.maksimys.neeblocks.NeeblocksMod;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.JukeboxBlockEntity;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Server-only snapshot of supported Block Entities. Their private NBT is
 * deliberately NOT sent via the carrier's SynchedEntityData. This prevents
 * container contents from being broadcast to nearby clients.
 *
 * Vanilla types retain their explicit allowlist; external types may use a
 * conservative, validated NBT snapshot path. This is not a movable-world engine.
 */
public final class FloataterBlockEntitySupport {
    public static final int MAX_BLOCK_ENTITIES = 256;
    public static final int MAX_NBT_TEXT_CHARS = 3_000_000;

    private static final Set<String> SUPPORTED = Set.of(
            "minecraft:chest", "minecraft:trapped_chest", "minecraft:barrel",
            "minecraft:shulker_box", "minecraft:furnace", "minecraft:blast_furnace",
            "minecraft:smoker", "minecraft:hopper", "minecraft:dispenser",
            "minecraft:chiseled_bookshelf", "minecraft:ender_chest",
            "minecraft:dropper", "minecraft:brewing_stand", "minecraft:crafter",
            "minecraft:decorated_pot", "minecraft:jukebox", "minecraft:lectern",
            "minecraft:sign", "minecraft:hanging_sign", "minecraft:banner",
            "minecraft:skull", "minecraft:campfire", "minecraft:comparator",
            "minecraft:daylight_detector",
            "minecraft:enchanting_table", "minecraft:bed",
            "minecraft:bell", "minecraft:conduit", "minecraft:beehive", "minecraft:beacon",
            "minecraft:sculk_catalyst", "minecraft:sculk_shrieker",
            "minecraft:sculk_sensor", "minecraft:calibrated_sculk_sensor");

    private FloataterBlockEntitySupport() {}

    private static boolean explicitlySupported(BlockEntity entity) {
        return SUPPORTED.contains(BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(entity.getType()).toString());
    }

    private static boolean swivel(BlockEntity entity) {
        return BuiltInRegistries.BLOCK.getKey(entity.getBlockState().getBlock()).toString().equals("simulated:swivel_bearing");
    }

    public static boolean supports(BlockEntity entity) {
        if (swivel(entity) && entity.getBlockState().getProperties().stream().anyMatch(
                p -> p.getName().equals("assembled") && "true".equals(String.valueOf(entity.getBlockState().getValue(p))))) return false;
        return explicitlySupported(entity)
                || (FloataterModdedBlockSupport.genericEntityType(entity)
                    && FloataterModdedBlockSupport.permitsReaction(entity.getBlockState()));
    }

    // Cargo already captured must remain recoverable even if a datapack later
    // changes eligibility. Only new capture is subject to the movable tags.
    private static boolean supportsRestore(BlockEntity entity) {
        return explicitlySupported(entity) || FloataterModdedBlockSupport.genericEntityType(entity);
    }

    /** Returns null on unsupported/oversized snapshots, before any source is removed. */
    public static Map<BlockPos, CompoundTag> snapshot(ServerLevel level, BlockPos origin,
                                                      Map<BlockPos, BlockState> selected) {
        Map<BlockPos, CompoundTag> result = new LinkedHashMap<>();
        long estimate = 0;
        for (BlockPos source : selected.keySet()) {
            BlockEntity be = level.getBlockEntity(source);
            if (be == null) {
                // A block with a BE but without a readable snapshot must not
                // be captured: restoring it would erase inventory/data.
                if (selected.get(source).hasBlockEntity()) {
                    NeeblocksMod.LOGGER.error("Floatater refused Block Entity block at {}: its snapshot is unavailable; source left untouched", source);
                    return null;
                }
                continue;
            }
            if (!supports(be) || result.size() >= MAX_BLOCK_ENTITIES) {
                NeeblocksMod.LOGGER.warn("Floatater refused Block Entity {} at {} (supported={}; maximum={})",
                        be.getType(), source, supports(be), MAX_BLOCK_ENTITIES);
                return null;
            }
            try {
                CompoundTag data = be.saveWithFullMetadata(level.registryAccess());
                // An assembled swivel owns a separate Sable sublevel/constraint. Moving
                // it as ordinary cargo could destroy its plate or orphan that constraint.
                if (swivel(be) && (data.hasUUID("SubLevelID") || data.contains("SwivelPlate"))) {
                    NeeblocksMod.LOGGER.warn("Shiftcore: disassemble swivel bearing before moving it at {}", source);
                    return null;
                }
                // An unopened loot-table container may generate items when cleared.
                // Until loot-table handling is transactional, refuse it safely.
                if (data.contains("LootTable") && !isVanillaLootContainer(be)) {
                    NeeblocksMod.LOGGER.warn("Floatater refused unopened loot container at {}. Open it first to generate its loot.", source);
                    return null;
                }
                // The playing state is server-only metadata. It is preserved
                // with the cargo and used to restart audible playback on landing;
                // vanilla NBT may otherwise resume note particles without
                // sending a new client song-start event.
                if (be instanceof JukeboxBlockEntity jukebox) {
                    data.putBoolean("NeeblocksFloataterJukeboxWasPlaying",
                            jukebox.getSongPlayer().isPlaying());
                }
                estimate += data.toString().length(); // Conservative pre-flight budget.
                if (estimate > MAX_NBT_TEXT_CHARS) {
                    NeeblocksMod.LOGGER.warn("Floatater refused: combined Block Entity NBT exceeds safety budget");
                    return null;
                }
                result.put(source.subtract(origin), data.copy());
            } catch (RuntimeException ex) {
                NeeblocksMod.LOGGER.warn("Floatater could not snapshot Block Entity at {}", source, ex);
                return null;
            }
        }
        return Collections.unmodifiableMap(result);
    }

    private static boolean isVanillaLootContainer(BlockEntity be) {
        return be instanceof net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity
                && BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(be.getType()).getNamespace().equals("minecraft");
    }

    /** Clearing an unopened loot container can roll loot. Removing its BE before
     * the block prevents normal inventory drops without generating the table. */
    public static void clearForRemoval(BlockEntity be, CompoundTag snapshot) {
        if (!(be instanceof net.minecraft.world.Container container)) return;
        if (isVanillaLootContainer(be) && snapshot != null && snapshot.contains("LootTable")) return;
        container.clearContent();
    }

    private static boolean isCreateKinetic(BlockEntity be) {
        for (Class<?> c = be.getClass(); c != null; c = c.getSuperclass())
            if (c.getName().equals("com.simibubi.create.content.kinetics.base.KineticBlockEntity")) return true;
        return false;
    }

    private static void resetKineticCache(CompoundTag tag) {
        tag.remove("Network"); tag.remove("Source"); tag.remove("ConnectedToExtraKinetics");
        tag.putFloat("Speed", 0F); tag.putBoolean("NeedsSpeedUpdate", true);
    }

    private static Set<String> changedSavedKeys(CompoundTag saved, CompoundTag actual, BlockEntity be) {
        Set<String> changed = new java.util.TreeSet<>();
        for (String key : saved.getAllKeys()) {
            // Extra defaults emitted by a fresh BE are not lost data. Only a
            // verified Create kinetic cache may legitimately be recalculated.
            if (isCreateKinetic(be) && key.equals("NeedsSpeedUpdate")) continue;
            // Swivel's two kinetic nodes re-register on placement. These fields are
            // cached network state, not the configured angle or stored behaviours.
            if (swivel(be) && Set.of("Network", "Source", "ConnectedToExtraKinetics", "Speed").contains(key)) continue;
            if (isCreateKinetic(be) && key.equals("ConnectedToExtraKinetics") && !saved.contains("Source")) continue;
            if (swivel(be) && key.equals("SwivelCog") && saved.contains(key, Tag.TAG_COMPOUND)
                    && actual.contains(key, Tag.TAG_COMPOUND)) {
                CompoundTag before = saved.getCompound(key).copy(), after = actual.getCompound(key).copy();
                for (String cache : Set.of("Network", "Source", "ConnectedToExtraKinetics", "Speed", "NeedsSpeedUpdate")) {
                    before.remove(cache); after.remove(cache);
                }
                for (String savedKey : before.getAllKeys()) {
                    if (!java.util.Objects.equals(before.get(savedKey),after.get(savedKey))) {
                        changed.add(key + "." + savedKey);
                    }
                }
                continue;
            }
            if (!java.util.Objects.equals(saved.get(key), actual.get(key))) changed.add(key);
        }
        return changed;
    }

    /** Recover only a missing/stale type id when the real captured BlockState
     * identifies a supported Block Entity. Never discard the stored contents. */
    private static boolean validateAndNormalizeType(BlockPos destination, BlockState state, CompoundTag data) {
        if (!(state.getBlock() instanceof EntityBlock factory)) return false;
        BlockEntity template = factory.newBlockEntity(destination, state);
        if (template == null || !supportsRestore(template)) return false;
        String expectedId = BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(template.getType()).toString();
        String storedId = data.getString("id");
        if (storedId.isEmpty()) {
            // Missing type is recoverable from the preserved captured state,
            // but a bare position-only tag is NOT a valid inventory snapshot.
            if (data.size() <= 3) {
                NeeblocksMod.LOGGER.error("Floatater refuses incomplete Block Entity NBT at {}: missing id and payload; cargo preserved", destination);
                return false;
            }
            NeeblocksMod.LOGGER.warn("Floatater restoring missing Block Entity type id at {} using captured block type={}",
                    destination, expectedId);
            data.putString("id", expectedId);
        } else if (!expectedId.equals(storedId)) {
            // Do not reinterpret an unrelated NBT payload as another type.
            NeeblocksMod.LOGGER.error("Floatater Block Entity type mismatch at {}: saved={}, expected={}; payload retained for manual recovery",
                    destination, storedId, expectedId);
            return false;
        }
        return true;
    }

    /** Prepare all BE instances BEFORE placing any destination block.
     * Return null on failure; the carrier and original snapshots remain intact. */
    public static Map<BlockPos, BlockEntity> prepareRestore(ServerLevel level, BlockPos anchor,
                          Map<BlockPos, BlockState> states, Map<BlockPos, CompoundTag> snapshots) {
        Map<BlockPos, BlockEntity> rebuilt = new LinkedHashMap<>();
        for (Map.Entry<BlockPos, BlockState> entry : states.entrySet()) {
            if (entry.getValue().hasBlockEntity() && !snapshots.containsKey(entry.getKey())) {
                NeeblocksMod.LOGGER.error("Floatater cannot restore Block Entity at {}: saved snapshot missing; cargo preserved",
                        anchor.offset(entry.getKey()));
                return null;
            }
        }
        for (Map.Entry<BlockPos, CompoundTag> entry : snapshots.entrySet()) {
            BlockPos relative = entry.getKey();
            BlockPos destination = anchor.offset(relative);
            BlockState state = states.get(relative);
            if (state == null || !state.hasBlockEntity()) {
                NeeblocksMod.LOGGER.error("Floatater cannot restore Block Entity at {}: missing or non-BE captured block, offset={}",
                        destination, relative);
                return null;
            }
            CompoundTag data = entry.getValue().copy();
            data.putInt("x", destination.getX());
            data.putInt("y", destination.getY());
            data.putInt("z", destination.getZ());
            try {
                if (!validateAndNormalizeType(destination, state, data)) {
                    NeeblocksMod.LOGGER.error("Floatater cannot validate Block Entity at {}: captured block={}", destination, state);
                    return null;
                }
                BlockEntity restored = BlockEntity.loadStatic(destination, state, data.copy(), level.registryAccess());
                if (restored == null || !supportsRestore(restored)) {
                    NeeblocksMod.LOGGER.error("Floatater cannot load Block Entity at {}: block={}, savedId={}; original cargo retained",
                            destination, state, entry.getValue().getString("id"));
                    return null;
                }
                // For new external types, prove that loading the NBT into a
                // fresh instance did not silently discard private data or
                // capabilities. Run this both before takeoff and before landing.
                // Known vanilla types keep their existing specialized handling.
                if (!explicitlySupported(restored)) {
                    CompoundTag roundTrip = restored.saveWithFullMetadata(level.registryAccess());
                    Set<String> changed = changedSavedKeys(data, roundTrip, restored);
                    if (!changed.isEmpty()) {
                        NeeblocksMod.LOGGER.warn("Floatater refused lossy external Block Entity NBT round trip at {} (type={}, keys={}); cargo preserved",
                                destination, BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(restored.getType()), changed);
                        return null;
                    }
                    if (isCreateKinetic(restored) && (destination.getX() != entry.getValue().getInt("x")
                            || destination.getY() != entry.getValue().getInt("y")
                            || destination.getZ() != entry.getValue().getInt("z"))) {
                        // The stored network id and source position belong to the old world cells.
                        // Re-read a fresh instance with only the kinetic cache cleared.
                        CompoundTag relocated = data.copy();
                        resetKineticCache(relocated);
                        if (swivel(restored) && relocated.contains("SwivelCog", Tag.TAG_COMPOUND))
                            resetKineticCache(relocated.getCompound("SwivelCog"));
                        restored = BlockEntity.loadStatic(destination, state, relocated, level.registryAccess());
                        if (restored == null || !supportsRestore(restored)) return null;
                        Set<String> lost = changedSavedKeys(relocated, restored.saveWithFullMetadata(level.registryAccess()), restored);
                        // A stopped network may omit its zero speed entirely.
                        if (!restored.saveWithFullMetadata(level.registryAccess()).contains("Speed")) lost.remove("Speed");
                        if (!lost.isEmpty()) {
                            NeeblocksMod.LOGGER.warn("Floatater refused kinetic relocation at {}: keys={}", destination, lost);
                            return null;
                        }
                    }
                }
                rebuilt.put(destination.immutable(), restored);
            } catch (RuntimeException ex) {
                NeeblocksMod.LOGGER.error("Floatater Block Entity restore failed at {}: block={}, savedId={}; original cargo retained",
                        destination, state, entry.getValue().getString("id"), ex);
                return null;
            }
        }
        return rebuilt;
    }
}

package com.maksimys.neeblocks.block;

import java.util.HashSet;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/** A landed engine remains inhibited through saves and chunk unloads until
 * ShiftcoreBlock has observed four consecutive unpowered ticks. */
final class ShiftcoreLandingData extends SavedData {
    private static final SavedData.Factory<ShiftcoreLandingData> FACTORY =
            new SavedData.Factory<>(ShiftcoreLandingData::new, ShiftcoreLandingData::load, null);
    private final Set<Long> inhibited = new HashSet<>();
    static ShiftcoreLandingData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(FACTORY, "neeblocks_shiftcore_landing");
    }
    boolean contains(BlockPos pos) { return inhibited.contains(pos.asLong()); }
    void latch(BlockPos pos) { if (inhibited.add(pos.asLong())) setDirty(); }
    void rearm(BlockPos pos) { if (inhibited.remove(pos.asLong())) setDirty(); }
    private static ShiftcoreLandingData load(CompoundTag tag, HolderLookup.Provider registries) {
        ShiftcoreLandingData data = new ShiftcoreLandingData();
        for (long pos : tag.getLongArray("Inhibited")) data.inhibited.add(pos);
        return data;
    }
    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putLongArray("Inhibited", inhibited.stream().mapToLong(Long::longValue).sorted().toArray());
        return tag;
    }
}

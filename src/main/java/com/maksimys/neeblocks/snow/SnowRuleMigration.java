package com.maksimys.neeblocks.snow;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStartingEvent;

/** Migrate the old vanilla default once per save, not once per launch or dimension. */
@EventBusSubscriber(modid = "neeblocks")
public final class SnowRuleMigration {
    private static final String DATA_ID = "neeblocks_snow_rules";
    private static final SavedData.Factory<MigrationData> FACTORY = new SavedData.Factory<>(
            MigrationData::new, MigrationData::load, null);

    private SnowRuleMigration() {}

    @SubscribeEvent
    public static void onServerStarting(ServerStartingEvent event) {
        MinecraftServer server = event.getServer();
        MigrationData data = server.overworld().getDataStorage().computeIfAbsent(FACTORY, DATA_ID);
        if (data.migrated) return;

        GameRules.IntegerValue rule = server.getGameRules().getRule(GameRules.RULE_SNOW_ACCUMULATION_HEIGHT);
        if (rule.get() == 1) rule.set(8, server);
        data.migrated = true;
        data.setDirty();
    }

    private static final class MigrationData extends SavedData {
        private boolean migrated;

        private static MigrationData load(CompoundTag tag, HolderLookup.Provider registries) {
            MigrationData data = new MigrationData();
            data.migrated = tag.getBoolean("snow_height_v1");
            return data;
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            tag.putBoolean("snow_height_v1", migrated);
            return tag;
        }
    }
}

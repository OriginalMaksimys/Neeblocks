package com.maksimys.neeblocks.init;

import com.maksimys.neeblocks.NeeblocksMod;
import com.maksimys.neeblocks.floatater.FloataterCarrierEntity;
import com.maksimys.neeblocks.floatater.FloataterStructure;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class FloataterEntities {
    public static final DeferredRegister<EntityType<?>> REGISTRY =
            DeferredRegister.create(Registries.ENTITY_TYPE, NeeblocksMod.MODID);

    public static final DeferredHolder<EntityType<?>, EntityType<FloataterCarrierEntity>> CARRIER =
            REGISTRY.register("floatater_carrier", () ->
                    EntityType.Builder.<FloataterCarrierEntity>of(FloataterCarrierEntity::new, MobCategory.MISC)
                            .sized(0.1F, 0.1F)
                            .clientTrackingRange(FloataterStructure.MAX_SPAN * 2)
                            .updateInterval(1)
                            .build("neeblocks:floatater_carrier"));

    private FloataterEntities() {}
}

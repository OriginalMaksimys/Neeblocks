package com.maksimys.neeblocks.client;

import com.maksimys.neeblocks.init.FloataterEntities;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

@EventBusSubscriber(modid = "neeblocks", value = Dist.CLIENT)
public final class FloataterClient {
    private FloataterClient() {}

    @SubscribeEvent
    public static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(FloataterEntities.CARRIER.get(), FloataterCarrierRenderer::new);
    }
}

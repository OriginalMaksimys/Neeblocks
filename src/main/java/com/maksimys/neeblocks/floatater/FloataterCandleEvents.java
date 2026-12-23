package com.maksimys.neeblocks.floatater;

import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.projectile.ThrownPotion;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;

@EventBusSubscriber(modid="neeblocks")
public final class FloataterCandleEvents {
    private FloataterCandleEvents(){}
    public static boolean isSplashWater(ThrownPotion potion) {
        if (!potion.getItem().is(Items.SPLASH_POTION)) return false;
        PotionContents contents=potion.getItem().getOrDefault(DataComponents.POTION_CONTENTS,PotionContents.EMPTY);
        return contents.is(Potions.WATER) && !contents.hasEffects();
    }
    @SubscribeEvent(priority = EventPriority.LOWEST) public static void onImpact(ProjectileImpactEvent event){
        if(event.isCanceled() || !(event.getProjectile() instanceof ThrownPotion potion)
                || !(potion.level() instanceof ServerLevel level)
                || event.getRayTraceResult().getType()==HitResult.Type.MISS || !isSplashWater(potion))return;
        var hit=event.getRayTraceResult().getLocation();
        for(FloataterCarrierEntity carrier:level.getEntitiesOfClass(FloataterCarrierEntity.class,
                new AABB(hit,hit).inflate(FloataterStructure.MAX_SPAN+3)))carrier.extinguishMovingCandles(hit);
    }
}

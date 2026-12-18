package com.maksimys.neeblocks.init;

import com.maksimys.neeblocks.NeeblocksMod;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.Potion;
import net.minecraft.world.item.alchemy.PotionBrewing;
import net.minecraft.world.item.alchemy.Potions;
import net.neoforged.neoforge.event.brewing.RegisterBrewingRecipesEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Additional potions using existing vanilla status effects. */
public final class NeeblocksPotions {
    public static final DeferredRegister<Potion> REGISTRY =
            DeferredRegister.create(Registries.POTION, NeeblocksMod.MODID);

    // Namespaced translation suffixes are shared by all strengths and durations.
    public static final DeferredHolder<Potion, Potion> WITHER = REGISTRY.register("wither",
            () -> new Potion("neeblocks.wither", new MobEffectInstance(MobEffects.WITHER, 900)));
    public static final DeferredHolder<Potion, Potion> LONG_WITHER = REGISTRY.register("long_wither",
            () -> new Potion("neeblocks.wither", new MobEffectInstance(MobEffects.WITHER, 1800)));
    public static final DeferredHolder<Potion, Potion> STRONG_WITHER = REGISTRY.register("strong_wither",
            () -> new Potion("neeblocks.wither", new MobEffectInstance(MobEffects.WITHER, 420, 1)));

    public static final DeferredHolder<Potion, Potion> NAUSEA = REGISTRY.register("nausea",
            () -> new Potion("neeblocks.nausea", new MobEffectInstance(MobEffects.CONFUSION, 900)));
    public static final DeferredHolder<Potion, Potion> LONG_NAUSEA = REGISTRY.register("long_nausea",
            () -> new Potion("neeblocks.nausea", new MobEffectInstance(MobEffects.CONFUSION, 1800)));

    private NeeblocksPotions() {}

    public static void registerBrewingRecipes(RegisterBrewingRecipesEvent event) {
        PotionBrewing.Builder builder = event.getBuilder();
        builder.addMix(Potions.AWKWARD, Items.WITHER_ROSE, WITHER);
        builder.addMix(WITHER, Items.REDSTONE, LONG_WITHER);
        builder.addMix(WITHER, Items.GLOWSTONE_DUST, STRONG_WITHER);
        builder.addMix(Potions.AWKWARD, Items.RED_MUSHROOM, NAUSEA);
        builder.addMix(NAUSEA, Items.REDSTONE, LONG_NAUSEA);
    }
}

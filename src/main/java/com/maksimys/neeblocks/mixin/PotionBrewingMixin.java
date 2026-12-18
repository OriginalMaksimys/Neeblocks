package com.maksimys.neeblocks.mixin;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionBrewing;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Slice;

/** Replaces only the vanilla Turtle Master ingredient, keeping its other recipes. */
@Mixin(PotionBrewing.class)
public abstract class PotionBrewingMixin {
    @ModifyArg(method = "addVanillaMixes",
            slice = @Slice(from = @At(value = "FIELD",
                    target = "Lnet/minecraft/world/item/Items;TURTLE_HELMET:Lnet/minecraft/world/item/Item;")),
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/item/alchemy/PotionBrewing$Builder;addMix(Lnet/minecraft/core/Holder;Lnet/minecraft/world/item/Item;Lnet/minecraft/core/Holder;)V",
                    ordinal = 0),
            index = 1, require = 1, allow = 1)
    private static Item neeblocks$replaceTurtleMasterIngredient(Item original) {
        return original == Items.TURTLE_HELMET ? Items.TURTLE_SCUTE : original;
    }
}

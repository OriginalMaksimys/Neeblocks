package com.maksimys.neeblocks.mixin;

import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.alchemy.Potion;
import net.minecraft.world.item.alchemy.PotionContents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Changes potion and arrow tint without modifying the vanilla mob effects. */
@Mixin(PotionContents.class)
public abstract class PotionContentsColorMixin {
    @Inject(method = "getColor()I", at = @At("HEAD"), cancellable = true)
    private void neeblocks$overridePotionColor(CallbackInfoReturnable<Integer> cir) {
        PotionContents contents = (PotionContents) (Object) this;
        // Commands and other mods can still explicitly choose a custom color
        // or mix additional effects with one of our potions.
        if (contents.customColor().isPresent() || !contents.customEffects().isEmpty()) {
            return;
        }
        Holder<Potion> potion = contents.potion().orElse(null);
        if (potion == null) {
            return;
        }
        int color = neeblocks$registeredPotionColor(potion);
        if (color >= 0) {
            cir.setReturnValue(color);
        }
    }

    @Inject(method = "getColor(Lnet/minecraft/core/Holder;)I", at = @At("HEAD"), cancellable = true)
    private static void neeblocks$overrideRegisteredPotionColor(Holder<Potion> potion,
                                                               CallbackInfoReturnable<Integer> cir) {
        int color = neeblocks$registeredPotionColor(potion);
        if (color >= 0) {
            cir.setReturnValue(color);
        }
    }

    @Unique
    private static int neeblocks$registeredPotionColor(Holder<Potion> potion) {
        ResourceLocation id = potion.unwrapKey().map(ResourceKey::location).orElse(null);
        if (id == null || !id.getNamespace().equals("neeblocks")) {
            return -1;
        }
        return switch (id.getPath()) {
            case "wither", "long_wither", "strong_wither" -> 0x39312D;
            case "nausea", "long_nausea" -> 0x61E92B;
            default -> -1;
        };
    }
}

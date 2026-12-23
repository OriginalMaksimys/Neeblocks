package com.maksimys.neeblocks.mixin;

import net.minecraft.world.level.GameRules;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Slice;

/** Changes only the vanilla registration default, including the create-world UI. */
@Mixin(GameRules.class)
public abstract class SnowGameRulesMixin {
    @ModifyArg(method = "<clinit>",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/GameRules$IntegerValue;create(I)Lnet/minecraft/world/level/GameRules$Type;"),
            slice = @Slice(from = @At(value = "CONSTANT", args = "stringValue=snowAccumulationHeight"),
                    to = @At(value = "CONSTANT", args = "stringValue=waterSourceConversion")),
            index = 0, require = 1, allow = 1)
    private static int neeblocks$defaultSnowHeight(int original) {
        return 8;
    }
}

package com.maksimys.neeblocks.mixin;
import com.maksimys.neeblocks.snow.Snowlogging;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BoneMealItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.entity.player.Player;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.item.context.UseOnContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
@Mixin(BoneMealItem.class)
public abstract class SnowloggingBoneMealMixin {
    @Inject(method="applyBonemeal(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/player/Player;)Z",at=@At("HEAD"),cancellable=true,remap=false)
    private static void neeblocks$protectFromDispenser(ItemStack stack, Level level, BlockPos pos, Player player, CallbackInfoReturnable<Boolean> cir) {
        if(Snowlogging.layers(level.getBlockState(pos))>0) cir.setReturnValue(false);
    }
    @Inject(method="useOn",at=@At("HEAD"),cancellable=true)
    private void neeblocks$protectBuriedPlant(UseOnContext ctx,CallbackInfoReturnable<InteractionResult> cir) {
        if(Snowlogging.layers(ctx.getLevel().getBlockState(ctx.getClickedPos()))>0) cir.setReturnValue(InteractionResult.FAIL);
    }
}

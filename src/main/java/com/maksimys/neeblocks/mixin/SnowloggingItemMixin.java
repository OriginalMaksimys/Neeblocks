package com.maksimys.neeblocks.mixin;

import com.maksimys.neeblocks.snow.Snowlogging;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BlockItem.class)
public abstract class SnowloggingItemMixin {
    @Inject(method="useOn",at=@At("HEAD"),cancellable=true)
    private void neeblocks$placeSnowOnPlant(UseOnContext ctx, CallbackInfoReturnable<InteractionResult> cir) {
        if (((BlockItem)(Object)this).getBlock()!=Blocks.SNOW) return;
        Level level=ctx.getLevel(); BlockPos clicked=ctx.getClickedPos(); BlockPos pos=clicked;
        BlockState plant=level.getBlockState(pos);
        if(!Snowlogging.supports(plant) || Snowlogging.layers(plant)==8) {
            pos=clicked.relative(ctx.getClickedFace()); plant=level.getBlockState(pos);
            if(!Snowlogging.supports(plant)) return;
        }
        Player player=ctx.getPlayer(); int n=Snowlogging.layers(plant)+1;
        if(n>8 || player==null || !player.getAbilities().mayBuild || !level.mayInteract(player,pos)
                || !player.mayUseItemAt(pos,ctx.getClickedFace(),ctx.getItemInHand())
                || !Snowlogging.place(level,pos,plant,n,Block.UPDATE_ALL,false)) {
            cir.setReturnValue(InteractionResult.FAIL); return;
        }
        SoundType sound=Blocks.SNOW.defaultBlockState().getSoundType();
        level.playSound(player,pos,sound.getPlaceSound(),SoundSource.BLOCKS,(sound.getVolume()+1)/2,sound.getPitch()*0.8F);
        level.gameEvent(GameEvent.BLOCK_PLACE,pos,GameEvent.Context.of(player,level.getBlockState(pos)));
        if(!player.getAbilities().instabuild) ctx.getItemInHand().shrink(1);
        cir.setReturnValue(InteractionResult.sidedSuccess(level.isClientSide));
    }
}

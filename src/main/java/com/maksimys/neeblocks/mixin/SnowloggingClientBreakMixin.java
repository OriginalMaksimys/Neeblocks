package com.maksimys.neeblocks.mixin;

import com.maksimys.neeblocks.snow.Snowlogging;
import com.maksimys.neeblocks.snow.SnowloggingMining;
import com.maksimys.neeblocks.snow.SnowloggingTargetPayload;
import com.maksimys.neeblocks.client.SnowloggingClientTarget;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.network.PacketDistributor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(MultiPlayerGameMode.class)
public abstract class SnowloggingClientBreakMixin {
    @Shadow @Final private Minecraft minecraft;
    @Shadow private boolean isDestroying;
    @Shadow private BlockPos destroyBlockPos;
    @Shadow private GameType localPlayerMode;
    @Shadow private int destroyDelay;
    @Shadow public abstract void stopDestroyBlock();
    @Inject(method="startDestroyBlock",at=@At("HEAD"))
    private void neeblocks$choosePart(BlockPos pos, Direction direction, CallbackInfoReturnable<Boolean> cir){
        if(minecraft.player==null || minecraft.level==null) return;
        BlockState state=minecraft.level.getBlockState(pos);
        boolean plant=SnowloggingClientTarget.plant(pos,state);
        if(isDestroying && destroyBlockPos.equals(pos) && Snowlogging.layers(state)>0
                && plant!=SnowloggingMining.wantsPlant(minecraft.player,pos,state)) stopDestroyBlock();
        SnowloggingMining.select(minecraft.player,pos,plant);
        if(Snowlogging.layers(state)>0){
            BlockHitResult h=SnowloggingClientTarget.hit(pos);
            if(h!=null) PacketDistributor.sendToServer(new SnowloggingTargetPayload(pos,h.getLocation().x,h.getLocation().y,h.getLocation().z));
        }
    }
    @Inject(method="continueDestroyBlock",at=@At("HEAD"))
    private void neeblocks$creativeContinue(BlockPos pos,Direction direction,CallbackInfoReturnable<Boolean> cir){
        // Creative hold-to-break sends START itself, without startDestroyBlock.
        if(localPlayerMode.isCreative() && destroyDelay<=0) neeblocks$choosePart(pos,direction,cir);
    }
    @Inject(method="sameDestroyTarget",at=@At("RETURN"),cancellable=true)
    private void neeblocks$comparePart(BlockPos pos,CallbackInfoReturnable<Boolean> cir){
        if(!cir.getReturnValue() || minecraft.player==null || minecraft.level==null) return;
        BlockState state=minecraft.level.getBlockState(pos);
        if(Snowlogging.layers(state)>0 && SnowloggingClientTarget.plant(pos,state)!=SnowloggingMining.wantsPlant(minecraft.player,pos,state)) cir.setReturnValue(false);
    }
    @Inject(method="stopDestroyBlock",at=@At("RETURN"))
    private void neeblocks$stopPart(CallbackInfo ci){if(minecraft.player!=null) SnowloggingMining.clear(minecraft.player,null);}
    @Inject(method="destroyBlock",at=@At("HEAD"),cancellable=true)
    private void neeblocks$protectNewlyBuried(BlockPos pos,CallbackInfoReturnable<Boolean> cir){
        if(minecraft.player==null || minecraft.level==null) return;
        BlockState state=minecraft.level.getBlockState(pos);
        if(Snowlogging.layers(state)==8 && SnowloggingMining.wantsPlant(minecraft.player,pos,state)){
            SnowloggingMining.clear(minecraft.player,pos);cir.setReturnValue(false);
        }
    }
    @ModifyVariable(method="destroyBlock",at=@At("STORE"),ordinal=0)
    private BlockState neeblocks$mineSnow(BlockState state, BlockPos pos) {
        int n=Snowlogging.layers(state);
        if(n==0) return state;
        return minecraft.player!=null && SnowloggingMining.minesPlant(minecraft.player,pos,state) ? Snowlogging.withLayers(state,0) : Snowlogging.snow(n);
    }
    @Redirect(method="destroyBlock",at=@At(value="INVOKE",target="Lnet/minecraft/world/level/block/state/BlockState;onDestroyedByPlayer(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/player/Player;ZLnet/minecraft/world/level/material/FluidState;)Z"),require=1)
    private boolean neeblocks$removeOnlySnow(BlockState state,Level level,BlockPos pos,Player player,boolean harvest,FluidState fluid) {
        BlockState plant=level.getBlockState(pos);
        int n=Snowlogging.layers(plant);
        if(n>0 && state.is(Blocks.SNOW)) return level.setBlock(pos,Snowlogging.withLayers(plant,0),11);
        if(n>0 && state.getBlock()==plant.getBlock() && SnowloggingMining.minesPlant(player,pos,plant)) return level.setBlock(pos,Snowlogging.snow(n),11);
        return state.onDestroyedByPlayer(level,pos,player,harvest,fluid);
    }
    @Inject(method="destroyBlock",at=@At("RETURN"))
    private void neeblocks$clearPart(BlockPos pos,CallbackInfoReturnable<Boolean> cir){if(minecraft.player!=null) SnowloggingMining.clear(minecraft.player,pos);}
}

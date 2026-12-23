package com.maksimys.neeblocks.mixin;

import com.maksimys.neeblocks.snow.Snowlogging;
import com.maksimys.neeblocks.snow.SnowloggingMining;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerPlayerGameMode.class)
public abstract class SnowloggingServerBreakMixin {
    @Shadow protected ServerLevel level;
    @Shadow @Final protected ServerPlayer player;
    @Inject(method="handleBlockBreakAction",at=@At("HEAD"))
    private void neeblocks$choosePart(BlockPos pos, ServerboundPlayerActionPacket.Action action, Direction face, int maxY, int sequence, CallbackInfo ci) {
        if(action==ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK) SnowloggingMining.beginServer(player,pos);
        else if(action==ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK) SnowloggingMining.clear(player,pos);
    }
    @Inject(method="destroyBlock",at=@At("HEAD"),cancellable=true)
    private void neeblocks$protectNewlyBuried(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        BlockState state=level.getBlockState(pos);
        if(Snowlogging.layers(state)==8 && SnowloggingMining.wantsPlant(player,pos,state)) {
            SnowloggingMining.clear(player,pos); cir.setReturnValue(false);
        }
    }
    @Redirect(method="destroyBlock",at=@At(value="INVOKE",target="Lnet/minecraft/server/level/ServerLevel;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;",ordinal=0),require=1)
    private BlockState neeblocks$mineSnow(ServerLevel world,BlockPos pos) {
        BlockState state=world.getBlockState(pos);
        int n=Snowlogging.layers(state);
        if(n==0) return state;
        return SnowloggingMining.minesPlant(player,pos,state) ? Snowlogging.withLayers(state,0) : Snowlogging.snow(n);
    }
    @Inject(method="removeBlock",at=@At("HEAD"),cancellable=true,remap=false)
    private void neeblocks$removeOnlySnow(BlockPos pos, BlockState broken, boolean canHarvest, CallbackInfoReturnable<Boolean> cir) {
        BlockState plant=level.getBlockState(pos);
        int n=Snowlogging.layers(plant);
        if(n==0) return;
        if(broken.is(Blocks.SNOW)) cir.setReturnValue(level.setBlock(pos,Snowlogging.withLayers(plant,0),Block.UPDATE_ALL));
        else if(broken.getBlock()==plant.getBlock() && SnowloggingMining.minesPlant(player,pos,plant)) {
            boolean removed=level.setBlock(pos,Snowlogging.snow(n),Block.UPDATE_ALL);
            if(removed) broken.getBlock().destroy(level,pos,broken);
            cir.setReturnValue(removed);
        }
    }
    @Inject(method="destroyBlock",at=@At("RETURN"))
    private void neeblocks$clearPart(BlockPos pos,CallbackInfoReturnable<Boolean> cir) {SnowloggingMining.clear(player,pos);}
}

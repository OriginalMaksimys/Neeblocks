package com.maksimys.neeblocks.client;
import com.maksimys.neeblocks.snow.Snowlogging;
import com.maksimys.neeblocks.snow.SnowloggingMining;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

public final class SnowloggingClientTarget {
    private SnowloggingClientTarget(){}
    public static BlockHitResult hit(BlockPos pos){
        if(Minecraft.getInstance().hitResult instanceof BlockHitResult h && h.getType()==HitResult.Type.BLOCK && h.getBlockPos().equals(pos)) return h;
        return null;
    }
    public static boolean plant(BlockPos pos,BlockState state){return SnowloggingMining.hitsPlant(state,pos,hit(pos));}
}

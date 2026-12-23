package com.maksimys.neeblocks.mixin;
import com.maksimys.neeblocks.client.SnowloggingClientTarget;
import com.maksimys.neeblocks.snow.Snowlogging;
import com.maksimys.neeblocks.snow.SnowloggingMining;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(LevelRenderer.class)
public abstract class SnowloggingOutlineMixin {
    @Redirect(method="renderHitOutline",at=@At(value="INVOKE",target="Lnet/minecraft/world/level/block/state/BlockState;getShape(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/phys/shapes/CollisionContext;)Lnet/minecraft/world/phys/shapes/VoxelShape;"),require=1)
    private VoxelShape neeblocks$selectedOutline(BlockState state,BlockGetter level,BlockPos pos,CollisionContext ctx){
        int n=Snowlogging.layers(state);
        if(n==0) return state.getShape(level,pos,ctx);
        return SnowloggingClientTarget.plant(pos,state) ? SnowloggingMining.plantShape(state,level,pos,ctx) : Snowlogging.outline(n);
    }
}

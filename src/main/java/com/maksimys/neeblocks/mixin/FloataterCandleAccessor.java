package com.maksimys.neeblocks.mixin;
import net.minecraft.world.level.block.CandleBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;
@Mixin(CandleBlock.class)
public interface FloataterCandleAccessor {
    @Invoker("getParticleOffsets") Iterable<Vec3> neeblocks$wickOffsets(BlockState state);
}

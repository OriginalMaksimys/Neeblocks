package com.maksimys.neeblocks.mixin;

import com.maksimys.neeblocks.snow.Snowlogging;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import java.util.function.Predicate;

@Mixin(targets="net.minecraft.world.entity.animal.Bee$BeePollinateGoal")
public abstract class SnowloggingBeePollinateMixin {
    @ModifyVariable(method="findNearestBlock(Ljava/util/function/Predicate;D)Ljava/util/Optional;",at=@At("HEAD"),argsOnly=true,ordinal=0)
    private Predicate<BlockState> neeblocks$skipCoveredFlowers(Predicate<BlockState> original) {
        return state -> Snowlogging.layers(state)==0 && original.test(state);
    }
}

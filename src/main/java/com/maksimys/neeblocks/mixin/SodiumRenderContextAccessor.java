package com.maksimys.neeblocks.mixin;

import net.minecraft.world.level.BlockAndTintGetter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Accessor;

@Pseudo
@Mixin(targets="net.caffeinemc.mods.sodium.client.render.frapi.render.AbstractBlockRenderContext", remap=false)
public interface SodiumRenderContextAccessor {
    @Accessor("level") BlockAndTintGetter neeblocks$getRenderLevel();
}

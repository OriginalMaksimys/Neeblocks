package com.maksimys.neeblocks.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.maksimys.neeblocks.client.SodiumFrostMesh;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;

/**
 * Mark vanilla liquids during Sodium's default NeoForge mesh emission.
 * The renderer already knows the actual fluid state, including still sources
 * and waterlogged blocks. No atlas guessing or additional chunk rebuilds.
 */
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.neoforge.render.FluidRendererImpl$DefaultRenderContext", remap = false)
public abstract class SodiumFluidRenderMixin {
    @Shadow private FluidState fluidState;

    @WrapMethod(method = "render()V")
    private void neeblocks$markFluid(Operation<Void> original) {
        Fluid type = fluidState.getType();
        int code = type == Fluids.WATER || type == Fluids.FLOWING_WATER ? 14
                : type == Fluids.LAVA || type == Fluids.FLOWING_LAVA ? 15 : 0;
        // These two codes have zero frost weight in both shader paths.
        // Set only while emitting fluid vertices and restore even on failure.
        int previous = SodiumFrostMesh.get();
        SodiumFrostMesh.set(code);
        try {
            original.call();
        } finally {
            SodiumFrostMesh.set(previous);
        }
    }
}

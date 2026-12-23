package com.maksimys.neeblocks.client;

import com.maksimys.neeblocks.NeeblocksMod;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.state.BlockState;

/** A private Create render world, never registered as a ticking world or Sable plot. */
public final class CreateCarrierRender {
    private CreateCarrierRender() {}
    private static final ThreadLocal<Level> VANILLA_FALLBACK = new ThreadLocal<>();
    private static boolean warned;
    private static Method externalLight, resetLight;
    public static boolean family(BlockState state) {
        return switch (BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace()) {
            case "create", "aeronautics", "simulated", "offroad" -> true;
            default -> false;
        };
    }
    public static Level create(Level real, BlockPos anchor, Map<BlockPos, BlockState> states) {
        if (states.values().stream().noneMatch(CreateCarrierRender::family)) return null;
        try {
            Class<?> type = Class.forName("com.simibubi.create.foundation.virtualWorld.VirtualRenderWorld");
            Constructor<?> constructor = type.getConstructor(Level.class, int.class, int.class, Vec3i.class, Runnable.class);
            int min = states.keySet().stream().mapToInt(BlockPos::getY).min().orElse(0);
            int max = states.keySet().stream().mapToInt(BlockPos::getY).max().orElse(0);
            int bottom = Math.floorDiv(min - 1, 16) * 16;
            int top = Math.floorDiv(max + 16, 16) * 16;
            Level virtual = (Level) constructor.newInstance(real, bottom, top-bottom, anchor, (Runnable) () -> {});
            externalLight = type.getMethod("setExternalLight", int.class);
            resetLight = type.getMethod("resetExternalLight");
            // Populate the geometry first. Neighbour queries during BE/model creation
            // must see the whole carrier, not the removed blocks in the real world.
            for (var entry : states.entrySet()) virtual.setBlock(entry.getKey(), entry.getValue(), 0, 0);
            type.getMethod("runLightEngine").invoke(virtual);
            return virtual;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            if (!warned) { warned=true; NeeblocksMod.LOGGER.warn("Floatater Create virtual render world unavailable",error); }
            return null;
        }
    }
    public static boolean forceFallback(LevelAccessor level) {
        Level scoped=VANILLA_FALLBACK.get();
        return scoped!=null && scoped==level;
    }
    /** Scope the Flywheel override strictly to this detached BE draw. */
    public static void render(Level virtual, int light, Runnable draw) {
        if (virtual==null) { draw.run(); return; }
        Level prior=VANILLA_FALLBACK.get();
        VANILLA_FALLBACK.set(virtual);
        try {
            if (externalLight!=null) externalLight.invoke(virtual,light);
            draw.run();
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Create render light",error);
        } finally {
            try { if (resetLight!=null) resetLight.invoke(virtual); }
            catch (ReflectiveOperationException | RuntimeException ignored) {}
            if (prior==null) VANILLA_FALLBACK.remove(); else VANILLA_FALLBACK.set(prior);
        }
    }
}

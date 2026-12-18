package com.maksimys.neeblocks.client;

import com.maksimys.neeblocks.floatater.FloataterCarrierEntity;
import com.maksimys.neeblocks.floatater.FloataterSignPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractSignEditScreen;
import net.minecraft.client.gui.screens.inventory.HangingSignEditScreen;
import net.minecraft.client.gui.screens.inventory.SignEditScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.SignBlock;
import net.minecraft.world.level.block.entity.HangingSignBlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;

/** Vanilla sign editor, backed by an owned cargo snapshot instead of a world cell. */
public final class FloataterSignScreen {
    private FloataterSignScreen() {}
    public static boolean valid(FloataterSignPayload.Open msg) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || !mc.player.isAlive() || mc.player.isSpectator()) return false;
        if (!(mc.level.getEntity(msg.id()) instanceof FloataterCarrierEntity carrier)
                || !carrier.getUUID().equals(msg.carrier()) || !carrier.isAlive()) return false;
        var state = carrier.getClientCargoState(msg.relative());
        if (state == null || !(state.getBlock() instanceof SignBlock)) return false;
        var center = carrier.getSmoothRenderPosition(0).add(msg.relative().getX()+.5,msg.relative().getY()+.5,msg.relative().getZ()+.5);
        return mc.player.getEyePosition().distanceToSqr(center) <= 36;
    }
    public static void open(FloataterSignPayload.Open msg) {
        Minecraft mc = Minecraft.getInstance();
        if (msg.visual() == null || !valid(msg)) return;
        FloataterCarrierEntity carrier = (FloataterCarrierEntity) mc.level.getEntity(msg.id());
        var state = carrier.getClientCargoState(msg.relative());
        if (!(state.getBlock() instanceof SignBlock block)) return;
        var anchor = carrier.getSmoothRenderPosition(0);
        BlockPos at = BlockPos.containing(anchor.add(msg.relative().getX(),msg.relative().getY(),msg.relative().getZ()));
        if (!(block.newBlockEntity(at,state) instanceof SignBlockEntity sign)) return;
        sign.setLevel(mc.level);
        sign.loadWithComponents(msg.visual().copy(),mc.level.registryAccess());
        AbstractSignEditScreen screen = sign instanceof HangingSignBlockEntity
                ? new HangingSignEditScreen(sign,msg.front(),mc.isTextFilteringEnabled())
                : new SignEditScreen(sign,msg.front(),mc.isTextFilteringEnabled());
        ((FloataterSignScreenAccess) screen).neeblocks$setMovingSign(msg);
        mc.setScreen(screen);
    }
}

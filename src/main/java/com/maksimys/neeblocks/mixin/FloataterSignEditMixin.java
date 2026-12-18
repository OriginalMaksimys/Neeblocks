package com.maksimys.neeblocks.mixin;

import com.maksimys.neeblocks.client.FloataterSignScreen;
import com.maksimys.neeblocks.client.FloataterSignScreenAccess;
import com.maksimys.neeblocks.floatater.FloataterSignPayload;
import java.util.List;
import net.minecraft.client.gui.screens.inventory.AbstractSignEditScreen;
import net.neoforged.neoforge.network.PacketDistributor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Only intercept our own screens. Redstone Hands and vanilla keep their own path. */
@Mixin(AbstractSignEditScreen.class)
abstract class FloataterSignEditMixin implements FloataterSignScreenAccess {
    @Shadow @Final private String[] messages;
    @Unique private FloataterSignPayload.Open neeblocks$movingSign;
    @Override public void neeblocks$setMovingSign(FloataterSignPayload.Open sign) { neeblocks$movingSign = sign; }
    @Inject(method = "isValid", at = @At("HEAD"), cancellable = true)
    private void neeblocks$validateMovingSign(CallbackInfoReturnable<Boolean> cir) {
        if (neeblocks$movingSign != null) cir.setReturnValue(FloataterSignScreen.valid(neeblocks$movingSign));
    }
    @Inject(method = "removed", at = @At("HEAD"), cancellable = true)
    private void neeblocks$sendMovingSign(CallbackInfo ci) {
        var msg = neeblocks$movingSign;
        if (msg == null) return;
        if (FloataterSignScreen.valid(msg)) PacketDistributor.sendToServer(new FloataterSignPayload.Save(
                msg.id(),msg.carrier(),msg.relative(),msg.ticket(),List.of(messages[0],messages[1],messages[2],messages[3])));
        neeblocks$movingSign = null;
        ci.cancel(); // Never send a vanilla SignUpdate for a detached block entity.
    }
}

package dev.gamerewind.mixin;

import dev.gamerewind.mc.VideoExport;
import net.minecraft.client.Minecraft;
import net.minecraft.client.TickTimer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Video export (M8): the game loop's clock comes from the video's frame clock, not from the real time. */
@Mixin(TickTimer.class)
public abstract class Mixin_TickTimer {
    @Inject(method = "advance", at = @At("HEAD"), cancellable = true)
    private void gamerewind$videoClock(CallbackInfo ci) {
        if (VideoExport.controlTimer(Minecraft.getInstance(), (TickTimer) (Object) this)) ci.cancel();
    }
}

package dev.gamerewind.mixin;

import dev.gamerewind.replay.ReplayPlayer;
import net.minecraft.client.render.ProgressRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * No loading screen (dirt background) while the replay viewer rebuilds the world for a jump; Minecraft draws
 * it when a world is unloaded/loaded. Only active during a rebuild.
 */
@Mixin(ProgressRenderer.class)
public abstract class Mixin_ProgressRenderer {
    @Inject(method = "updateTitle", at = @At("HEAD"), cancellable = true)
    private void gamerewind$noTitleWhileRebuilding(String title, CallbackInfo ci) {
        if (ReplayPlayer.isRebuilding()) ci.cancel();
    }

    @Inject(method = "progressStage", at = @At("HEAD"), cancellable = true)
    private void gamerewind$noStageWhileRebuilding(String stage, CallbackInfo ci) {
        if (ReplayPlayer.isRebuilding()) ci.cancel();
    }
}

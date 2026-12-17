package dev.gamerewind.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.gamerewind.Replays;
import dev.gamerewind.mc.OwnInfoHider;
import dev.gamerewind.mc.VideoExport;
import net.minecraft.client.Minecraft;
import net.minecraft.client.render.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The replay camera is a spectator, and spectators have no first-person hand. In a player view the hand of the
 * viewed player is shown (their held item, swing, eating/blocking – see CameraViews). At the start of every frame
 * the replay controls read the mouse and keyboard (before Minecraft turns the camera with the mouse).
 */
@Mixin(GameRenderer.class)
public abstract class Mixin_GameRenderer {
    @ModifyExpressionValue(method = "renderItemInHand", require = 0,
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/ClientPlayerInteractionManager;hidesGui()Z"))
    private boolean gamerewind$handInPlayerView(boolean spectator) {
        return spectator && !Replays.showsHand();
    }

    /** In a player view the targeted block gets its outline, like when playing (spectators have none). */
    /** Slow motion in a player view (0.9.1): the hurt tilt follows the viewed player's pace. */
    @org.spongepowered.asm.mixin.injection.ModifyVariable(method = "applyHurtCam(F)V", at = @At("HEAD"), argsOnly = true,
        require = 0)
    private float gamerewind$hurtCamPartial(float partial) {
        return Replays.handPartial(partial);
    }

    @Inject(method = "shouldRenderBlockOutline", at = @At("HEAD"), cancellable = true, require = 0)
    private void gamerewind$outlineInPlayerView(CallbackInfoReturnable<Boolean> cir) {
        if (Replays.showsHand()) cir.setReturnValue(true);
    }

    @Inject(method = "render(FJ)V", at = @At("HEAD"))
    private void gamerewind$replayInput(float tickDelta, long nanoTime, CallbackInfo ci) {
        VideoExport.beforeRender(Minecraft.getInstance()); // a video is drawn at its own size
        Replays.onFrame();
        OwnInfoHider.begin();
    }

    /** End of the frame: what only the recording player saw comes back (see OwnInfoHider). */
    @Inject(method = "render(FJ)V", at = @At("RETURN"))
    private void gamerewind$frameEnd(float tickDelta, long nanoTime, CallbackInfo ci) {
        OwnInfoHider.end();
        VideoExport.afterRender();
    }
}

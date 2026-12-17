package dev.gamerewind.mixin;

import dev.gamerewind.Replays;
import dev.gamerewind.mc.VideoExport;
import dev.gamerewind.replay.ReplayPlayer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.game.ChatScreen;
import net.minecraft.client.gui.screen.game.inventory.SurvivalInventoryScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The replay viewer and Minecraft's own input handling:
 * <ul>
 *   <li>While the world is rebuilt for a jump, the screen stays as it is (Join Game would open "Downloading
 *       terrain", the camera placement would close it again).</li>
 *   <li>The mouse stays free like in a video player: Minecraft may grab it only while the right mouse button
 *       is held to look around (ViewerOverlay).</li>
 *   <li>Esc in a player view goes back to the free camera; the pause menu does not open just because the
 *       window lost the focus.</li>
 *   <li>E opens your recorded inventory instead of the camera's (empty) one.</li>
 *   <li>A viewer key that is also Minecraft's chat/command key does not open the chat.</li>
 *   <li>The camera never attacks, uses or picks anything (right-clicking a chest would open it).</li>
 *   <li>Video export (M8): the drawn frame is read right before it goes to the window; no screens and a fixed
 *       window size while exporting (see VideoExport).</li>
 * </ul>
 */
@Mixin(Minecraft.class)
public abstract class Mixin_Minecraft {
    @Inject(method = "openScreen", at = @At("HEAD"), cancellable = true)
    private void gamerewind$replayScreens(Screen screen, CallbackInfo ci) {
        if (ReplayPlayer.isRebuilding() || VideoExport.blocksScreen(screen)) {
            ci.cancel();
        } else if (screen instanceof SurvivalInventoryScreen && Replays.openRecordedInventory()) {
            ci.cancel();
        } else if (screen instanceof ChatScreen && Replays.blocksChatScreen()) {
            ci.cancel(); // the key was a viewer key (e.g. "-" = Minecraft's "/" on German keyboards)
        }
    }

    @Inject(method = "lockMouse", at = @At("HEAD"), cancellable = true)
    private void gamerewind$keepCursorFree(CallbackInfo ci) {
        if (Replays.blocksMouseLock()) ci.cancel();
    }

    @Inject(method = "pauseGame", at = @At("HEAD"), cancellable = true)
    private void gamerewind$replayPause(CallbackInfo ci) {
        if (Replays.handlePause()) ci.cancel();
    }

    @Inject(method = {"doAttack", "doUse", "doPick"}, at = @At("HEAD"), cancellable = true)
    private void gamerewind$cameraDoesNotInteract(CallbackInfo ci) {
        if (Replays.isActive()) ci.cancel();
    }

    /** Video export: the frame is complete (world, HUD of a player view) – read it before the window gets it. */
    @Inject(method = "runGame", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/render/pipeline/RenderTarget;unbindWrite()V"))
    private void gamerewind$videoFrame(CallbackInfo ci) {
        VideoExport.onFrameDrawn((Minecraft) (Object) this);
    }

    /** Video export: the video's size must not change; the window is followed again afterwards. */
    @Inject(method = "updateWindow", at = @At("HEAD"), cancellable = true)
    private void gamerewind$holdSizeWhileExporting(CallbackInfo ci) {
        if (VideoExport.holdsWindowSize()) ci.cancel();
    }
}

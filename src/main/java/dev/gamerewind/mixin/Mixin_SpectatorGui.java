package dev.gamerewind.mixin;

import dev.gamerewind.Replays;
import net.minecraft.client.gui.spectator.SpectatorGui;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The replay camera is a spectator: number keys and the middle mouse button would open Minecraft's spectator
 * menu ("teleport to player" – useless without a server). In the replay the number keys jump on the timeline.
 */
@Mixin(SpectatorGui.class)
public abstract class Mixin_SpectatorGui {
    @Inject(method = "selectSlot", at = @At("HEAD"), cancellable = true, require = 0)
    private void gamerewind$noMenuKeys(int slot, CallbackInfo ci) {
        if (Replays.isActive()) ci.cancel();
    }

    @Inject(method = "mouseMiddleClicked", at = @At("HEAD"), cancellable = true, require = 0)
    private void gamerewind$noMenuClick(CallbackInfo ci) {
        if (Replays.isActive()) ci.cancel();
    }
}

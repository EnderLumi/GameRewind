package dev.gamerewind.mixin;

import dev.gamerewind.Replays;
import net.minecraft.client.gui.GameGui;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The replay controls are drawn as part of the HUD, right after it – not as a screen, so no blur mod blurs the
 * replay behind them (see ViewerOverlay). Minecraft skips the HUD with F1, the controls disappear with it.
 */
@Mixin(GameGui.class)
public abstract class Mixin_GameGui {
    @Inject(method = "render", at = @At("TAIL"))
    private void gamerewind$replayControls(float tickDelta, CallbackInfo ci) {
        Replays.renderOverlay(tickDelta);
    }
}

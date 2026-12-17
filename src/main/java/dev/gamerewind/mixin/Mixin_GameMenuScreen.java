package dev.gamerewind.mixin;

import dev.gamerewind.ui.PauseMenus;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.menu.GameMenuScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Adds the GameRewind buttons (clip, record, recordings) to the vanilla pause menu. */
@Mixin(GameMenuScreen.class)
public abstract class Mixin_GameMenuScreen extends Screen {
    @Inject(method = "init()V", at = @At("TAIL"))
    private void gamerewind$addButtons(CallbackInfo ci) {
        PauseMenus.addVanillaButtons(this, this.buttons);
    }

    @Inject(method = "buttonClicked", at = @At("HEAD"), cancellable = true)
    private void gamerewind$onButton(ButtonWidget button, CallbackInfo ci) {
        if (PauseMenus.onVanillaButton(button.id)) ci.cancel();
    }

    @Inject(method = "tick", at = @At("TAIL"))
    private void gamerewind$tick(CallbackInfo ci) {
        PauseMenus.updateVanillaButtons(this.buttons);
    }
}

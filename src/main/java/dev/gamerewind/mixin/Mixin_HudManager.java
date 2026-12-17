package dev.gamerewind.mixin;

import dev.gamerewind.ui.OtherHuds;
import org.polyfrost.oneconfig.api.hud.v1.Hud;
import org.polyfrost.oneconfig.api.hud.v1.HudManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Other OneClient HUDs are hidden in a replay (setting "Show other HUDs in the replay", default off – spec 9.1).
 * 0.6.1: OneConfig asks {@code HudManager.isSuppressed(hud)} before it draws a HUD; during a replay the answer is
 * "yes" for every HUD that is not GameRewind's. The earlier way (OneConfig's own suppression, owned by
 * GameRewind's replay HUD) only works while that HUD is in the HUD layout and shown – in a OneConfig profile
 * without it nothing was hidden (client: "es werden immer alle meine OneClient HUDs angezeigt"). It stays as a
 * second way; both only last while the replay is open and never change the HUD settings.
 */
@Mixin(value = HudManager.class, remap = false)
public abstract class Mixin_HudManager {
    @Inject(method = "isSuppressed", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void gamerewind$hiddenInReplay(Hud hud, CallbackInfoReturnable<Boolean> cir) {
        if (OtherHuds.hides(hud)) cir.setReturnValue(true);
    }
}

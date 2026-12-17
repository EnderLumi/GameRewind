package dev.gamerewind.mixin;

import dev.gamerewind.Replays;
import net.minecraft.client.entity.living.player.ClientPlayerEntity;
import net.minecraft.resource.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The replay camera (only while a replay is open):
 * <ul>
 *   <li>is a spectator – in 1.8.9 that is answered from the tab list, where the camera has no entry, so
 *       without this it would not fly through walls;</li>
 *   <li>in a player view it borrows the viewed player's skin and arm model (first-person arm), so the view looks
 *       like theirs (the field of view comes from the camera's own state since 0.5.4, see CameraViews).</li>
 * </ul>
 */
@Mixin(ClientPlayerEntity.class)
public abstract class Mixin_ClientPlayerEntity {
    @Inject(method = "isSpectator", at = @At("HEAD"), cancellable = true)
    private void gamerewind$cameraIsSpectator(CallbackInfoReturnable<Boolean> cir) {
        if (Replays.isCamera(this)) cir.setReturnValue(true);
    }

    @Inject(method = "getSkinTextureLocation()Lnet/minecraft/resource/Identifier;", at = @At("HEAD"), cancellable = true, require = 0)
    private void gamerewind$viewedSkin(CallbackInfoReturnable<Identifier> cir) {
        if (!Replays.isCamera(this)) return;
        Identifier skin = Replays.viewedSkin();
        if (skin != null) cir.setReturnValue(skin);
    }

    @Inject(method = "getModelType", at = @At("HEAD"), cancellable = true, require = 0)
    private void gamerewind$viewedModel(CallbackInfoReturnable<String> cir) {
        if (!Replays.isCamera(this)) return;
        String model = Replays.viewedModel();
        if (model != null) cir.setReturnValue(model);
    }
}

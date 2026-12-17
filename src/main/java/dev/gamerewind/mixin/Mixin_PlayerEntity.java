package dev.gamerewind.mixin;

import dev.gamerewind.Replays;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import net.minecraft.entity.Entity;

/**
 * In a player view the camera copies the viewed player's eating/drinking so the first-person hand moves like
 * theirs. The eating sounds and crumbs come from that player already – the camera must not make them a second
 * time.
 *
 * <p>Minecraft plays the sounds of other players only when the server sends them ({@code playSound} of a remote
 * player does nothing on the client). Your own sounds (being hit, eating …) were made by your own game while
 * recording and are not in recordings from before 0.5.3 – there your recorded player plays them itself. Other
 * players' sounds that the server did not send to you (too far away) are played from here since M9 (FarSounds).
 */
@Mixin(PlayerEntity.class)
public abstract class Mixin_PlayerEntity {
    @Inject(method = "onConsumeItem", at = @At("HEAD"), cancellable = true, require = 0)
    private void gamerewind$silentCamera(ItemStack stack, int particles, CallbackInfo ci) {
        if (Replays.isCamera(this)) ci.cancel();
    }

    @Inject(method = "playSound", at = @At("HEAD"), require = 0)
    private void gamerewind$playerSound(String name, float volume, float pitch, CallbackInfo ci) {
        Replays.playerSound((Entity) (Object) this, name, volume, pitch);
    }
}

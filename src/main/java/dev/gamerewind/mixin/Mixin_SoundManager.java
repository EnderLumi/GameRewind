package dev.gamerewind.mixin;

import dev.gamerewind.mc.OwnEffects;
import dev.gamerewind.mc.SoundCapture;
import net.minecraft.client.sound.instance.SoundInstance;
import net.minecraft.client.sound.system.SoundManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The hit sounds while you mine are played directly, not by your player: recorded while mining (OwnEffects).
 *
 * <p>During a video export every sound is written down for the video ({@link SoundCapture#offer}) and not played –
 * here and not inside Minecraft's sound engine, because sound mods (SoundFix) replace that engine (0.9.0).
 */
@Mixin(SoundManager.class)
public abstract class Mixin_SoundManager {
    @Inject(method = "play(Lnet/minecraft/client/sound/instance/SoundInstance;)V", at = @At("HEAD"), require = 0)
    private void gamerewind$ownMiningSound(SoundInstance sound, CallbackInfo ci) {
        // the break sound itself comes with the recorded block-break event (World Event 2001)
        if (sound == null || !OwnEffects.inMining() || OwnEffects.inBlockBreak() || !OwnEffects.recording()) return;
        OwnEffects.sound(sound.getLocation().getPath(), sound.getX(), sound.getY(), sound.getZ(), sound.getVolume(),
            sound.getPitch());
    }

    @Inject(method = "play(Lnet/minecraft/client/sound/instance/SoundInstance;)V", at = @At("HEAD"), cancellable = true,
        require = 0)
    private void gamerewind$exportSound(SoundInstance sound, CallbackInfo ci) {
        if (!SoundCapture.silences()) return;
        SoundCapture.offer((SoundManager) (Object) this, sound, 0);
        ci.cancel();
    }

    @Inject(method = "play(Lnet/minecraft/client/sound/instance/SoundInstance;I)V", at = @At("HEAD"), cancellable = true,
        require = 0)
    private void gamerewind$exportDelayedSound(SoundInstance sound, int delay, CallbackInfo ci) {
        if (!SoundCapture.silences()) return;
        SoundCapture.offer((SoundManager) (Object) this, sound, delay);
        ci.cancel();
    }
}

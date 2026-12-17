package dev.gamerewind.mixin;

import dev.gamerewind.Replays;
import dev.gamerewind.mc.OwnEffects;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.living.player.LocalClientPlayerEntity;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Sounds of your own player (footsteps, being hit, falling, eating …) are made by your own game only – the
 * server sends them to everybody else. While recording they go into the recording too (OwnEffects). In a
 * replay the camera is such a player as well: it never makes a sound of its own (it would eat along with the
 * viewed player, for example) – everything heard comes from the recording.
 */
@Mixin(LocalClientPlayerEntity.class)
public abstract class Mixin_LocalClientPlayerEntity {
    @Inject(method = "playSound", at = @At("HEAD"), cancellable = true, require = 0)
    private void gamerewind$ownSound(String name, float volume, float pitch, CallbackInfo ci) {
        Object self = this;
        if (Replays.isCamera(self)) {
            ci.cancel();
            return;
        }
        if (self == Minecraft.getInstance().player && OwnEffects.recording()) {
            Entity e = (Entity) self;
            OwnEffects.sound(name, e.x, e.y, e.z, volume, pitch);
        }
    }
}

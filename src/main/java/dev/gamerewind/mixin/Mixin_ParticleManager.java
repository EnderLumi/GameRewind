package dev.gamerewind.mixin;

import dev.gamerewind.Replays;
import net.minecraft.client.ParticleManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Slow motion in the replay (0.9.1): particles move only with the replay's world (not ticked in between) and are
 * drawn with its partial tick. The camera's own position for the particles stays Minecraft's.
 */
@Mixin(ParticleManager.class)
public abstract class Mixin_ParticleManager {
    @Inject(method = "tick()V", at = @At("HEAD"), cancellable = true, require = 0)
    private void gamerewind$slowMotion(CallbackInfo ci) {
        if (Replays.freezesWorld()) ci.cancel();
    }

    @ModifyArg(method = {"render(Lnet/minecraft/entity/Entity;F)V", "renderLit(Lnet/minecraft/entity/Entity;F)V"},
        require = 0, index = 2, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/entity/particle/Particle;"
            + "render(Lnet/minecraft/client/render/vertex/BufferBuilder;Lnet/minecraft/entity/Entity;FFFFFF)V"))
    private float gamerewind$particlePartial(float partial) {
        return Replays.worldPartial(partial);
    }
}

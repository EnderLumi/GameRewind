package dev.gamerewind.mixin;

import dev.gamerewind.Replays;
import net.minecraft.entity.Entity;
import net.minecraft.entity.living.ArmorStandEntity;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.entity.projectile.ArrowEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Sounds Minecraft plays for an entity on the client go nowhere in a normal game (the server sends them). In the
 * replay the arrow's "random.bowhit" when it hits a block is played where the recording does not have it – an
 * arrow far from you (0.9.3, FarSounds). Players have their own {@code playSound} (Mixin_PlayerEntity).
 * <p>
 * Invisible armor stands in the video (0.9.7, client: "Mach, dass beim Exportieren unsichtbare Armorstands nicht
 * angezeigt werden … bei Minemen, wo am Anfang immer so Armorstands spawnen, um Daily Streak und Monthly Wins
 * anzuzeigen. Die sind im Replay okay, aber beim Export müssen die weg sein"): the replay's camera is a spectator,
 * and Minecraft draws invisible entities see-through for spectators. While a video is exported an invisible armor
 * stand counts as invisible to the camera too: its body is not drawn, its name (the floating text the server shows
 * with it) still is – as every player saw it in the game.
 */
@Mixin(Entity.class)
public abstract class Mixin_Entity {
    @Shadow
    public abstract boolean isInvisible();

    @Inject(method = "isInvisibleTo", at = @At("HEAD"), cancellable = true, require = 0)
    private void gamerewind$invisibleStandsInVideo(PlayerEntity player, CallbackInfoReturnable<Boolean> cir) {
        if ((Object) this instanceof ArmorStandEntity && isInvisible() && Replays.exportingVideo()) cir.setReturnValue(true);
    }

    @Inject(method = "playSound", at = @At("HEAD"), require = 0)
    private void gamerewind$entitySound(String name, float volume, float pitch, CallbackInfo ci) {
        if ((Object) this instanceof ArrowEntity) Replays.entitySound((Entity) (Object) this, name, volume, pitch);
    }
}

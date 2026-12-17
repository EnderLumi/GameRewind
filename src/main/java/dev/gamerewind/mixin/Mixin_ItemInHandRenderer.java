package dev.gamerewind.mixin;

import dev.gamerewind.Replays;
import net.minecraft.client.entity.living.player.LocalClientPlayerEntity;
import net.minecraft.client.render.ItemInHandRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Slow motion in a player view (0.9.1): eating/drinking and drawing a bow follow the viewed player (the replay's
 * world) – drawn with the world's partial tick (Minecraft counts them in whole ticks). Item switching, the view's
 * rotation, the hand's sway and the swing follow the camera (Minecraft's partial tick): the swing is set per game
 * tick to what the world shows ({@code CameraViews.slowSwing}, 0.9.6 – until 0.9.5 it was drawn with the world's
 * partial tick here as well, a second time, and jumped: "das Zittern in Zeitlupe").
 * <p>
 * The hand's sway (0.9.4, client: "Items in der Hand zittern … dauerhaft ganz leichtes Zittern, bei langsamerem
 * Speed sieht man das auch doller"): Minecraft tilts the hand by 0.1 × (the camera's turn − its eased turn), taking
 * the turn as it is now, not interpolated – fine when the mouse turns it every frame. In a player view the camera is
 * turned once per tick, so that term jumps every tick and falls back within it (a saw tooth: the item shakes,
 * more in slow motion, where a tick lasts longer). In a replay it takes the turn interpolated like the view does.
 */
@Mixin(ItemInHandRenderer.class)
public abstract class Mixin_ItemInHandRenderer {
    @Unique
    private float gamerewind$swayPitchFix, gamerewind$swayYawFix;

    @Inject(method = "applyHandSway", at = @At("HEAD"), require = 0)
    private void gamerewind$swayStart(LocalClientPlayerEntity player, float partial, CallbackInfo ci) {
        gamerewind$swayPitchFix = 0;
        gamerewind$swayYawFix = 0;
        if (!Replays.smoothHandSway()) return;
        // (interpolated − current) × 0.1, added to Minecraft's (current − eased) × 0.1
        gamerewind$swayPitchFix = (player.lastPitch + (player.pitch - player.lastPitch) * partial - player.pitch) * 0.1f;
        gamerewind$swayYawFix = (player.lastYaw + (player.yaw - player.lastYaw) * partial - player.yaw) * 0.1f;
    }

    @ModifyArg(method = "applyHandSway", require = 0, index = 0, at = @At(value = "INVOKE", ordinal = 0,
        target = "Lnet/minecraft/client/render/platform/GlStateManager;rotatef(FFFF)V"))
    private float gamerewind$swayPitch(float angle) {
        return angle + gamerewind$swayPitchFix;
    }

    @ModifyArg(method = "applyHandSway", require = 0, index = 0, at = @At(value = "INVOKE", ordinal = 1,
        target = "Lnet/minecraft/client/render/platform/GlStateManager;rotatef(FFFF)V"))
    private float gamerewind$swayYaw(float angle) {
        return angle + gamerewind$swayYawFix;
    }

    @ModifyArg(method = "renderInFirstPerson(F)V", require = 0, index = 1, at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/render/ItemInHandRenderer;applyConsuming(Lnet/minecraft/client/entity/living/player/ClientPlayerEntity;F)V"))
    private float gamerewind$eatPartial(float partial) {
        return Replays.handPartial(partial);
    }

    @ModifyArg(method = "renderInFirstPerson(F)V", require = 0, index = 0, at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/render/ItemInHandRenderer;applyBowNocking(FLnet/minecraft/client/entity/living/player/ClientPlayerEntity;)V"))
    private float gamerewind$bowPartial(float partial) {
        return Replays.handPartial(partial);
    }
}

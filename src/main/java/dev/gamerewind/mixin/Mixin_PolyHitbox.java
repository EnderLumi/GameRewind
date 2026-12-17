package dev.gamerewind.mixin;

import dev.gamerewind.Replays;
import dev.gamerewind.mc.VideoExport;
import net.minecraft.client.Minecraft;
import net.minecraft.client.TickTimer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * PolyHitbox (OneClient's hit box mod, 1.8.9: {@code HitboxRenderer.renderHitboxes}, called once per frame after
 * the entities; it draws every box itself, lerped with Minecraft's partial tick – source github.com/Polyfrost/
 * PolyHitbox 1.4.6). Only if that mod is there ({@code @Pseudo}, {@code require = 0}):
 * <ul>
 *   <li>never in a video (client 0.9.4: "dass im Export die Hitbox von Spielern angezeigt wird"),</li>
 *   <li>in slow motion the boxes are drawn at the world's time, like the players since 0.9.3 (client: "die Hitboxen
 *       … laggt immer noch enorm") – the partial tick is the world's while PolyHitbox draws.</li>
 * </ul>
 */
@Pseudo
@Mixin(targets = "org.polyfrost.polyhitbox.render.HitboxRenderer", remap = false)
public abstract class Mixin_PolyHitbox {
    @Unique
    private static float gamerewind$gamePartial = Float.NaN;

    @Inject(method = "renderHitboxes", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void gamerewind$beforeHitboxes(CallbackInfo ci) {
        if (VideoExport.running()) {
            ci.cancel();
            return;
        }
        TickTimer timer = ((MinecraftAccessor) Minecraft.getInstance()).gamerewind$timer();
        float world = Replays.worldPartial(timer.partialTick);
        if (world != timer.partialTick) {
            gamerewind$gamePartial = timer.partialTick;
            timer.partialTick = world;
        }
    }

    @Inject(method = "renderHitboxes", at = @At("RETURN"), remap = false, require = 0)
    private void gamerewind$afterHitboxes(CallbackInfo ci) {
        if (Float.isNaN(gamerewind$gamePartial)) return;
        ((MinecraftAccessor) Minecraft.getInstance()).gamerewind$timer().partialTick = gamerewind$gamePartial;
        gamerewind$gamePartial = Float.NaN;
    }
}

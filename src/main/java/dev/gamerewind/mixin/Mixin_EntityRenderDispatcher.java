package dev.gamerewind.mixin;

import dev.gamerewind.Replays;
import net.minecraft.client.render.Culler;
import net.minecraft.client.render.entity.EntityRenderDispatcher;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * In a player view of the replay the camera sits inside that player's head: its body (and name tag) is not
 * drawn, like your own body in first person. Only while a replay shows a player view.
 *
 * <p>Slow motion (0.9.1, moved here in 0.9.3): every entity but the camera and the viewed body is drawn with the
 * replay world's own partial tick. Until 0.9.2 this was changed where {@code WorldRenderer.renderEntities} calls
 * the dispatcher – a renderer mod that draws the entities itself skipped it, and the players jumped ahead and back
 * every game tick (client: "als würden die sich die ganze Zeit etwas nach vorne und dann wieder nach hinten
 * teleportieren"). Now the dispatcher itself draws the entity again with that partial tick, whoever calls it.
 */
@Mixin(EntityRenderDispatcher.class)
public abstract class Mixin_EntityRenderDispatcher {
    @Inject(method = "shouldRender", at = @At("HEAD"), cancellable = true, require = 0)
    private void gamerewind$hideViewedPlayer(Entity entity, Culler culler, double x, double y, double z,
                                             CallbackInfoReturnable<Boolean> cir) {
        if (Replays.isHiddenEntity(entity)) cir.setReturnValue(false);
    }

    /** The entity being drawn again with the world's partial tick (not changed a second time). */
    @Unique
    private Entity gamerewind$redrawing;

    @Inject(method = "render(Lnet/minecraft/entity/Entity;FZ)Z", at = @At("HEAD"), cancellable = true, require = 0)
    private void gamerewind$slowMotion(Entity entity, float partial, boolean force, CallbackInfoReturnable<Boolean> cir) {
        if (entity == gamerewind$redrawing) return;
        float world = Replays.entityPartial(entity, partial);
        if (world == partial) return;
        Entity outer = gamerewind$redrawing;
        gamerewind$redrawing = entity;
        try {
            cir.setReturnValue(((EntityRenderDispatcher) (Object) this).render(entity, world, force));
        } finally {
            gamerewind$redrawing = outer;
        }
    }

    @Inject(method = "renderNameTag", at = @At("HEAD"), cancellable = true, require = 0)
    private void gamerewind$slowMotionNameTag(Entity entity, float partial, CallbackInfo ci) {
        if (entity == gamerewind$redrawing) return;
        float world = Replays.entityPartial(entity, partial);
        if (world == partial) return;
        Entity outer = gamerewind$redrawing;
        gamerewind$redrawing = entity;
        try {
            ((EntityRenderDispatcher) (Object) this).renderNameTag(entity, world);
        } finally {
            gamerewind$redrawing = outer;
        }
        ci.cancel();
    }
}

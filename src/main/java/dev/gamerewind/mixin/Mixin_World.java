package dev.gamerewind.mixin;

import dev.gamerewind.Replays;
import dev.gamerewind.mc.OwnEffects;
import net.minecraft.entity.Entity;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Your own block breaking (World Event 2001: sound + particles), your other own world events (doors …) and your
 * mining cracks are made by your own game; the server sends them only to the others. While recording they go
 * into the recording too (OwnEffects). Only for the client world.
 */
@Mixin(World.class)
public abstract class Mixin_World {
    @Inject(method = "doEvent(Lnet/minecraft/entity/living/player/PlayerEntity;ILnet/minecraft/util/math/BlockPos;I)V",
        at = @At("HEAD"), require = 0)
    private void gamerewind$ownWorldEvent(PlayerEntity player, int event, BlockPos pos, int data, CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        if ((Object) this != mc.world || !OwnEffects.recording()) return;
        boolean own = player != null ? player == mc.player : OwnEffects.inBlockBreak();
        if (own) OwnEffects.worldEvent(event, pos, data);
    }

    /**
     * Slow motion in the replay (0.9.1): between two ticks of the replay's world its entities are not ticked (the
     * camera is) – they stand still and are drawn between their last two positions (see {@code Replays.entityPartial}).
     */
    @Inject(method = "tickEntity(Lnet/minecraft/entity/Entity;Z)V", at = @At("HEAD"), cancellable = true, require = 0)
    private void gamerewind$slowMotion(Entity entity, boolean force, CallbackInfo ci) {
        if (entity != null && Replays.freezesEntity(this, entity)) ci.cancel();
    }

    @Inject(method = "updateBlockMiningProgress", at = @At("HEAD"), require = 0)
    private void gamerewind$ownMining(int entityId, BlockPos pos, int progress, CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        if ((Object) this == mc.world && OwnEffects.recording() && OwnEffects.isOwnId(entityId)) {
            OwnEffects.miningProgress(entityId, pos, progress);
        }
    }
}

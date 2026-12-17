package dev.gamerewind.mixin;

import dev.gamerewind.mc.OwnEffects;
import net.minecraft.client.ClientPlayerInteractionManager;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Marks the moments your game mines (hit sounds every 4 ticks) and breaks a block (World Event 2001 without a
 * player), so OwnEffects can tell them from the same calls made for packets of the server.
 */
@Mixin(ClientPlayerInteractionManager.class)
public abstract class Mixin_ClientPlayerInteractionManager {
    @Inject(method = "tickBlockMining", at = @At("HEAD"), require = 0)
    private void gamerewind$miningStart(BlockPos pos, Direction side, CallbackInfoReturnable<Boolean> cir) {
        OwnEffects.miningTick(true);
    }

    @Inject(method = "tickBlockMining", at = @At("RETURN"), require = 0)
    private void gamerewind$miningEnd(BlockPos pos, Direction side, CallbackInfoReturnable<Boolean> cir) {
        OwnEffects.miningTick(false);
    }

    @Inject(method = "finishMiningBlock", at = @At("HEAD"), require = 0)
    private void gamerewind$breakStart(BlockPos pos, Direction side, CallbackInfoReturnable<Boolean> cir) {
        OwnEffects.blockBreak(true);
    }

    @Inject(method = "finishMiningBlock", at = @At("RETURN"), require = 0)
    private void gamerewind$breakEnd(BlockPos pos, Direction side, CallbackInfoReturnable<Boolean> cir) {
        OwnEffects.blockBreak(false);
    }
}

package dev.gamerewind.mixin;

import net.minecraft.entity.living.player.PlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The camera's eating/drawing timer follows the viewed player's (CameraViews, slow motion 0.9.1). */
@Mixin(PlayerEntity.class)
public interface PlayerEntityAccessor {
    @Accessor("itemUseTimer")
    void gamerewind$setItemUseTimer(int ticks);
}

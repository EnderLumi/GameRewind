package dev.gamerewind.mixin;

import net.minecraft.client.gui.GameGui;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** How long the title and the action bar text are still shown (hidden in other players' views, 0.5.4). */
@Mixin(GameGui.class)
public interface GameGuiAccessor {
    @Accessor("titleTime")
    int gamerewind$getTitleTime();

    @Accessor("titleTime")
    void gamerewind$setTitleTime(int ticks);

    @Accessor("overlayMessageCooldown")
    int gamerewind$getOverlayMessageCooldown();

    @Accessor("overlayMessageCooldown")
    void gamerewind$setOverlayMessageCooldown(int ticks);
}

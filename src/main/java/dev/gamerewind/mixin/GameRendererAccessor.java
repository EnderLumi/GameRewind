package dev.gamerewind.mixin;

import net.minecraft.client.render.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** The field of view Minecraft really uses for the world this frame (for clicking on players in the replay). */
@Mixin(GameRenderer.class)
public interface GameRendererAccessor {
    @Invoker("getFov")
    float gamerewind$getFov(float tickDelta, boolean changingFov);
}

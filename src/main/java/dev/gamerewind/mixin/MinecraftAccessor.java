package dev.gamerewind.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.TickTimer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Video export (M8): Minecraft's own tick timer, and re-sizing the render target to the current size fields. */
@Mixin(Minecraft.class)
public interface MinecraftAccessor {
    @Accessor("timer")
    TickTimer gamerewind$timer();

    /** Resizes the render target and the post shaders to {@code width × height} (Minecraft's fields). */
    @Invoker("onResolutionChanged")
    void gamerewind$onResolutionChanged();
}

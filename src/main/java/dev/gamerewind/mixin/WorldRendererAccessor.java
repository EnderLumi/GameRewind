package dev.gamerewind.mixin;

import net.minecraft.client.render.world.ChunkRenderDispatcher;
import net.minecraft.client.render.world.RenderChunk;
import net.minecraft.client.render.world.WorldRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.Set;

/** Video export (M8): is the vanilla chunk compiling done? */
@Mixin(WorldRenderer.class)
public interface WorldRendererAccessor {
    @Accessor("chunkRenderDispatcher")
    ChunkRenderDispatcher gamerewind$dispatcher();

    @Accessor("dirtyChunks")
    Set<RenderChunk> gamerewind$dirtyChunks();
}

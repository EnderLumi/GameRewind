package dev.gamerewind.mixin;

import dev.gamerewind.mc.VideoExport;
import net.minecraft.client.render.world.ChunkRenderDispatcher;
import net.minecraft.client.render.world.RenderChunk;
import net.minecraft.client.render.world.WorldRenderer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Iterator;
import java.util.Set;

/**
 * Video export (M8): while playing, Minecraft compiles changed chunks on worker threads and shows them a frame or
 * more later – fine live, but a video drawn at its own pace would show holes. During an export every changed chunk
 * that is in view is compiled right away on the render thread (the same {@code rebuildSync} Minecraft uses for chunks
 * right next to you), and finished uploads are taken in completely. Other renderers that replace this method are
 * left alone ({@code require = 0}).
 */
@Mixin(WorldRenderer.class)
public abstract class Mixin_WorldRenderer {
    @Shadow
    private Set<RenderChunk> dirtyChunks;
    @Shadow
    @Final
    private ChunkRenderDispatcher chunkRenderDispatcher;
    @Shadow
    private boolean viewChanged;

    @Inject(method = "compileChunksUntil", at = @At("HEAD"), cancellable = true, require = 0)
    private void gamerewind$everyChunkForTheVideo(long until, CallbackInfo ci) {
        if (!VideoExport.compilesAllChunks()) return;
        viewChanged |= chunkRenderDispatcher.runTasksUntil(Long.MAX_VALUE);
        boolean any = false;
        for (Iterator<RenderChunk> it = dirtyChunks.iterator(); it.hasNext(); ) {
            RenderChunk chunk = it.next();
            chunkRenderDispatcher.rebuildSync(chunk);
            chunk.setDirty(false);
            it.remove();
            any = true;
        }
        if (any) viewChanged = true;
        ci.cancel();
    }
}

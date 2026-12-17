package dev.gamerewind.mixin;

import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.Set;

/**
 * Every entity the server added to the client world – also those still waiting for their chunk, which are not
 * in {@code World.entities} yet (jumping back in place removes them all).
 */
@Mixin(ClientWorld.class)
public interface ClientWorldAccessor {
    @Accessor("forcedEntities")
    Set<Entity> gamerewind$forcedEntities();

    /** Entities whose chunk was not there yet when they were added (Minecraft adds them later). */
    @Accessor("pendingEntities")
    Set<Entity> gamerewind$pendingEntities();
}

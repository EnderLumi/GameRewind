package dev.gamerewind.replay;

import dev.gamerewind.core.Log;
import dev.gamerewind.mixin.ClientWorldAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.util.TypeInstanceMultiMap;
import net.minecraft.world.chunk.WorldChunk;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Keeps the players of a replay drawable, every tick, and logs once a second why Minecraft would not draw one.
 * <p>
 * Minecraft 1.8 loses players in two ways that a replay hits often (the server unloads chunks around teleports and
 * round resets, a jump back replaces chunks):
 * <ul>
 *   <li><b>Unloading a chunk with a player in it</b> takes the player out of the world's entity list but not out of
 *       {@code World.players}, and puts it into the client's queue of entities waiting for their chunk
 *       ({@code pendingEntities}). Re-added from there, it is in {@code players} twice. If the server removes it in
 *       between (measured in the client's recording of 10 Dec 16:38: chunk unloaded at 61.42 s, the player destroyed
 *       at 61.50 s), Minecraft still re-adds the removed entity from the queue – and a removed player then stays in
 *       {@code players} for good (his 0.9.3 log: 224 lines "removed"). Here: removed entities leave the queue,
 *       {@code players} keeps each live player once.</li>
 *   <li><b>A player whose chunk is not there yet</b> (or was replaced) is "linked" to Minecraft's empty placeholder
 *       chunk and is never put into the real one when it arrives – Minecraft draws entities only through the entity
 *       lists of their chunks, so it stays invisible until it walks into another chunk. Here: put back into its chunk
 *       in the same tick (0.5.2–0.9.3 did this once a second – up to a second invisible, and it could hand a stale
 *       duplicate to the chunk).</li>
 * </ul>
 * Logged reasons: "spectator in the tab list" (1.8 does not draw those), "invisible flag" (invisibility potion,
 * respawn time on Minemen), "not in the world's entity list", "removed". If a player is invisible and none of this
 * is logged, another mod draws or culls the entities. Client thread only.
 */
final class VisibilityCheck {
    private static final int LOG_EVERY_TICKS = 20;

    private final Minecraft mc;
    private final Map<Integer, String> lastReasons = new HashMap<>();
    private int ticks;
    private int repaired, stale, repairedLogged, staleLogged;

    VisibilityCheck(Minecraft mc) {
        this.mc = mc;
    }

    /** Players put back into their chunk's entity list so far. */
    int repaired() {
        return repaired;
    }

    /** Removed or doubled entries taken out of the players list and the waiting queue so far. */
    int stale() {
        return stale;
    }

    void tick() {
        ClientWorld world = mc.world;
        if (world == null) return;
        try {
            clean(world);
            for (PlayerEntity e : world.players) {
                if (e != mc.player) repairChunk(world, e);
            }
        } catch (RuntimeException e) {
            Log.warn("Replay: could not check the players' entity lists", e);
        }
        if (++ticks % LOG_EVERY_TICKS != 0) return;
        if (repaired > repairedLogged || stale > staleLogged) {
            Log.info("Replay: " + (repaired - repairedLogged) + " player(s) put back into their chunk (Minecraft would not"
                + " have drawn them), " + (stale - staleLogged) + " stale entries left out of the players list");
            repairedLogged = repaired;
            staleLogged = stale;
        }
        logReasons(world);
    }

    /**
     * {@code players}: each live player once (live = in the world's entity list). One that waits for its chunk is
     * added again by Minecraft when the chunk is there. The waiting queue: no removed entities.
     */
    private void clean(ClientWorld world) {
        Set<Entity> pending = ((ClientWorldAccessor) world).gamerewind$pendingEntities();
        if (!pending.isEmpty()) {
            int before = pending.size();
            pending.removeIf(e -> e.removed);
            stale += before - pending.size();
        }
        List<PlayerEntity> players = world.players;
        if (players.size() <= 1) return; // only the camera
        Set<Entity> loaded = Collections.newSetFromMap(new IdentityHashMap<>(world.entities.size() * 2));
        loaded.addAll(world.entities);
        Set<PlayerEntity> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (int i = players.size() - 1; i >= 0; i--) {
            PlayerEntity e = players.get(i);
            boolean keep = e == mc.player || !e.removed && loaded.contains(e);
            keep &= seen.add(e);
            if (!keep) {
                players.remove(i);
                stale++;
            }
        }
    }

    /** Minecraft draws an entity only through the list of its chunk section: put it back if it is not there. */
    private void repairChunk(ClientWorld world, PlayerEntity e) {
        if (e.removed || !e.inChunk) return; // not linked yet: Minecraft links it as soon as its chunk is there
        int cx = (int) Math.floor(e.x / 16.0), cz = (int) Math.floor(e.z / 16.0);
        if (e.chunkX != cx || e.chunkZ != cz) return; // moving to another chunk: Minecraft does it in the next tick
        WorldChunk chunk = world.getChunkAt(cx, cz);
        if (chunk == null || chunk.isEmpty()) return; // not there yet: checked again next tick
        TypeInstanceMultiMap<Entity>[] sections = chunk.getEntities();
        int sy = Math.max(0, Math.min(sections.length - 1, (int) Math.floor(e.y / 16.0)));
        if (e.chunkY == sy && sections[sy].contains(e)) return;
        if (e.chunkY != sy && e.chunkY >= 0 && e.chunkY < sections.length && sections[e.chunkY].contains(e)) return;
        chunk.addEntity(e);
        repaired++;
    }

    private void logReasons(ClientWorld world) {
        Set<Integer> seenIds = new HashSet<>();
        for (PlayerEntity e : new ArrayList<>(world.players)) {
            if (e == mc.player) continue;
            int id = e.getNetworkId();
            seenIds.add(id);
            List<String> why = new ArrayList<>(2);
            if (e.removed) why.add("removed");
            else if (!world.entities.contains(e)) why.add("not in the world's entity list");
            if (e.isSpectator()) why.add("spectator in the tab list");
            if (e.isInvisible()) why.add("invisible flag");
            String reasons = String.join(", ", why);
            String before = lastReasons.put(id, reasons);
            if (before == null ? !reasons.isEmpty() : !before.equals(reasons)) {
                Log.info("Replay: player " + e.getName() + (reasons.isEmpty() ? " is drawn normally again"
                    : " is not drawn by Minecraft: " + reasons));
            }
        }
        lastReasons.keySet().retainAll(seenIds);
    }
}

package dev.gamerewind.replay;

import dev.gamerewind.keyframe.ChunkTouch;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.function.LongConsumer;

/**
 * Remembers which chunks of the replay world changed when, so a jump back can keep the world: only the chunks
 * that changed since the keyframe are replaced by the keyframe's, everything else stays loaded and rendered.
 * (Unloading the whole world instead makes Minecraft rebuild every chunk and run a full garbage collection.)
 *
 * <p>Rule: a chunk is up to date for the keyframe at time K if it is loaded and nothing touched it at or after K
 * (and nothing touched its 8 neighbours either – Minecraft relights across chunk borders on its own). This holds
 * because every packet the replay applies is tracked here; a new world (other dimension, full rebuild) clears it.
 * Minecraft-independent, tested offline. Client thread only.
 */
public final class ChunkHistory {
    /** Chunk → stream time (µs) of the last packet that touched it. */
    private final HashMap<Long, Long> lastChange = new HashMap<>();
    private final HashSet<Long> loaded = new HashSet<>();
    private long now;
    private final ChunkTouch.Sink tracker = new ChunkTouch.Sink() {
        @Override
        public void changed(int cx, int cz) {
            lastChange.put(ChunkTouch.key(cx, cz), now);
        }

        @Override
        public void loaded(int cx, int cz) {
            loaded.add(ChunkTouch.key(cx, cz));
        }

        @Override
        public void unloaded(int cx, int cz) {
            loaded.remove(ChunkTouch.key(cx, cz));
        }
    };

    // while a keyframe is applied on top of the world
    private HashSet<Long> changedSince;          // null: no keyframe in progress
    private boolean replaceAll;
    private final HashMap<Long, Boolean> replace = new HashMap<>(); // decided once per chunk, before touching it
    private final HashSet<Long> inKeyframe = new HashSet<>();
    private int kept;
    private int replaced;

    /** A new world: nothing is known. */
    public void clear() {
        lastChange.clear();
        loaded.clear();
    }

    /** Records an applied packet ({@code [VarInt id][fields]}) at stream time {@code timeUs}. */
    public void track(byte[] packet, long timeUs) {
        if (packet.length == 0 || !ChunkTouch.mayTouch(packet[0] & 0xFF)) return; // chunk ids are 1-byte VarInts
        now = timeUs;
        ChunkTouch.scan(packet, 0, packet.length, tracker);
    }

    public boolean isLoaded(int cx, int cz) {
        return loaded.contains(ChunkTouch.key(cx, cz));
    }

    public int loadedCount() {
        return loaded.size();
    }

    /**
     * Starts applying the keyframe at {@code keyframeUs} on top of the world. {@code replaceAll}: the changes up
     * to the keyframe are unknown (jumping forwards past packets that were never applied) – every chunk of the
     * keyframe is replaced then.
     */
    public void beginKeyframe(long keyframeUs, boolean replaceAll) {
        this.replaceAll = replaceAll;
        changedSince = new HashSet<>();
        replace.clear();
        inKeyframe.clear();
        kept = 0;
        replaced = 0;
        if (replaceAll) return;
        for (Map.Entry<Long, Long> e : lastChange.entrySet()) {
            if (e.getValue() < keyframeUs) continue;
            int x = ChunkTouch.keyX(e.getKey()), z = ChunkTouch.keyZ(e.getKey());
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) changedSince.add(ChunkTouch.key(x + dx, z + dz));
            }
        }
    }

    public boolean inKeyframe() {
        return changedSince != null;
    }

    private boolean replaces(long key) {
        Boolean r = replace.get(key);
        if (r == null) {
            r = replaceAll || !loaded.contains(key) || changedSince.contains(key);
            replace.put(key, r);
        }
        return r;
    }

    /**
     * A packet of the keyframe. Returns what to apply: the packet, a Map Chunk Bulk reduced to the chunks to
     * replace, or null (nothing – the loaded chunks already are in the keyframe's state). Loaded chunks that get
     * replaced are passed to {@code unloadFirst} before (loading a chunk over a loaded one would keep the old
     * chunk's block entities in Minecraft's world).
     */
    public byte[] keyframePacket(byte[] packet, LongConsumer unloadFirst) {
        if (changedSince == null || packet.length == 0 || !ChunkTouch.mayTouch(packet[0] & 0xFF)) return packet;
        List<Long> chunks = new ArrayList<>(1);
        boolean[] loads = {false};
        ChunkTouch.scan(packet, 0, packet.length, new ChunkTouch.Sink() {
            @Override
            public void changed(int cx, int cz) {
                chunks.add(ChunkTouch.key(cx, cz));
            }

            @Override
            public void loaded(int cx, int cz) {
                loads[0] = true;
            }
        });
        if (chunks.isEmpty()) return packet;
        if (!loads[0]) { // block changes, signs, block entities: only on top of a replaced chunk
            for (long k : chunks) if (replaces(k)) return packet;
            return null;
        }
        boolean bulk = ChunkTouch.isBulk(packet[0] & 0xFF);
        for (long k : chunks) {
            inKeyframe.add(k);
            if (replaces(k)) {
                replaced++;
                if (loaded.contains(k)) unloadFirst.accept(k);
            } else {
                kept++;
            }
        }
        if (bulk) return ChunkTouch.filterBulk(packet, this::replaces);
        return replaces(chunks.get(0)) ? packet : null;
    }

    /** Ends the keyframe. Returns the loaded chunks it does not contain: they must be unloaded. */
    public long[] endKeyframe() {
        ArrayList<Long> gone = new ArrayList<>();
        for (long k : loaded) if (!inKeyframe.contains(k)) gone.add(k);
        changedSince = null;
        replace.clear();
        inKeyframe.clear();
        long[] out = new long[gone.size()];
        for (int i = 0; i < out.length; i++) out[i] = gone.get(i);
        return out;
    }

    /** Chunks of the last keyframe that stayed as they were. */
    public int keptCount() {
        return kept;
    }

    /** Chunks of the last keyframe that were replaced (or newly loaded). */
    public int replacedCount() {
        return replaced;
    }
}

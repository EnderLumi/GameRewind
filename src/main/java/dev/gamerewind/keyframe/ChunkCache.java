package dev.gamerewind.keyframe;

import dev.gamerewind.core.Log;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;

/**
 * The loaded chunks as the client sees them (spec 5.3.1), kept on the recorder thread from the raw packets:
 * per chunk the data of the last full chunk packet plus everything that changed it afterwards, in order
 * (block changes, partial chunk updates, sign texts, block entities). The chunk bytes are never patched,
 * so the client in the replay computes light exactly like the live client did.
 *
 * <p>Only exact simplifications are applied ({@link #compact}): when the same position changes twice in a
 * row in the same way (block, sign text, block entity of the same kind) the older change is dropped.
 */
final class ChunkCache {
    private static final byte BLOCK = 0;
    private static final byte SECTIONS = 1;
    private static final byte SIGN = 2;
    private static final byte BLOCK_ENTITY = 3;

    /** Run {@link #compact} when a chunk has this many changes (doubles after each run). */
    private static final int COMPACT_MIN = 256;
    /** Keyframe packets: at most this many chunks / bytes per Map Chunk Bulk, block changes per packet. */
    private static final int BULK_MAX_CHUNKS = 16;
    private static final int BULK_MAX_BYTES = 1 << 20;
    private static final int MULTI_MAX_RECORDS = 4096;

    /** One change of a chunk. {@code key}: local position {@code y<<8 | z<<4 | x} or a section mask. */
    private record Op(byte kind, int key, int value, byte[] raw) {
        int size() {
            return raw == null ? 6 : raw.length;
        }
    }

    static final class Chunk {
        final int x;
        final int z;
        final int mask;
        final byte[] data; // sections, block light, [sky light], biomes – exactly as received
        final ArrayList<Op> ops = new ArrayList<>();
        int compactAt = COMPACT_MIN;

        Chunk(int x, int z, int mask, byte[] data) {
            this.x = x;
            this.z = z;
            this.mask = mask;
            this.data = data;
        }
    }

    private final LinkedHashMap<Long, Chunk> chunks = new LinkedHashMap<>();
    private long dataBytes;
    private long opBytes;
    private boolean bigChunkLogged;

    private static long key(int x, int z) {
        return ((long) x << 32) | (z & 0xFFFFFFFFL);
    }

    int size() {
        return chunks.size();
    }

    /** Bytes of chunk data held (heap), for the metrics. */
    long dataBytes() {
        return dataBytes;
    }

    long opBytes() {
        return opBytes;
    }

    void clear() {
        chunks.clear();
        dataBytes = 0;
        opBytes = 0;
    }

    private void put(Chunk c) {
        Chunk old = chunks.put(key(c.x, c.z), c);
        if (old != null) forget(old);
        dataBytes += c.data.length;
    }

    private void forget(Chunk c) {
        dataBytes -= c.data.length;
        for (Op op : c.ops) opBytes -= op.size();
    }

    // ------------------------------------------------------------------ packets (reader after the packet id)

    /** 0x21 Chunk Data: {@code int x, int z, bool full, ushort mask, VarInt size, bytes}. */
    void chunkData(Rd r, int packetStart) {
        int x = r.i32();
        int z = r.i32();
        boolean full = r.bool();
        int mask = r.u16();
        int size = r.varInt();
        int dataStart = r.pos();
        r.skip(size);
        long k = key(x, z);
        if (full) {
            if (mask == 0) {
                Chunk old = chunks.remove(k); // "full chunk without sections" = unload
                if (old != null) forget(old);
            } else {
                put(new Chunk(x, z, mask, r.copy(dataStart, dataStart + size)));
            }
        } else if (mask != 0) {
            Chunk c = chunks.get(k);
            if (c != null) add(c, new Op(SECTIONS, mask, 0, r.copy(packetStart, r.end())));
        }
    }

    /** 0x26 Map Chunk Bulk: {@code bool sky, VarInt n, n×(int x, int z, ushort mask), data...}. */
    void mapChunkBulk(Rd r) {
        boolean sky = r.bool();
        int n = r.varInt();
        if (n < 0 || n > 4096) throw new IllegalStateException("bad chunk count " + n);
        int metaStart = r.pos();
        r.skip(n * 10);
        int dataPos = r.pos();
        for (int i = 0; i < n; i++) {
            int m = metaStart + i * 10;
            r.pos(m);
            int x = r.i32();
            int z = r.i32();
            int mask = r.u16();
            int len = Proto.chunkDataLength(mask, sky, true);
            put(new Chunk(x, z, mask, r.copy(dataPos, dataPos + len)));
            dataPos += len;
        }
        r.pos(dataPos);
    }

    /** 0x23 Block Change. */
    void blockChange(long pos, int state) {
        int y = Proto.posY(pos);
        if (y < 0 || y > 255) return; // the client ignores those
        int x = Proto.posX(pos);
        int z = Proto.posZ(pos);
        Chunk c = chunks.get(key(x >> 4, z >> 4));
        if (c != null) add(c, new Op(BLOCK, local(x, y, z), state, null));
    }

    /** 0x22 Multi Block Change: {@code int cx, int cz, VarInt n, n×(short xz|y, VarInt state)}. */
    void multiBlockChange(Rd r) {
        int cx = r.i32();
        int cz = r.i32();
        int n = r.varInt();
        Chunk c = chunks.get(key(cx, cz));
        for (int i = 0; i < n; i++) {
            int packed = r.u16();   // x<<12 | z<<8 | y
            int state = r.varInt();
            if (c != null) {
                int lx = packed >> 12 & 15, lz = packed >> 8 & 15, y = packed & 255;
                add(c, new Op(BLOCK, y << 8 | lz << 4 | lx, state, null));
            }
        }
    }

    /** 0x33 Update Sign / 0x35 Update Block Entity: kept as raw packets. {@code action} 0 = sign. */
    void blockEntity(long pos, int action, byte[] rawPacket) {
        int y = Proto.posY(pos);
        if (y < 0 || y > 255) return;
        int x = Proto.posX(pos);
        int z = Proto.posZ(pos);
        Chunk c = chunks.get(key(x >> 4, z >> 4));
        if (c == null) return;
        add(c, new Op(action == 0 ? SIGN : BLOCK_ENTITY, local(x, y, z), action, rawPacket));
    }

    private static int local(int x, int y, int z) {
        return y << 8 | (z & 15) << 4 | (x & 15);
    }

    private void add(Chunk c, Op op) {
        c.ops.add(op);
        opBytes += op.size();
        if (c.ops.size() >= c.compactAt) {
            compact(c);
            c.compactAt = Math.max(COMPACT_MIN, c.ops.size() * 2);
            if (c.ops.size() > 50_000 && !bigChunkLogged) {
                bigChunkLogged = true;
                Log.info("Chunk " + c.x + "," + c.z + " has " + c.ops.size() + " changes since it was loaded");
            }
        }
    }

    /**
     * Drops a change when the next change at the same position is of the same kind (block after block, sign
     * text after sign text, block entity data after the same kind of block entity data) – the newer one fully
     * replaces it, so the result on the client is identical. Everything else stays, in order.
     */
    private void compact(Chunk c) {
        if (c.ops.size() < 2) return;
        HashMap<Integer, Op> newer = new HashMap<>();
        ArrayList<Op> kept = new ArrayList<>(c.ops.size());
        for (int i = c.ops.size() - 1; i >= 0; i--) {
            Op op = c.ops.get(i);
            if (op.kind == SECTIONS) {
                kept.add(op);
                continue;
            }
            Op next = newer.put(op.key, op);
            boolean replaced = next != null && next.kind == op.kind
                && (op.kind != BLOCK_ENTITY || next.value == op.value); // same block entity data kind
            if (replaced) {
                opBytes -= op.size();
                continue; // the next change at this position fully replaces it
            }
            kept.add(op);
        }
        java.util.Collections.reverse(kept);
        c.ops.clear();
        c.ops.addAll(kept);
    }

    // ------------------------------------------------------------------ keyframe

    /**
     * Writes all chunks: first the chunk data (as Map Chunk Bulk packets, like a server sends them on join),
     * then the changes of each chunk in their original order.
     */
    void write(KeyframeWriter out, boolean sky) {
        ArrayList<Chunk> bulk = new ArrayList<>();
        int bulkBytes = 0;
        for (Chunk c : chunks.values()) {
            compact(c);
            if (c.data.length == Proto.chunkDataLength(c.mask, sky, true)) {
                if (bulk.size() == BULK_MAX_CHUNKS || bulkBytes + c.data.length > BULK_MAX_BYTES && !bulk.isEmpty()) {
                    writeBulk(out, bulk, sky);
                    bulk.clear();
                    bulkBytes = 0;
                }
                bulk.add(c);
                bulkBytes += c.data.length;
            } else if (c.mask != 0) {
                // unusual size (server sent it for another sky setting): send exactly as received
                Wr w = out.begin(Proto.CHUNK_DATA);
                w.i32(c.x).i32(c.z).bool(true).i16(c.mask).varInt(c.data.length).bytes(c.data);
                out.end();
            }
        }
        if (!bulk.isEmpty()) writeBulk(out, bulk, sky);

        for (Chunk c : chunks.values()) writeOps(out, c);
    }

    private static void writeBulk(KeyframeWriter out, ArrayList<Chunk> list, boolean sky) {
        Wr w = out.begin(Proto.MAP_CHUNK_BULK);
        w.bool(sky).varInt(list.size());
        for (Chunk c : list) w.i32(c.x).i32(c.z).i16(c.mask);
        for (Chunk c : list) w.bytes(c.data);
        out.end();
    }

    private static void writeOps(KeyframeWriter out, Chunk c) {
        int i = 0;
        int n = c.ops.size();
        while (i < n) {
            Op op = c.ops.get(i);
            if (op.kind != BLOCK) {
                out.raw(op.raw);
                i++;
                continue;
            }
            int j = i;
            while (j < n && j - i < MULTI_MAX_RECORDS && c.ops.get(j).kind == BLOCK) j++;
            Wr w = out.begin(Proto.MULTI_BLOCK_CHANGE);
            w.i32(c.x).i32(c.z).varInt(j - i);
            for (int k = i; k < j; k++) {
                Op b = c.ops.get(k);
                int y = b.key >> 8, lz = b.key >> 4 & 15, lx = b.key & 15;
                w.i16(lx << 12 | lz << 8 | y).varInt(b.value);
            }
            out.end();
            i = j;
        }
    }

    /** For tests and metrics: number of stored changes over all chunks. */
    int opCount() {
        int n = 0;
        for (Iterator<Chunk> it = chunks.values().iterator(); it.hasNext(); ) n += it.next().ops.size();
        return n;
    }
}

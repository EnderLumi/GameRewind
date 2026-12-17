package dev.gamerewind.keyframe;

import java.io.ByteArrayOutputStream;
import java.util.function.LongPredicate;

/**
 * Which chunks a recorded packet changes – for jumping back without unloading the world: only the chunks that
 * changed after the keyframe have to be reset (see ReplayPlayer). Works on raw packet bytes ({@code [VarInt id]
 * [fields]}, protocol 47, big-endian), Minecraft-independent so it is tested offline.
 */
public final class ChunkTouch {
    private ChunkTouch() {}

    /** Receives what a packet does to chunks. */
    public interface Sink {
        /**
         * Contents of the chunk change (blocks, block entities, a chest lid or piston via Block Action, a new or
         * removed chunk).
         */
        void changed(int cx, int cz);

        /** The chunk is loaded (full chunk data). */
        default void loaded(int cx, int cz) {}

        /** The chunk is unloaded. */
        default void unloaded(int cx, int cz) {}
    }

    public static long key(int cx, int cz) {
        return ((long) cx << 32) | (cz & 0xFFFFFFFFL);
    }

    public static int keyX(long key) {
        return (int) (key >> 32);
    }

    public static int keyZ(long key) {
        return (int) key;
    }

    /** Is this packet id one that can change chunks? (Cheap pre-check for every packet.) */
    public static boolean mayTouch(int id) {
        return id == Proto.CHUNK_DATA || id == Proto.MULTI_BLOCK_CHANGE || id == Proto.BLOCK_CHANGE
            || id == Proto.MAP_CHUNK_BULK || id == Proto.UPDATE_SIGN || id == Proto.UPDATE_BLOCK_ENTITY
            || id == Proto.BLOCK_ACTION || id == Proto.EXPLOSION;
    }

    /** Map Chunk Bulk (several chunks in one packet)? */
    public static boolean isBulk(int id) {
        return id == Proto.MAP_CHUNK_BULK;
    }

    /** Reports the chunks {@code packet[off .. off+len)} touches. Malformed packets are ignored. */
    public static void scan(byte[] packet, int off, int len, Sink sink) {
        try {
            In in = new In(packet, off, len);
            int id = in.varInt();
            switch (id) {
                case Proto.CHUNK_DATA -> {
                    int x = in.i32(), z = in.i32();
                    boolean full = in.u8() != 0;
                    int mask = in.u16();
                    sink.changed(x, z);
                    if (full && mask == 0) sink.unloaded(x, z);
                    else if (full) sink.loaded(x, z);
                }
                case Proto.MAP_CHUNK_BULK -> {
                    in.u8(); // sky light
                    int n = in.varInt();
                    for (int i = 0; i < n; i++) {
                        int x = in.i32(), z = in.i32();
                        in.u16();
                        sink.changed(x, z);
                        sink.loaded(x, z);
                    }
                }
                case Proto.MULTI_BLOCK_CHANGE -> sink.changed(in.i32(), in.i32());
                case Proto.BLOCK_CHANGE, Proto.UPDATE_SIGN, Proto.UPDATE_BLOCK_ENTITY, Proto.BLOCK_ACTION -> {
                    long pos = in.i64();
                    sink.changed(Proto.posX(pos) >> 4, Proto.posZ(pos) >> 4);
                }
                case Proto.EXPLOSION -> {
                    int x = (int) Math.floor(in.f32()), y = (int) Math.floor(in.f32()), z = (int) Math.floor(in.f32());
                    in.f32(); // radius
                    int n = in.i32();
                    long last = Long.MIN_VALUE;
                    for (int i = 0; i < n; i++) {
                        int bx = x + in.i8();
                        in.i8();
                        int bz = z + in.i8();
                        long k = key(bx >> 4, bz >> 4);
                        if (k != last) sink.changed(bx >> 4, bz >> 4);
                        last = k;
                    }
                }
                default -> { }
            }
        } catch (RuntimeException malformed) {
            // the replay applies the packet anyway (or fails on it): nothing to track
        }
    }

    /**
     * A Map Chunk Bulk with only the chunks {@code keep} accepts, or null if none is left (then the packet is
     * not applied at all). The packet as given if all are kept.
     */
    public static byte[] filterBulk(byte[] packet, LongPredicate keep) {
        In in = new In(packet, 0, packet.length);
        int id = in.varInt();
        if (id != Proto.MAP_CHUNK_BULK) throw new IllegalArgumentException("not a Map Chunk Bulk: " + id);
        boolean sky = in.u8() != 0;
        int n = in.varInt();
        int[] xs = new int[n], zs = new int[n], masks = new int[n];
        for (int i = 0; i < n; i++) {
            xs[i] = in.i32();
            zs[i] = in.i32();
            masks[i] = in.u16();
        }
        int dataPos = in.pos;
        int kept = 0;
        boolean[] k = new boolean[n];
        for (int i = 0; i < n; i++) if (k[i] = keep.test(key(xs[i], zs[i]))) kept++;
        if (kept == n) return packet;
        if (kept == 0) return null;
        Wr w = new Wr().varInt(id).bool(sky).varInt(kept);
        for (int i = 0; i < n; i++) if (k[i]) w.i32(xs[i]).i32(zs[i]).i16(masks[i]);
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        int p = dataPos;
        for (int i = 0; i < n; i++) {
            int l = Proto.chunkDataLength(masks[i], sky, true);
            if (k[i]) data.write(packet, p, l);
            p += l;
        }
        if (p > packet.length) throw new IllegalArgumentException("bulk data too short");
        byte[] head = w.toByteArray();
        byte[] out = new byte[head.length + data.size()];
        System.arraycopy(head, 0, out, 0, head.length);
        System.arraycopy(data.toByteArray(), 0, out, head.length, data.size());
        return out;
    }

    /**
     * An "unload chunk" packet: Chunk Data, full, no sections. The 1.8 client unloads on "full and mask 0" and
     * ignores the data then, so the data is empty.
     */
    public static byte[] unloadPacket(int cx, int cz) {
        return new Wr().varInt(Proto.CHUNK_DATA).i32(cx).i32(cz).bool(true).i16(0).varInt(0).toByteArray();
    }

    /** Minimal big-endian reader. */
    private static final class In {
        final byte[] b;
        int pos;
        final int end;

        In(byte[] b, int off, int len) {
            this.b = b;
            this.pos = off;
            this.end = off + len;
        }

        int u8() {
            if (pos >= end) throw new IndexOutOfBoundsException();
            return b[pos++] & 0xFF;
        }

        int i8() {
            return (byte) u8();
        }

        int u16() {
            return u8() << 8 | u8();
        }

        int i32() {
            return u8() << 24 | u8() << 16 | u8() << 8 | u8();
        }

        long i64() {
            return (long) i32() << 32 | (i32() & 0xFFFFFFFFL);
        }

        float f32() {
            return Float.intBitsToFloat(i32());
        }

        int varInt() {
            int v = 0;
            for (int k = 0; k < 5; k++) {
                int c = u8();
                v |= (c & 0x7F) << (7 * k);
                if ((c & 0x80) == 0) return v;
            }
            throw new IllegalStateException("VarInt too long");
        }
    }
}

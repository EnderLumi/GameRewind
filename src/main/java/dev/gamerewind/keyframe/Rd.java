package dev.gamerewind.keyframe;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

/**
 * Minimal reader for protocol-47 packet bytes (big-endian, Minecraft VarInts), working with absolute indexes
 * on a {@link ByteBuffer} so nothing is copied. Malformed data throws {@link IndexOutOfBoundsException} or
 * {@link IllegalStateException}; {@link WorldState} catches that per packet. One instance is reused.
 */
final class Rd {
    private ByteBuffer b;
    private int p;
    private int end;
    // big-endian views of the last two source buffers (the recorder alternates between its two rings)
    private ByteBuffer sourceA, viewA, sourceB, viewB;

    /**
     * Reads {@code length} bytes at absolute {@code start}. Packet data is big-endian; capture rings use the
     * native byte order, so a big-endian view of such a buffer is made once and cached.
     */
    Rd set(ByteBuffer buffer, int start, int length) {
        if (buffer == sourceA) {
            this.b = viewA;
        } else if (buffer == sourceB) {
            this.b = viewB;
        } else {
            ByteBuffer view = buffer.order() == java.nio.ByteOrder.BIG_ENDIAN
                ? buffer : buffer.duplicate().order(java.nio.ByteOrder.BIG_ENDIAN);
            sourceB = sourceA;
            viewB = viewA;
            sourceA = buffer;
            viewA = view;
            this.b = view;
        }
        this.p = start;
        this.end = start + length;
        return this;
    }

    Rd set(byte[] array) {
        return set(ByteBuffer.wrap(array), 0, array.length);
    }

    ByteBuffer buffer() {
        return b;
    }

    int pos() {
        return p;
    }

    void pos(int position) {
        if (position < 0 || position > end) throw new IndexOutOfBoundsException("pos " + position);
        p = position;
    }

    int end() {
        return end;
    }

    int remaining() {
        return end - p;
    }

    private int need(int n) {
        int at = p;
        if (n < 0 || at + n > end) throw new IndexOutOfBoundsException("packet too short");
        p = at + n;
        return at;
    }

    void skip(int n) {
        need(n);
    }

    byte i8() {
        return b.get(need(1));
    }

    int u8() {
        return b.get(need(1)) & 0xFF;
    }

    boolean bool() {
        return b.get(need(1)) != 0;
    }

    short i16() {
        return b.getShort(need(2));
    }

    int u16() {
        return b.getShort(need(2)) & 0xFFFF;
    }

    int i32() {
        return b.getInt(need(4));
    }

    long i64() {
        return b.getLong(need(8));
    }

    float f32() {
        return b.getFloat(need(4));
    }

    double f64() {
        return b.getDouble(need(8));
    }

    int varInt() {
        int value = 0;
        for (int k = 0; k < 5; k++) {
            int x = u8();
            value |= (x & 0x7F) << (7 * k);
            if ((x & 0x80) == 0) return value;
        }
        throw new IllegalStateException("VarInt too long");
    }

    long varLong() {
        long value = 0;
        for (int k = 0; k < 10; k++) {
            int x = u8();
            value |= (long) (x & 0x7F) << (7 * k);
            if ((x & 0x80) == 0) return value;
        }
        throw new IllegalStateException("VarLong too long");
    }

    String string() {
        int len = varInt();
        int at = need(len);
        byte[] bytes = new byte[len];
        b.get(at, bytes);
        return new String(bytes, StandardCharsets.UTF_8);
    }

    void skipString() {
        skip(varInt());
    }

    /** Copies {@code [from, to)} (absolute indexes) into a new array. */
    byte[] copy(int from, int to) {
        if (from < 0 || to > end || from > to) throw new IndexOutOfBoundsException("copy " + from + ".." + to);
        byte[] out = new byte[to - from];
        b.get(from, out);
        return out;
    }

    byte[] bytes(int n) {
        int at = need(n);
        byte[] out = new byte[n];
        b.get(at, out);
        return out;
    }

    /** Item stack ("Slot"): short id; if id >= 0: byte count, short damage, NBT. */
    void skipSlot() {
        short id = i16();
        if (id < 0) return;
        skip(3);
        skipNbt();
    }

    /** Optional NBT as written by {@code PacketByteBuf.writeNbtCompound}: a single 0 byte means "none". */
    void skipNbt() {
        int type = u8();
        if (type == 0) return;
        skip(u16());           // root name
        skipNbtPayload(type, 0);
    }

    private void skipNbtPayload(int type, int depth) {
        if (depth > 512) throw new IllegalStateException("NBT too deep");
        switch (type) {
            case 1 -> skip(1);
            case 2 -> skip(2);
            case 3, 5 -> skip(4);
            case 4, 6 -> skip(8);
            case 7 -> skip(nonNegative(i32()));
            case 8 -> skip(u16());
            case 9 -> {
                int element = u8();
                int n = nonNegative(i32());
                for (int i = 0; i < n; i++) skipNbtPayload(element, depth + 1);
            }
            case 10 -> {
                while (true) {
                    int t = u8();
                    if (t == 0) break;
                    skip(u16());
                    skipNbtPayload(t, depth + 1);
                }
            }
            case 11 -> skip(nonNegative(i32()) * 4);
            default -> throw new IllegalStateException("bad NBT tag " + type);
        }
    }

    private static int nonNegative(int n) {
        if (n < 0) throw new IllegalStateException("negative length");
        return n;
    }

    /** Entity metadata list (1.8): entries {@code [type<<5 | index][value]} until 0x7F. */
    void skipMetadata() {
        while (true) {
            int header = u8();
            if (header == 0x7F) return;
            skipMetadataValue(header >> 5);
        }
    }

    void skipMetadataValue(int type) {
        switch (type) {
            case 0 -> skip(1);
            case 1 -> skip(2);
            case 2, 3 -> skip(4);
            case 4 -> skipString();
            case 5 -> skipSlot();
            case 6, 7 -> skip(12);
            default -> throw new IllegalStateException("bad metadata type " + type);
        }
    }

    static int varIntSize(int value) {
        int n = 1;
        while ((value & ~0x7F) != 0) {
            value >>>= 7;
            n++;
        }
        return n;
    }
}

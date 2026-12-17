package dev.gamerewind.format;

import java.nio.ByteBuffer;

/** Minecraft-style VarInt / VarLong (7 bits per byte, little-endian groups, high bit = more). */
public final class VarInts {
    private VarInts() {}

    public static int sizeOfVarInt(int value) {
        if ((value & 0xFFFFFF80) == 0) return 1;
        if ((value & 0xFFFFC000) == 0) return 2;
        if ((value & 0xFFE00000) == 0) return 3;
        if ((value & 0xF0000000) == 0) return 4;
        return 5;
    }

    public static int sizeOfVarLong(long value) {
        int size = 1;
        while ((value & ~0x7FL) != 0) {
            value >>>= 7;
            size++;
        }
        return size;
    }

    /** Relative put. */
    public static void writeVarInt(ByteBuffer buf, int value) {
        while ((value & ~0x7F) != 0) {
            buf.put((byte) ((value & 0x7F) | 0x80));
            value >>>= 7;
        }
        buf.put((byte) value);
    }

    /** Relative put. */
    public static void writeVarLong(ByteBuffer buf, long value) {
        while ((value & ~0x7FL) != 0) {
            buf.put((byte) ((value & 0x7F) | 0x80));
            value >>>= 7;
        }
        buf.put((byte) value);
    }

    /** Relative get. Throws {@link IllegalStateException} for VarInts longer than 5 bytes. */
    public static int readVarInt(ByteBuffer buf) {
        int value = 0;
        for (int shift = 0; shift < 35; shift += 7) {
            byte b = buf.get();
            value |= (b & 0x7F) << shift;
            if ((b & 0x80) == 0) return value;
        }
        throw new IllegalStateException("VarInt too long");
    }

    /** Relative get. Throws {@link IllegalStateException} for VarLongs longer than 10 bytes. */
    public static long readVarLong(ByteBuffer buf) {
        long value = 0;
        for (int shift = 0; shift < 70; shift += 7) {
            byte b = buf.get();
            value |= (long) (b & 0x7F) << shift;
            if ((b & 0x80) == 0) return value;
        }
        throw new IllegalStateException("VarLong too long");
    }

    /**
     * Absolute peek of a VarInt at {@code index} without touching the buffer position.
     * Returns -1 if the bytes before {@code limit} do not hold a complete, valid VarInt.
     * (Packet ids are never negative, so -1 is a safe "unknown" marker for the capture path.)
     */
    public static int peekVarInt(ByteBuffer buf, int index, int limit) {
        int value = 0;
        for (int i = 0; i < 5; i++) {
            if (index + i >= limit) return -1;
            byte b = buf.get(index + i);
            value |= (b & 0x7F) << (7 * i);
            if ((b & 0x80) == 0) return value;
        }
        return -1;
    }
}

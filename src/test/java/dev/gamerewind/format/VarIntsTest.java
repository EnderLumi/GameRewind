package dev.gamerewind.format;

import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;

import static org.junit.jupiter.api.Assertions.*;

class VarIntsTest {
    @Test
    void intRoundTripAtBoundaries() {
        int[] values = {0, 1, 127, 128, 16383, 16384, 2097151, 2097152, Integer.MAX_VALUE, -1, Integer.MIN_VALUE};
        ByteBuffer b = ByteBuffer.allocate(16);
        for (int v : values) {
            b.clear();
            VarInts.writeVarInt(b, v);
            assertEquals(VarInts.sizeOfVarInt(v), b.position(), "size of " + v);
            assertEquals(v, VarInts.peekVarInt(b, 0, b.position()), "peek " + v);
            b.flip();
            assertEquals(v, VarInts.readVarInt(b), "read " + v);
            assertFalse(b.hasRemaining());
        }
    }

    @Test
    void longRoundTripAtBoundaries() {
        long[] values = {0, 1, 127, 128, 1L << 35, (1L << 35) - 1, Long.MAX_VALUE, -1, Long.MIN_VALUE};
        ByteBuffer b = ByteBuffer.allocate(16);
        for (long v : values) {
            b.clear();
            VarInts.writeVarLong(b, v);
            assertEquals(VarInts.sizeOfVarLong(v), b.position(), "size of " + v);
            b.flip();
            assertEquals(v, VarInts.readVarLong(b), "read " + v);
        }
    }

    @Test
    void peekRejectsIncompleteInput() {
        ByteBuffer b = ByteBuffer.wrap(new byte[]{(byte) 0x80, (byte) 0x80});
        assertEquals(-1, VarInts.peekVarInt(b, 0, 2));
        assertEquals(-1, VarInts.peekVarInt(b, 0, 0));
    }
}

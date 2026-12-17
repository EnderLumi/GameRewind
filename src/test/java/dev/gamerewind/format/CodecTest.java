package dev.gamerewind.format;

import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class CodecTest {
    private static byte[] sample(int n, boolean compressible, long seed) {
        Random r = new Random(seed);
        byte[] a = new byte[n];
        if (compressible) {
            for (int i = 0; i < n; i++) a[i] = (byte) ((i % 64 < 48) ? 7 : r.nextInt(4));
        } else {
            r.nextBytes(a);
        }
        return a;
    }

    private static void roundTrip(Codec codec, byte[] input, boolean direct) throws Exception {
        ByteBuffer src = direct ? ByteBuffer.allocateDirect(input.length) : ByteBuffer.allocate(input.length);
        src.put(input).flip();
        ByteBuffer dst = ByteBuffer.allocateDirect(codec.maxCompressedLength(input.length));
        int n = codec.compress(src, dst);
        assertEquals(n, dst.position());
        dst.flip();
        ByteBuffer out = ByteBuffer.allocateDirect(input.length);
        codec.decompress(dst, out, input.length);
        out.flip();
        byte[] back = new byte[input.length];
        out.get(back);
        assertArrayEquals(input, back, codec.name() + " round trip of " + input.length + " bytes");
    }

    @Test
    void deflateRoundTrips() throws Exception {
        try (Codec c = new DeflateCodec(1)) {
            for (int n : new int[]{0, 1, 100, 70_000, 3_000_000}) {
                roundTrip(c, sample(n, true, n), true);
                roundTrip(c, sample(n, false, n + 1), false);
            }
        }
    }

    @Test
    void deflateCompressesPacketLikeData() throws Exception {
        try (Codec c = new DeflateCodec(1)) {
            byte[] in = sample(1_000_000, true, 3);
            ByteBuffer src = ByteBuffer.wrap(in);
            ByteBuffer dst = ByteBuffer.allocate(c.maxCompressedLength(in.length));
            int n = c.compress(src, dst);
            assertTrue(n < in.length / 3, "compressed to " + n);
        }
    }

    @Test
    void storeRoundTrips() throws Exception {
        try (Codec c = new StoreCodec()) {
            roundTrip(c, sample(5000, false, 9), true);
        }
    }

    @Test
    void corruptInputIsReported() {
        try (Codec c = new DeflateCodec(1)) {
            ByteBuffer garbage = ByteBuffer.wrap(sample(1000, false, 4));
            ByteBuffer out = ByteBuffer.allocate(5000);
            assertThrows(GrwFormatException.class, () -> c.decompress(garbage, out, 5000));
        }
    }
}

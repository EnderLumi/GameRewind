package dev.gamerewind.capture;

import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.util.Random;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.CRC32;

import static org.junit.jupiter.api.Assertions.*;

class SpscByteRingTest {
    private static byte[] bytes(int n, int seed) {
        byte[] a = new byte[n];
        new Random(seed).nextBytes(a);
        return a;
    }

    private static byte[] readPayload(SpscByteRing r) {
        byte[] out = new byte[r.length()];
        r.consumerBuffer().get(r.payloadIndex(), out);
        return out;
    }

    @Test
    void writesAndReadsInOrderAcrossManyWraps() {
        SpscByteRing r = new SpscByteRing("t", 4096);
        int written = 0;
        int read = 0;
        Random rnd = new Random(1);
        for (int round = 0; round < 20_000; round++) {
            int len = rnd.nextInt(300);
            if (r.tryWrite((byte) 0, (byte) 0, written, bytes(len, written), 0, len)) written++;
            if (rnd.nextInt(3) != 0) {
                while (r.peek()) {
                    assertEquals(read, r.value());
                    assertArrayEquals(bytes(r.length(), read), readPayload(r));
                    r.advance();
                    read++;
                }
            }
        }
        while (r.peek()) {
            assertEquals(read, r.value());
            r.advance();
            read++;
        }
        assertEquals(written, read);
        assertTrue(written > 15_000, "most writes should fit, got " + written);
    }

    @Test
    void dropsWhenFullAndRecovers() {
        SpscByteRing r = new SpscByteRing("t", 4096);
        int ok = 0;
        while (r.tryWrite((byte) 0, (byte) 0, ok, new byte[100], 0, 100)) ok++;
        assertTrue(ok > 30 && ok <= 4096 / 116);
        assertEquals(1, r.droppedRecords());
        assertTrue(r.peek());
        r.advance();
        assertTrue(r.tryWrite((byte) 0, (byte) 0, 99, new byte[100], 0, 100));
    }

    @Test
    void rejectsOversizedRecords() {
        SpscByteRing r = new SpscByteRing("t", 4096);
        assertFalse(r.tryWrite((byte) 0, (byte) 0, 0, new byte[r.maxPayload() + 1], 0, r.maxPayload() + 1));
        assertTrue(r.tryWrite((byte) 0, (byte) 0, 0, new byte[r.maxPayload()], 0, r.maxPayload()));
        assertEquals(1, r.droppedRecords());
    }

    @Test
    void claimCommitWithProducerView() {
        SpscByteRing r = new SpscByteRing("t", 8192);
        ByteBuffer src = ByteBuffer.allocateDirect(64);
        for (int i = 0; i < 64; i++) src.put((byte) i);
        int idx = r.claim(64, (byte) 3, (byte) 1, 42);
        assertTrue(idx >= 0);
        ByteBuffer view = r.producerBuffer();
        view.limit(idx + 64).position(idx);
        view.put(src.flip());
        view.clear();
        assertFalse(r.peek(), "not visible before commit");
        r.commit();
        assertTrue(r.peek());
        assertEquals(3, r.type());
        assertEquals((byte) 1, r.flags());
        assertEquals(42, r.value());
        assertEquals(63, r.consumerBuffer().get(r.payloadIndex() + 63));
    }

    @Test
    void concurrentProducerConsumerKeepsEveryByte() throws Exception {
        SpscByteRing r = new SpscByteRing("t", 64 * 1024);
        int count = 400_000;
        long[] producerCrc = new long[1];
        AtomicReference<Throwable> err = new AtomicReference<>();
        int[] lengths = new int[count];
        Random rnd = new Random(7);
        for (int k = 0; k < count; k++) lengths[k] = rnd.nextInt(2000);
        Thread producer = new Thread(() -> {
            CRC32 crc = new CRC32();
            byte[] buf = new byte[2000];
            for (int i = 0; i < count; i++) {
                int len = lengths[i];
                for (int k = 0; k < len; k++) buf[k] = (byte) (i + k);
                while (!r.tryWrite((byte) 0, (byte) 0, i, buf, 0, len)) Thread.onSpinWait();
                crc.update(buf, 0, len);
            }
            producerCrc[0] = crc.getValue();
        });
        CRC32 consumerCrc = new CRC32();
        Thread consumer = new Thread(() -> {
            try {
                int expected = 0;
                byte[] tmp = new byte[2000];
                while (expected < count) {
                    if (!r.peek()) {
                        Thread.onSpinWait();
                        continue;
                    }
                    if (r.value() != expected) throw new AssertionError("got " + r.value() + " expected " + expected);
                    int len = r.length();
                    r.consumerBuffer().get(r.payloadIndex(), tmp, 0, len);
                    for (int k = 0; k < len; k++) {
                        if (tmp[k] != (byte) (expected + k)) throw new AssertionError("corrupt byte in " + expected);
                    }
                    consumerCrc.update(tmp, 0, len);
                    r.advance();
                    expected++;
                }
            } catch (Throwable t) {
                err.set(t);
            }
        });
        producer.start();
        consumer.start();
        producer.join(60_000);
        consumer.join(60_000);
        if (err.get() != null) throw new AssertionError(err.get());
        assertEquals(producerCrc[0], consumerCrc.getValue());
    }
}

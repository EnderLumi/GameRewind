package dev.gamerewind.record;

import dev.gamerewind.capture.SpscByteRing;
import dev.gamerewind.format.DeflateCodec;
import dev.gamerewind.format.GrwFormat;
import dev.gamerewind.format.GrwReader;
import dev.gamerewind.format.RecordCursor;
import dev.gamerewind.format.RecordType;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class RecorderTest {
    /** Short segments, small lag, no keyframes (the packets in these tests are not real Minecraft packets). */
    private static RecorderSettings fast() {
        return new RecorderSettings(200_000, 1 << 20, 2_000_000, 200_000, 4096, 0);
    }

    @Test
    void mergesBothRingsInOrder() throws Exception {
        SpscByteRing net = new SpscByteRing("net", 1 << 20);
        SpscByteRing main = new SpscByteRing("main", 1 << 20);
        List<SealedSegment> sealed = Collections.synchronizedList(new ArrayList<>());
        Recorder rec = new Recorder(net, main, new DeflateCodec(1), fast(), System.nanoTime(), sealed::add);
        rec.start();

        int packets = 20_000;
        // "Netty thread": numbered packets
        Thread netty = new Thread(() -> {
            byte[] p = new byte[64];
            for (int i = 0; i < packets; i++) {
                ByteBuffer.wrap(p).putInt(0, i);
                while (!net.tryWrite(RecordType.MC_PACKET, (byte) 0, System.nanoTime(), p, 0, 64)) Thread.onSpinWait();
                if (i % 2000 == 0) LockSupport.parkNanos(200_000);
            }
        });
        // "Client thread": numbered camera records
        Thread client = new Thread(() -> {
            byte[] cam = new byte[33];
            for (int i = 0; i < 300; i++) {
                ByteBuffer.wrap(cam).putInt(0, i);
                while (!main.tryWrite(RecordType.SELF_CAMERA, (byte) 0, System.nanoTime(), cam, 0, cam.length)) {
                    Thread.onSpinWait();
                }
                LockSupport.parkNanos(50_000);
            }
        });
        netty.start();
        client.start();
        netty.join();
        client.join();
        rec.stopAndFlush();

        List<long[]> stream = decodeAll(sealed); // {type, time, number}
        assertTrue(sealed.getFirst().hasFlag(GrwFormat.FLAG_KEYFRAME), "first segment of a session is a keyframe");
        long lastTime = Long.MIN_VALUE;
        int nextPacket = 0;
        int nextCam = 0;
        for (long[] r : stream) {
            assertTrue(r[1] >= lastTime, "time must not go backwards");
            lastTime = r[1];
            if (r[0] == RecordType.MC_PACKET) assertEquals(nextPacket++, r[2], "packet order");
            if (r[0] == RecordType.SELF_CAMERA) assertEquals(nextCam++, r[2], "camera order");
        }
        assertEquals(packets, nextPacket);
        assertEquals(300, nextCam);
        // (droppedRecords is not checked: this test's producer retries when the ring is full, and every failed
        // try is counted; the real network thread never retries.)
        assertTrue(rec.metrics().compressedBytes > 0);
        assertEquals(0, rec.metrics().keyframes);
    }

    private static List<long[]> decodeAll(List<SealedSegment> sealed) throws Exception {
        List<long[]> stream = new ArrayList<>();
        ByteBuffer out = ByteBuffer.allocateDirect(16 << 20);
        RecordCursor c = new RecordCursor();
        try (DeflateCodec codec = new DeflateCodec(1)) {
            for (SealedSegment s : sealed) {
                out.clear();
                codec.decompress(s.data(), out, s.uncompressedLen);
                out.flip();
                c.reset(out, s.startUs);
                boolean first = true;
                while (c.next()) {
                    long num = c.length() >= 4 ? c.buffer().getInt(c.payloadIndex()) : -1;
                    long firstByte = c.length() > 0 ? c.buffer().get(c.payloadIndex()) & 0xFF : -1;
                    long keyframeSegment = s.hasFlag(GrwFormat.FLAG_KEYFRAME) ? 1 : 0;
                    stream.add(new long[]{c.type(), c.timeUs(), num, firstByte, first ? 1 : 0, keyframeSegment});
                    first = false;
                }
            }
        }
        return stream;
    }

    // ------------------------------------------------------------------ keyframes

    private static byte[] joinGame(int dimension) {
        ByteBuffer b = ByteBuffer.allocate(64);
        b.put((byte) 0x01).putInt(42).put((byte) 0).put((byte) dimension).put((byte) 2).put((byte) 20);
        b.put((byte) 7).put("default".getBytes(StandardCharsets.UTF_8)).put((byte) 0);
        return java.util.Arrays.copyOf(b.array(), b.position());
    }

    private static byte[] respawn(int dimension) {
        ByteBuffer b = ByteBuffer.allocate(64);
        b.put((byte) 0x07).putInt(dimension).put((byte) 2).put((byte) 0);
        b.put((byte) 7).put("default".getBytes(StandardCharsets.UTF_8));
        return java.util.Arrays.copyOf(b.array(), b.position());
    }

    /** Full chunk 0,0 with one section, overworld layout (blocks, block light, sky light, biomes). */
    private static byte[] chunk() {
        int len = 8192 + 2048 + 2048 + 256;
        ByteBuffer b = ByteBuffer.allocate(16 + len);
        b.put((byte) 0x21).putInt(0).putInt(0).put((byte) 1).putShort((short) 1);
        b.put((byte) (0x80 | (len & 0x7F))).put((byte) (len >> 7)); // VarInt 12544
        b.put(new byte[len]);
        return java.util.Arrays.copyOf(b.array(), b.position());
    }

    private static byte[] timeUpdate(long age) {
        return ByteBuffer.allocate(17).put((byte) 0x03).putLong(age).putLong(1000).array();
    }

    @Test
    void writesKeyframesAtTheIntervalAndAfterAWorldChange() throws Exception {
        SpscByteRing net = new SpscByteRing("net", 1 << 20);
        SpscByteRing main = new SpscByteRing("main", 1 << 16);
        List<SealedSegment> sealed = Collections.synchronizedList(new ArrayList<>());
        long start = System.nanoTime() - 3_600_000_000_000L; // all records lie in the past: no ordering wait
        RecorderSettings s = new RecorderSettings(10_000_000, 1 << 20, 1_000_000, 200_000, 4096, 1_000_000);
        Recorder rec = new Recorder(net, main, new DeflateCodec(1), s, start, sealed::add);
        rec.start();
        java.util.function.BiConsumer<Long, byte[]> at = (ms, p) -> {
            assertTrue(net.tryWrite(RecordType.MC_PACKET, (byte) 0, start + ms * 1_000_000L, p, 0, p.length));
        };
        at.accept(0L, joinGame(0));
        at.accept(100L, chunk());
        for (long ms = 200; ms <= 3500; ms += 100) at.accept(ms, timeUpdate(ms));
        at.accept(3600L, respawn(-1)); // new world: chunks gone, next keyframe 2 s later
        for (long ms = 3700; ms <= 7000; ms += 100) at.accept(ms, timeUpdate(ms));
        LockSupport.parkNanos(100_000_000L);
        rec.stopAndFlush();

        List<long[]> stream = decodeAll(sealed);
        List<Long> keyframeTimes = new ArrayList<>();
        for (int i = 0; i < stream.size(); i++) {
            long[] r = stream.get(i);
            if (r[0] != RecordType.KEYFRAME_BEGIN) continue;
            keyframeTimes.add(r[1] / 1000);
            assertEquals(1, r[4], "a keyframe starts its segment");
            assertEquals(1, r[5], "the segment is flagged as keyframe");
            assertEquals(0x01, stream.get(i + 1)[3], "first packet of a keyframe is Join Game");
            boolean hasChunks = false;
            int j = i + 1;
            for (; stream.get(j)[0] != RecordType.KEYFRAME_END; j++) {
                if (stream.get(j)[3] == 0x26) hasChunks = true;
                assertEquals(r[1], stream.get(j)[1], "all keyframe records share its time");
            }
            assertEquals(r[1] / 1000 < 3600, hasChunks, "chunks only before the respawn, at " + r[1] / 1000);
            assertEquals(0x03, stream.get(j + 1)[3], "the stream continues after the keyframe");
        }
        assertEquals(List.of(1000L, 2000L, 3000L, 5600L, 6600L), keyframeTimes);
        assertEquals(5, rec.metrics().keyframes);
        assertEquals(0, rec.metrics().stateParseErrors);
    }

    @Test
    void diskSpoolWritesAReadableRecording() throws Exception {
        SpscByteRing net = new SpscByteRing("net", 1 << 16);
        SpscByteRing main = new SpscByteRing("main", 1 << 16);
        Path dir = Files.createTempDirectory("spool");
        Path target = dir.resolve("game.grw");
        SegmentRing ring = new SegmentRing(64 << 20, 30_000_000);
        try (IoWorker io = new IoWorker("test-io")) {
            DiskSpool spool = new DiskSpool(io);
            Recorder rec = new Recorder(net, main, new DeflateCodec(1), fast(), System.nanoTime(), s -> {
                ring.add(s);
                spool.onSegment(s);
            });
            rec.start();
            for (int i = 0; i < 2000; i++) {
                net.tryWrite(RecordType.MC_PACKET, (byte) 0, System.nanoTime(), new byte[]{1, 2, 3, (byte) i}, 0, 4);
                if (i == 1000) {
                    rec.submit(() -> {
                        rec.sealNow();
                        spool.start(target, 99, ring.fromLastKeyframe());
                    });
                }
                LockSupport.parkNanos(100_000);
            }
            AtomicReference<DiskSpool.Result> result = new AtomicReference<>();
            CountDownLatch done = new CountDownLatch(1);
            rec.submit(() -> {
                rec.sealNow();
                spool.finish(target, stats -> "{\"test\":1}".getBytes(StandardCharsets.UTF_8), r -> {
                    result.set(r);
                    done.countDown();
                });
            });
            assertTrue(done.await(10, TimeUnit.SECONDS));
            rec.stopAndFlush();
            assertTrue(result.get().ok(), "result " + result.get());
            try (GrwReader r = GrwReader.open(target)) {
                assertEquals("{\"test\":1}", r.metadataJson());
                assertTrue(r.segments().getFirst().hasKeyframe(), "recording starts at a keyframe");
                assertEquals(result.get().segments(), r.segments().size());
                for (int i = 0; i < r.segments().size(); i++) r.readPayload(i);
            }
            assertFalse(Files.exists(DiskSpool.partOf(target)));
        }
    }

    private static final class LockSupport {
        static void parkNanos(long n) {
            java.util.concurrent.locks.LockSupport.parkNanos(n);
        }
    }
}

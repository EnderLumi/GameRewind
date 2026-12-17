package dev.gamerewind.record;

import dev.gamerewind.core.Json;
import dev.gamerewind.format.DeflateCodec;
import dev.gamerewind.format.GrwReader;
import dev.gamerewind.format.RecordCursor;
import dev.gamerewind.format.RecordType;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;

import static org.junit.jupiter.api.Assertions.*;

class RecordingSessionTest {
    private static RecordingSession.Settings settings() {
        return new RecordingSession.Settings(1 << 20, 1 << 18, 64L << 20, 30_000_000L,
            new RecorderSettings(100_000, 1 << 20, 1_000_000, 200_000, 4096, 0));
    }

    private static void packet(RecordingSession s, int n) {
        byte[] p = {0x0F, 0, 0, (byte) (n >> 8), (byte) n};
        s.networkRing().tryWrite(RecordType.MC_PACKET, (byte) 0, System.nanoTime(), p, 0, p.length);
    }

    private static int countPackets(Path file) throws Exception {
        int n = 0;
        try (GrwReader r = GrwReader.open(file)) {
            RecordCursor c = new RecordCursor();
            for (int i = 0; i < r.segments().size(); i++) {
                c.reset(r.readPayload(i), r.segments().get(i).startUs());
                while (c.next()) if (c.type() == RecordType.MC_PACKET) n++;
            }
        }
        return n;
    }

    @Test
    void manualRecordingContainsLeadInAndEverythingUntilStop() throws Exception {
        Path dir = Files.createTempDirectory("session");
        Path target = dir.resolve("manual.grw");
        try (IoWorker io = new IoWorker("t-io")) {
            RecordingSession s = new RecordingSession(settings(), new DeflateCodec(1), io);
            for (int i = 0; i < 300; i++) {
                packet(s, i);
                LockSupport.parkNanos(200_000);
            }
            assertTrue(s.startRecording(target));
            assertFalse(s.startRecording(target), "only one recording at a time");
            for (int i = 300; i < 600; i++) {
                packet(s, i);
                LockSupport.parkNanos(200_000);
            }
            AtomicReference<DiskSpool.Result> res = new AtomicReference<>();
            CountDownLatch done = new CountDownLatch(1);
            assertTrue(s.stopRecording(stats -> Json.obj().put("durationMs", stats.durationMs())
                .put("segments", stats.segments()).toBytes(), r -> {
                    res.set(r);
                    done.countDown();
                }));
            assertTrue(done.await(10, TimeUnit.SECONDS));
            assertTrue(res.get().ok());
            // whole session so far, because the session start is the only keyframe (no snapshots before M3)
            assertEquals(600, countPackets(target));
            try (GrwReader r = GrwReader.open(target)) {
                assertTrue(r.metadataJson().contains("\"segments\":" + r.segments().size()));
            }
            s.close(stats -> new byte[0], r -> { });
            LockSupport.parkNanos(300_000_000L);
            assertFalse(s.recorder().isRunning());
        }
    }

    @Test
    void disconnectWhileRecordingFinishesTheFile() throws Exception {
        Path dir = Files.createTempDirectory("session");
        Path target = dir.resolve("disconnect.grw");
        try (IoWorker io = new IoWorker("t-io")) {
            RecordingSession s = new RecordingSession(settings(), new DeflateCodec(1), io);
            s.startRecording(target);
            for (int i = 0; i < 100; i++) packet(s, i);
            AtomicReference<DiskSpool.Result> res = new AtomicReference<>();
            CountDownLatch done = new CountDownLatch(1);
            s.close(stats -> Json.obj().put("reason", "disconnect").put("list", List.of(1, "a\"b")).toBytes(), r -> {
                res.set(r);
                done.countDown();
            });
            assertTrue(done.await(10, TimeUnit.SECONDS));
            assertTrue(res.get().ok());
            assertEquals(100, countPackets(target), "packets right before the disconnect are kept");
            try (GrwReader r = GrwReader.open(target)) {
                assertEquals("{\"reason\":\"disconnect\",\"list\":[1,\"a\\\"b\"]}", r.metadataJson());
            }
        }
    }

    @Test
    void clipStartsAtRequestedTimeAndContainsTheStartState() throws Exception {
        Path target = Files.createTempDirectory("clip").resolve("clip.grw");
        try (IoWorker io = new IoWorker("t-io")) {
            RecordingSession s = new RecordingSession(settings(), new DeflateCodec(3), io);
            for (int i = 0; i < 400; i++) {
                packet(s, i);
                LockSupport.parkNanos(1_000_000);
            }
            LockSupport.parkNanos(20_000_000);
            AtomicReference<RecordingSession.ClipResult> res = new AtomicReference<>();
            CountDownLatch done = new CountDownLatch(1);
            s.saveClip(150_000L, target, viewStart -> Json.obj().put("viewStartUs", viewStart).toBytes(), r -> {
                res.set(r);
                done.countDown();
            }, io);
            assertTrue(done.await(10, TimeUnit.SECONDS));
            assertTrue(res.get().ok(), String.valueOf(res.get()));
            // without snapshots (M3) the only keyframe is the session start: the clip keeps the whole session
            // as lead-in and the viewer starts at the requested point
            assertEquals(400, countPackets(target));
            assertTrue(res.get().viewStartUs() > 0);
            try (GrwReader r = GrwReader.open(target)) {
                assertTrue(r.segments().getFirst().hasKeyframe());
                assertTrue(r.metadataJson().contains("\"viewStartUs\":" + res.get().viewStartUs()));
            }
            s.close(stats -> new byte[0], r -> { });
        }
    }

    @Test
    void jsonEscapes() {
        String j = Json.obj().put("s", "ä\n\u0001").put("n", 1.5).put("b", true).put("x", null).toString();
        assertEquals("{\"s\":\"ä\\n\\u0001\",\"n\":1.5,\"b\":true,\"x\":null}", j);
        ByteBuffer.wrap(Json.obj().toBytes());
    }
}

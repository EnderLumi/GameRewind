package dev.gamerewind.keyframe;

import dev.gamerewind.format.DeflateCodec;
import dev.gamerewind.format.GrwReader;
import dev.gamerewind.format.RecordCursor;
import dev.gamerewind.format.RecordType;
import dev.gamerewind.record.IoWorker;
import dev.gamerewind.record.RecorderSettings;
import dev.gamerewind.record.RecordingSession;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;

import static org.junit.jupiter.api.Assertions.*;

/** M3 acceptance in small: a clip taken in the middle of a session starts at a keyframe close before it. */
class ClipKeyframeTest {
    @Test
    void clipMidSessionStartsAtARecentKeyframe() throws Exception {
        Path target = Files.createTempDirectory("clip").resolve("clip.grw");
        RecordingSession.Settings settings = new RecordingSession.Settings(4 << 20, 1 << 18, 64L << 20, 10_000_000L,
            new RecorderSettings(1_000_000, 1 << 20, 1_000_000, 200_000, 1 << 20, 5_000_000));
        try (IoWorker io = new IoWorker("t-io")) {
            RecordingSession s = new RecordingSession(settings, new DeflateCodec(1), io);
            // 40 s of game that already happened (timestamps before the session clock's zero are fine)
            long zero = System.nanoTime();
            long t = zero - 40_000_000_000L;
            write(s, t, Pk.joinGame(3, 0));
            write(s, t + 1_000_000, Pk.chunk(0, 0, 1, (byte) 9));
            for (long ms = 100; ms < 40_000; ms += 100) write(s, t + ms * 1_000_000L, Pk.timeUpdate(ms / 50, ms / 50));
            LockSupport.parkNanos(300_000_000L);

            AtomicReference<RecordingSession.ClipResult> res = new AtomicReference<>();
            CountDownLatch done = new CountDownLatch(1);
            s.saveClip(10_000_000L, target, view -> "{}".getBytes(), r -> {
                res.set(r);
                done.countDown();
            }, io);
            assertTrue(done.await(10, TimeUnit.SECONDS));
            assertTrue(res.get().ok(), String.valueOf(res.get()));
            assertFalse(res.get().shortened());
            s.close(st -> new byte[0], r -> { });

            try (GrwReader r = GrwReader.open(target)) {
                long first = r.segments().getFirst().startUs();
                assertTrue(r.segments().getFirst().hasKeyframe());
                long view = res.get().viewStartUs();
                assertTrue(first <= view && view - first <= 5_000_000, "lead-in at most one keyframe interval: "
                    + (view - first) / 1000 + " ms");
                RecordCursor c = new RecordCursor();
                c.reset(r.readPayload(0), first);
                assertTrue(c.next());
                assertEquals(RecordType.KEYFRAME_BEGIN, c.type());
                boolean join = false, chunk = false;
                while (c.next() && c.type() != RecordType.KEYFRAME_END) {
                    int id = c.buffer().get(c.payloadIndex()) & 0xFF;
                    join |= id == 0x01;
                    chunk |= id == 0x26;
                }
                assertTrue(join && chunk, "the keyframe rebuilds world and chunks");
            }
            assertTrue(Files.size(target) < 20_000, "small clip, not the whole session: " + Files.size(target));
        }
    }

    private static void write(RecordingSession s, long nanos, byte[] p) {
        while (!s.networkRing().tryWrite(RecordType.MC_PACKET, (byte) 0, nanos, p, 0, p.length)) Thread.onSpinWait();
    }
}

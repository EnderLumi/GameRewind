package dev.gamerewind.record;

import dev.gamerewind.format.DeflateCodec;
import dev.gamerewind.format.GrwReader;
import dev.gamerewind.format.MarkerKind;
import dev.gamerewind.format.RecordCursor;
import dev.gamerewind.format.RecordType;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;

import static org.junit.jupiter.api.Assertions.*;

/** M6: one game ends and the next starts right away (stop + start in the same tick); markers end up in the file. */
class GameRecordingTest {
    private static RecordingSession.Settings settings() {
        return new RecordingSession.Settings(1 << 20, 1 << 18, 64L << 20, 30_000_000L,
            new RecorderSettings(100_000, 1 << 20, 1_000_000, 200_000, 4096, 0));
    }

    private static void packets(RecordingSession s, int from, int to) {
        for (int n = from; n < to; n++) {
            byte[] p = {0x0F, 0, 0, (byte) (n >> 8), (byte) n};
            s.networkRing().tryWrite(RecordType.MC_PACKET, (byte) 0, System.nanoTime(), p, 0, p.length);
            LockSupport.parkNanos(200_000);
        }
    }

    private static void marker(RecordingSession s, byte kind, String label) {
        byte[] t = label.getBytes(StandardCharsets.UTF_8);
        byte[] p = new byte[1 + t.length];
        p[0] = kind;
        System.arraycopy(t, 0, p, 1, t.length);
        s.mainRing().tryWrite(RecordType.MARKER, (byte) 0, System.nanoTime(), p, 0, p.length);
    }

    private static List<String> markers(Path file) throws Exception {
        List<String> out = new ArrayList<>();
        try (GrwReader r = GrwReader.open(file)) {
            RecordCursor c = new RecordCursor();
            for (int i = 0; i < r.segments().size(); i++) {
                c.reset(r.readPayload(i), r.segments().get(i).startUs());
                while (c.next()) {
                    if (c.type() != RecordType.MARKER) continue;
                    byte[] b = c.copyBytes();
                    out.add(MarkerKind.name(b[0]) + " " + new String(b, 1, b.length - 1, StandardCharsets.UTF_8));
                }
            }
        }
        return out;
    }

    private static int packetsAfter(Path file, long startUs) throws Exception {
        int n = 0;
        try (GrwReader r = GrwReader.open(file)) {
            RecordCursor c = new RecordCursor();
            for (int i = 0; i < r.segments().size(); i++) {
                c.reset(r.readPayload(i), r.segments().get(i).startUs());
                while (c.next()) if (c.type() == RecordType.MC_PACKET && c.timeUs() > startUs) n++;
            }
        }
        return n;
    }

    @Test
    void backToBackGamesGiveTwoCompleteFilesWithTheirMarkers() throws Exception {
        Path dir = Files.createTempDirectory("games");
        Path first = dir.resolve("first.grw"), second = dir.resolve("second.grw");
        CountDownLatch done = new CountDownLatch(2);
        List<Boolean> ok = new java.util.concurrent.CopyOnWriteArrayList<>();
        try (IoWorker io = new IoWorker("t-io")) {
            RecordingSession s = new RecordingSession(settings(), new DeflateCodec(1), io);
            packets(s, 0, 50);
            assertTrue(s.startRecording(first));
            marker(s, MarkerKind.GAME_START, "Match started!");
            packets(s, 50, 150);
            marker(s, MarkerKind.KILL, "PlayerA was killed by EnderLumi!");
            packets(s, 150, 200);
            // the next game starts in the same tick the last one ended; the start of the first game is taken now
            // (0.6.0 read it when the metadata was written – then it was already the second game's start)
            long firstStart = s.recordingStartUs();
            assertTrue(s.stopRecording(stats -> new byte[0], r -> { ok.add(r.ok()); done.countDown(); }));
            assertTrue(s.startRecording(second));
            long secondStart = s.recordingStartUs();
            assertTrue(secondStart > firstStart);
            marker(s, MarkerKind.DEATH, "EnderLumi fell into the void!");
            packets(s, 200, 300);
            assertTrue(s.stopRecording(stats -> new byte[0], r -> { ok.add(r.ok()); done.countDown(); }));
            assertTrue(done.await(10, TimeUnit.SECONDS));
            assertEquals(List.of(true, true), ok);
            // records written in the very tick of the switch may still land at the end of the first file (the
            // recorder drains the rings before it runs the stop); the second file has them in any case
            List<String> m1 = markers(first);
            assertEquals(List.of("GAME_START Match started!", "KILL PlayerA was killed by EnderLumi!"), m1.subList(0, 2));
            assertTrue(markers(second).contains("DEATH EnderLumi fell into the void!"));
            assertTrue(packetsAfter(first, firstStart) >= 100, "the first game is there to watch");
            assertTrue(packetsAfter(second, secondStart) >= 90, "the second game is there to watch");
            s.close(stats -> new byte[0], r -> { });
        }
    }

    @Test
    void aMatchThatNeverBeganLeavesNoFileAndTheNextOneRecords() throws Exception {
        Path dir = Files.createTempDirectory("games");
        Path dodged = dir.resolve("dodged.grw"), next = dir.resolve("next.grw");
        CountDownLatch done = new CountDownLatch(1);
        try (IoWorker io = new IoWorker("t-io")) {
            RecordingSession s = new RecordingSession(settings(), new DeflateCodec(1), io);
            packets(s, 0, 50);
            assertTrue(s.startRecording(dodged));
            packets(s, 50, 80);
            assertTrue(s.cancelRecording());
            assertFalse(s.isRecording());
            assertTrue(s.startRecording(next)); // "Play again" right after
            marker(s, MarkerKind.GAME_START, "Match started!");
            packets(s, 80, 180);
            boolean[] ok = new boolean[1];
            assertTrue(s.stopRecording(stats -> new byte[0], r -> { ok[0] = r.ok(); done.countDown(); }));
            assertTrue(done.await(10, TimeUnit.SECONDS));
            assertTrue(ok[0]);
            assertFalse(Files.exists(dodged));
            assertFalse(Files.exists(DiskSpool.partOf(dodged)), "the half-written file is deleted");
            assertTrue(markers(next).contains("GAME_START Match started!"));
            try (var files = Files.list(dir)) {
                assertEquals(List.of("next.grw"), files.map(f -> f.getFileName().toString()).toList());
            }
            s.close(stats -> new byte[0], r -> { });
        }
    }
}

package dev.gamerewind.keyframe;

import dev.gamerewind.capture.SpscByteRing;
import dev.gamerewind.format.DeflateCodec;
import dev.gamerewind.format.RecordType;
import dev.gamerewind.record.Recorder;
import dev.gamerewind.record.RecorderSettings;
import dev.gamerewind.record.SealedSegment;
import dev.gamerewind.record.SegmentFiles;
import dev.gamerewind.replay.PlaybackCursor;
import dev.gamerewind.replay.ReplayStream;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/**
 * End to end: a recording made by the real recorder (with keyframes every 3 s) is played back through the
 * same {@link PlaybackCursor} the viewer uses. Playing from the start must hand out exactly the recorded
 * packets; jumping anywhere via a keyframe must lead to exactly the same state as playing up to there.
 */
class KeyframeSeekTest {
    record Rec(long timeMs, byte[] packet) {}

    private static List<Rec> scenario() {
        List<Rec> r = new ArrayList<>();
        Random rnd = new Random(42);
        r.add(new Rec(0, Pk.joinGame(10, 0)));
        r.add(new Rec(1, Pk.tabAdd(1, 1, "Me")));
        r.add(new Rec(2, Pk.tabAdd(2, 2, "Other")));
        r.add(new Rec(3, Pk.chunk(0, 0, 0b11, (byte) 1)));
        r.add(new Rec(4, Pk.bulk(1, 0, 2, 0)));
        r.add(new Rec(5, Pk.spawnPlayer(10, 1, 1, 0, 64 * 32, 0)));
        r.add(new Rec(6, Pk.spawnPlayer(11, 2, 2, 64, 64 * 32, 64)));
        r.add(new Rec(7, Pk.objective("kills", 0, "Kills")));
        r.add(new Rec(8, Pk.display(1, "kills")));
        r.add(new Rec(9, Pk.teamCreate("red", "§c", "Me")));
        int mob = 100;
        for (long ms = 50; ms <= 20_000; ms += 50) {
            r.add(new Rec(ms, Pk.relMove(10, rnd.nextInt(9) - 4, 0, rnd.nextInt(9) - 4)));
            if (ms % 250 == 0) r.add(new Rec(ms, Pk.look(11, rnd.nextInt(256), rnd.nextInt(64))));
            if (ms % 500 == 0) r.add(new Rec(ms, Pk.blockChange(rnd.nextInt(16), 20, rnd.nextInt(16), rnd.nextInt(64))));
            if (ms % 700 == 0) r.add(new Rec(ms, Pk.score("Me", "kills", (int) (ms / 700))));
            if (ms % 1000 == 0) r.add(new Rec(ms, Pk.timeUpdate(ms / 50, 6000 + ms / 50)));
            if (ms % 1300 == 0) r.add(new Rec(ms, Pk.spawnMob(mob++, 54, rnd.nextInt(512), 2048, rnd.nextInt(512),
                Pk.meta(Pk.metaByte(0, 0)))));
            if (ms % 1900 == 0 && mob > 101) r.add(new Rec(ms, Pk.destroy(mob - 2)));
            if (ms % 2100 == 0) r.add(new Rec(ms, Pk.equipment(11, 0, 256 + (int) (ms % 20))));
            if (ms % 3300 == 0) r.add(new Rec(ms, Pk.effect(10, 1, 0, 400)));
            if (ms == 9_000) {
                r.add(new Rec(ms, Pk.respawn(-1))); // other dimension: new world
                r.add(new Rec(ms, Pk.chunk(4, 4, 1, (byte) 2)));
                r.add(new Rec(ms, Pk.spawnPlayer(10, 1, 1, 0, 64 * 32, 0)));
            }
            if (ms == 15_000) r.add(new Rec(ms, Pk.tabRemove(2, 2)));
        }
        return r;
    }

    @Test
    void playbackAndJumpsRebuildExactlyTheRecordedState() throws Exception {
        List<Rec> scenario = scenario();
        SpscByteRing net = new SpscByteRing("net", 4 << 20);
        SpscByteRing main = new SpscByteRing("main", 1 << 16);
        List<SealedSegment> sealed = Collections.synchronizedList(new ArrayList<>());
        long start = System.nanoTime() - 3_600_000_000_000L; // everything lies in the past: no ordering wait
        RecorderSettings settings = new RecorderSettings(2_000_000, 1 << 20, 1_000_000, 200_000, 1 << 20, 3_000_000);
        Recorder rec = new Recorder(net, main, new DeflateCodec(1), settings, start, sealed::add);
        rec.start();
        for (Rec r : scenario) {
            while (!net.tryWrite(RecordType.MC_PACKET, (byte) 0, start + r.timeMs * 1_000_000L, r.packet, 0,
                r.packet.length)) {
                Thread.onSpinWait();
            }
        }
        java.util.concurrent.locks.LockSupport.parkNanos(200_000_000L);
        rec.stopAndFlush();
        assertTrue(rec.metrics().keyframes >= 5, "keyframes written: " + rec.metrics().keyframes);
        assertEquals(0, rec.metrics().stateParseErrors);

        Path file = Files.createTempDirectory("seek").resolve("r.grw");
        SegmentFiles.writeFile(file, sealed, 0, "{}".getBytes());

        try (ReplayStream stream = ReplayStream.open(file)) {
            PlaybackCursor cursor = new PlaybackCursor(stream);
            // 1. normal playback from the start: exactly the recorded packets, keyframes skipped
            List<byte[]> played = new ArrayList<>();
            cursor.applyUntil(Long.MAX_VALUE, (b, i, n) -> {
                byte[] p = new byte[n];
                b.get(i, p);
                played.add(p);
            });
            assertEquals(scenario.size(), played.size());
            for (int i = 0; i < played.size(); i++) {
                assertArrayEquals(scenario.get(i).packet, played.get(i), "packet " + i);
            }

            // 2. jumps (backwards and forwards) via keyframes, then continue playing
            long[] targets = {19_500, 2_000, 9_000, 9_001, 14_999, 3_100, 6_000, 17_250, 500};
            for (long targetMs : targets) {
                long target = targetMs * 1000;
                int segment = Math.max(0, stream.keyframeSegmentAtOrBefore(target));
                cursor.restartAt(segment);
                WorldState viewer = new WorldState();
                cursor.applyUntil(target, (b, i, n) -> viewer.accept(RecordType.MC_PACKET, stream.timeUs(), b, i, n));
                assertSameState(truth(scenario, target), viewer, target, "jump to " + targetMs + " ms");

                long later = target + 1_700_000; // keep playing a bit: following keyframes must be skipped
                cursor.applyUntil(later, (b, i, n) -> viewer.accept(RecordType.MC_PACKET, stream.timeUs(), b, i, n));
                assertSameState(truth(scenario, later), viewer, later, "after playing on from " + targetMs + " ms");
            }
        }
    }

    private static WorldState truth(List<Rec> scenario, long untilUs) {
        WorldState s = new WorldState();
        for (Rec r : scenario) {
            if (r.timeMs * 1000 > untilUs) break;
            s.accept(RecordType.MC_PACKET, r.timeMs * 1000, ByteBuffer.wrap(r.packet), 0, r.packet.length);
        }
        return s;
    }

    private static void assertSameState(WorldState expected, WorldState actual, long atUs, String what) {
        List<byte[]> a = new ArrayList<>();
        List<byte[]> b = new ArrayList<>();
        expected.writeKeyframe(atUs, (t, d, o, l) -> a.add(Arrays.copyOfRange(d, o, o + l)));
        actual.writeKeyframe(atUs, (t, d, o, l) -> b.add(Arrays.copyOfRange(d, o, o + l)));
        assertEquals(a.size(), b.size(), what + ": number of keyframe records");
        for (int i = 0; i < a.size(); i++) assertArrayEquals(a.get(i), b.get(i), what + ": record " + i);
        assertEquals(0, actual.parseErrors(), what);
    }
}

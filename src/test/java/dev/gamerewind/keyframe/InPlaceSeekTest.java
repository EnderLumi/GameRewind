package dev.gamerewind.keyframe;

import dev.gamerewind.capture.SpscByteRing;
import dev.gamerewind.format.DeflateCodec;
import dev.gamerewind.format.RecordType;
import dev.gamerewind.record.Recorder;
import dev.gamerewind.record.RecorderSettings;
import dev.gamerewind.record.SealedSegment;
import dev.gamerewind.record.SegmentFiles;
import dev.gamerewind.replay.ChunkHistory;
import dev.gamerewind.replay.PlaybackCursor;
import dev.gamerewind.replay.ReplayStream;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Jumping back without unloading the world (ReplayPlayer's "in place" path), end to end on a real recording:
 * the world is kept, only chunks that changed since the keyframe are replaced, chunks the keyframe does not
 * have are unloaded. After every jump the chunks must be exactly those of a world built from scratch up to the
 * target – and most chunks must have been kept on short jumps back.
 */
class InPlaceSeekTest {
    record Rec(long timeMs, byte[] packet) {}

    private static byte[] grid(int from, int to, byte fill) {
        int n = (to - from + 1) * (to - from + 1);
        int len = Proto.chunkDataLength(1, true, true);
        Wr w = Pk.w(0x26).bool(true).varInt(n);
        for (int x = from; x <= to; x++) for (int z = from; z <= to; z++) w.i32(x).i32(z).i16(1);
        byte[] data = new byte[len];
        for (int i = 0; i < n; i++) {
            Arrays.fill(data, (byte) (fill + i));
            w.bytes(data);
        }
        return Pk.bytes(w);
    }

    private static List<Rec> scenario() {
        List<Rec> r = new ArrayList<>();
        Random rnd = new Random(7);
        r.add(new Rec(0, Pk.joinGame(10, 0)));
        r.add(new Rec(2, grid(-3, 3, (byte) 1)));
        int[][] busy = {{0, 0}, {1, 0}, {0, 1}};
        int lo = -3, hi = 3;
        for (long ms = 50; ms <= 30_000; ms += 50) {
            if (ms % 400 == 0) {
                int[] c = busy[rnd.nextInt(busy.length)];
                r.add(new Rec(ms, Pk.blockChange(c[0] * 16 + rnd.nextInt(16), 20, c[1] * 16 + rnd.nextInt(16),
                    rnd.nextInt(64))));
            }
            if (ms % 2900 == 0) {
                r.add(new Rec(ms, Pk.blockChange(lo * 16 + rnd.nextInt((hi - lo + 1) * 16), 30,
                    lo * 16 + rnd.nextInt((hi - lo + 1) * 16), rnd.nextInt(64))));
            }
            if (ms % 1700 == 0) {
                r.add(new Rec(ms, Pk.sign(lo * 16 + rnd.nextInt((hi - lo + 1) * 16), 40,
                    lo * 16 + rnd.nextInt((hi - lo + 1) * 16), "t" + ms)));
            }
            if (ms == 8_000) r.add(new Rec(ms, Pk.unloadChunk(3, 3)));
            if (ms == 8_500) r.add(new Rec(ms, Pk.chunk(3, 3, 1, (byte) 99)));
            if (ms == 11_000) r.add(new Rec(ms, Pk.chunk(4, 0, 0b11, (byte) 77)));
            if (ms == 13_000) r.add(new Rec(ms, Pk.respawn(0))); // death in the same world: nothing changes
            if (ms == 14_000) {
                r.add(new Rec(ms, Pk.respawn(-1)));
                r.add(new Rec(ms, Pk.chunk(9, 9, 1, (byte) 5)));
                lo = 9;
                hi = 9;
            }
            if (ms == 17_000) {
                r.add(new Rec(ms, Pk.respawn(0)));
                r.add(new Rec(ms, grid(-2, 2, (byte) 40)));
                lo = -2;
                hi = 2;
            }
            if (ms == 20_000) r.add(new Rec(ms, Pk.chunk(4, 0, 1, (byte) 78)));
            if (ms == 21_000) r.add(new Rec(ms, Pk.unloadChunk(4, 0)));
            if (ms == 23_000) {
                r.add(new Rec(ms, Pk.bytes(Pk.w(0x22).i32(-1).i32(-1).varInt(2).i16(0x1205).varInt(16).i16(0x3406)
                    .varInt(32))));
            }
            if (ms == 25_000) {
                r.add(new Rec(ms, Pk.bytes(Pk.w(0x35).i64(Proto.pos(33, 10, -30)).u8(1).u8(0))));
            }
        }
        return r;
    }

    /** The replay client, reduced to its chunks (a WorldState only fed what changes chunks and worlds). */
    private static final class Viewer {
        WorldState world = new WorldState();
        ChunkHistory history = new ChunkHistory();
        int dimension = Integer.MIN_VALUE;
        boolean joined;

        void apply(byte[] p, long timeUs) {
            int id = p[0] & 0xFF;
            if (id == 0x01) {
                dimension = p[6];
                joined = true;
                history.clear();
            } else if (id == 0x07) {
                int dim = ByteBuffer.wrap(p, 1, 4).getInt();
                if (dim == dimension) return; // dropped by the replay (death, same world)
                dimension = dim;
                history.clear();
            } else if (!ChunkTouch.mayTouch(id)) {
                return;
            } else {
                history.track(p, timeUs);
            }
            world.accept(RecordType.MC_PACKET, timeUs, ByteBuffer.wrap(p), 0, p.length);
        }
    }

    private Viewer viewer;
    private long clock;
    private int inPlaceJumps;
    private int freshJumps;
    private int keptTotal;

    private void play(ByteBuffer b, int i, int n) {
        byte[] p = new byte[n];
        b.get(i, p);
        viewer.apply(p, currentTime);
    }

    private long currentTime;

    @Test
    void jumpingInPlaceGivesExactlyTheChunksOfAFreshWorld() throws Exception {
        List<Rec> scenario = scenario();
        Path file = record(scenario);
        try (ReplayStream stream = ReplayStream.open(file)) {
            PlaybackCursor cursor = new PlaybackCursor(stream);
            viewer = new Viewer();
            // timestamps for tracking: the cursor's current record
            PlaybackCursor.PacketSink timed = (b, i, n) -> {
                currentTime = stream.timeUs();
                play(b, i, n);
            };
            cursor.applyUntil(6_000_000, timed);
            clock = 6_000_000;

            long[] targets = {2_500, 13_000, 9_000, 16_000, 15_500, 22_000, 18_000, 29_000, 29_500, 12_000, 26_000,
                26_600, 24_000, 7_000, 7_100, 1_000, 29_900, 3_100, 3_050};
            for (long ms : targets) {
                long target = ms * 1000;
                jumpTimed(stream, cursor, target);
                assertSameChunks(truth(scenario, target), viewer.world, "jump to " + ms + " ms");
                long later = Math.min(target + 1_700_000, 30_000_000);
                cursor.applyUntil(later, timed);
                clock = later;
                assertSameChunks(truth(scenario, later), viewer.world, "after playing on from " + ms + " ms");
            }
            assertTrue(inPlaceJumps >= 8, "in place: " + inPlaceJumps + ", fresh: " + freshJumps);
            assertTrue(freshJumps >= 2, "other dimension needs a fresh world: " + freshJumps);
            assertTrue(keptTotal >= 20, "chunks kept over all jumps: " + keptTotal);
        }
    }

    @Test
    void shortJumpBackKeepsTheUntouchedChunks() throws Exception {
        List<Rec> scenario = scenario();
        Path file = record(scenario);
        try (ReplayStream stream = ReplayStream.open(file)) {
            PlaybackCursor cursor = new PlaybackCursor(stream);
            viewer = new Viewer();
            cursor.applyUntil(7_900_000, (b, i, n) -> {
                currentTime = stream.timeUs();
                play(b, i, n);
            });
            clock = 7_900_000;
            jumpTimed(stream, cursor, 6_500_000);
            assertEquals(1, inPlaceJumps);
            // 49 chunks; changed since the keyframe at 6 s: the three busy ones and maybe a sign/block somewhere,
            // plus their neighbours – far fewer than all
            int kept = viewer.history.keptCount(), replaced = viewer.history.replacedCount();
            assertEquals(49, kept + replaced);
            assertTrue(kept >= 25, "kept " + kept + ", replaced " + replaced);
            assertSameChunks(truth(scenario, 6_500_000), viewer.world, "short jump back");
        }
    }

    private static final long FORWARD_VIA_KEYFRAME_US = 5_000_000L;

    /** What ReplayPlayer.seekTo does, for the chunks (forward jumps via keyframe from 5 s here). */
    private void jumpTimed(ReplayStream stream, PlaybackCursor cursor, long target) {
        PlaybackCursor proxy = cursor;
        // play() uses currentTime: keep it in step with the records the cursor hands out
        PlaybackCursor.PacketSink timed = (b, i, n) -> {
            currentTime = stream.timeUs();
            play(b, i, n);
        };
        int segment = stream.keyframeSegmentAtOrBefore(target);
        boolean viaKeyframe = target < clock
            || segment >= 0 && stream.segmentStartUs(segment) > clock && target - clock > FORWARD_VIA_KEYFRAME_US;
        if (!viaKeyframe) {
            proxy.applyUntil(target, timed);
            clock = target;
            return;
        }
        jumpVia(stream, proxy, target, Math.max(0, segment), timed);
    }

    /**
     * What ReplayPlayer.rebuildFrom does, for the chunks. The keyframe's packets count as "just before" the
     * keyframe time: they carry the state before the packets that follow it at the same time.
     */
    private void jumpVia(ReplayStream stream, PlaybackCursor cursor, long target, int segment,
                         PlaybackCursor.PacketSink timed) {
        long keyframeUs = stream.segmentStartUs(segment);
        long stateUs = keyframeUs - 1;
        cursor.restartAt(segment);
        int[] mode = {0};
        boolean replaceAll = keyframeUs > clock;
        boolean hadKeyframe = cursor.applyKeyframe((b, i, n) -> {
            byte[] p = new byte[n];
            b.get(i, p);
            if (mode[0] == 0) {
                if ((p[0] & 0xFF) == 0x01 && viewer.joined && p[6] == viewer.dimension) {
                    mode[0] = 1;
                    viewer.history.beginKeyframe(keyframeUs, replaceAll);
                    return; // the world stays: no Join Game
                }
                mode[0] = 2;
                viewer = new Viewer();
            }
            if (mode[0] == 1) {
                if (!ChunkTouch.mayTouch(p[0] & 0xFF)) return;
                byte[] q = viewer.history.keyframePacket(p, k -> viewer.apply(
                    ChunkTouch.unloadPacket(ChunkTouch.keyX(k), ChunkTouch.keyZ(k)), stateUs));
                if (q != null) viewer.apply(q, stateUs);
            } else {
                viewer.apply(p, stateUs);
            }
        }, null);
        if (mode[0] == 1) {
            for (long k : viewer.history.endKeyframe()) {
                viewer.apply(ChunkTouch.unloadPacket(ChunkTouch.keyX(k), ChunkTouch.keyZ(k)), stateUs);
            }
            inPlaceJumps++;
            keptTotal += viewer.history.keptCount();
        } else {
            if (!hadKeyframe) viewer = new Viewer();
            freshJumps++;
        }
        cursor.applyUntil(target, timed);
        clock = target;
    }

    private static Path record(List<Rec> scenario) throws Exception {
        SpscByteRing net = new SpscByteRing("net", 8 << 20);
        SpscByteRing main = new SpscByteRing("main", 1 << 16);
        List<SealedSegment> sealed = Collections.synchronizedList(new ArrayList<>());
        long start = System.nanoTime() - 3_600_000_000_000L;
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
        assertTrue(rec.metrics().keyframes >= 8, "keyframes written: " + rec.metrics().keyframes);
        Path file = Files.createTempDirectory("inplace").resolve("r.grw");
        SegmentFiles.writeFile(file, sealed, 0, "{}".getBytes());
        return file;
    }

    private static WorldState truth(List<Rec> scenario, long untilUs) {
        WorldState s = new WorldState();
        for (Rec r : scenario) {
            if (r.timeMs * 1000 > untilUs) break;
            s.accept(RecordType.MC_PACKET, r.timeMs * 1000, ByteBuffer.wrap(r.packet), 0, r.packet.length);
        }
        return s;
    }

    /** Chunk → its data and its changes (in order), from a keyframe of the state. Order of chunks ignored. */
    private static Map<Long, List<String>> chunksOf(WorldState s, long atUs) {
        TreeMap<Long, List<String>> out = new TreeMap<>();
        s.writeKeyframe(atUs, (type, d, off, len) -> {
            if (type != RecordType.MC_PACKET) return;
            ByteBuffer b = ByteBuffer.wrap(d, off, len);
            int id = b.get() & 0xFF; // all chunk ids are 1-byte VarInts
            switch (id) {
                case 0x26 -> {
                    boolean sky = b.get() != 0;
                    int n = b.get() & 0xFF; // < 128 in this test
                    long[] keys = new long[n];
                    int[] masks = new int[n];
                    for (int i = 0; i < n; i++) {
                        keys[i] = ChunkTouch.key(b.getInt(), b.getInt());
                        masks[i] = b.getShort() & 0xFFFF;
                    }
                    for (int i = 0; i < n; i++) {
                        byte[] data = new byte[Proto.chunkDataLength(masks[i], sky, true)];
                        b.get(data);
                        out.computeIfAbsent(keys[i], k -> new ArrayList<>()).add(0, "data " + masks[i] + " "
                            + Arrays.hashCode(data) + "/" + data.length);
                    }
                }
                case 0x21, 0x22 -> {
                    long k = ChunkTouch.key(b.getInt(), b.getInt());
                    out.computeIfAbsent(k, x -> new ArrayList<>()).add(Arrays.toString(Arrays.copyOfRange(d, off,
                        off + len)));
                }
                case 0x33, 0x35 -> {
                    long pos = b.getLong();
                    long k = ChunkTouch.key(Proto.posX(pos) >> 4, Proto.posZ(pos) >> 4);
                    out.computeIfAbsent(k, x -> new ArrayList<>()).add(Arrays.toString(Arrays.copyOfRange(d, off,
                        off + len)));
                }
                default -> { }
            }
        });
        return out;
    }

    private static void assertSameChunks(WorldState expected, WorldState actual, String what) {
        Map<Long, List<String>> e = chunksOf(expected, 0);
        Map<Long, List<String>> a = chunksOf(actual, 0);
        if (!e.equals(a)) {
            Map<String, String> diff = new HashMap<>();
            for (long k : e.keySet()) {
                if (!e.get(k).equals(a.get(k))) diff.put(ChunkTouch.keyX(k) + "," + ChunkTouch.keyZ(k), "differs");
            }
            for (long k : a.keySet()) if (!e.containsKey(k)) diff.put(ChunkTouch.keyX(k) + "," + ChunkTouch.keyZ(k),
                "extra");
            fail(what + ": chunks differ " + diff);
        }
        assertEquals(0, actual.parseErrors(), what);
    }
}

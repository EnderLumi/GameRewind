package dev.gamerewind.keyframe;

import dev.gamerewind.capture.SpscByteRing;
import dev.gamerewind.format.DeflateCodec;
import dev.gamerewind.format.GrwReader;
import dev.gamerewind.format.RecordCursor;
import dev.gamerewind.format.RecordType;
import dev.gamerewind.record.Recorder;
import dev.gamerewind.record.RecorderSettings;
import dev.gamerewind.record.SealedSegment;
import dev.gamerewind.record.SegmentFiles;
import dev.gamerewind.replay.ChunkHistory;
import dev.gamerewind.replay.PlaybackCursor;
import dev.gamerewind.replay.ReplayStream;

import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;

/**
 * Jumping back "in place" (0.5.1) on a REAL recording, chunks only: the recording is recorded again through the
 * real Recorder (keyframes every N s), then played like the viewer does – play to a moment, jump back by
 * 1–60 s, compare the chunks with a world built from scratch, count how many chunks stayed. Same logic as
 * ReplayPlayer.rebuildFrom (keyframe packets count as "just before" the keyframe time).
 * Usage: InPlaceReal recording.grw [keyframe interval s]
 */
public class InPlaceReal {
    record Rec(byte type, long t, byte[] b) {}

    static final class Viewer {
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
                if (dim == dimension) return;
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

    static Viewer viewer;
    static long clock;

    public static void main(String[] a) throws Exception {
        long intervalUs = (a.length > 1 ? Long.parseLong(a[1]) : 30) * 1_000_000L;
        List<Rec> recs = new ArrayList<>();
        try (GrwReader r = GrwReader.openLenient(Path.of(a[0]))) {
            RecordCursor c = new RecordCursor();
            for (int i = 0; i < r.segments().size(); i++) {
                c.reset(r.readPayload(i), r.segments().get(i).startUs());
                while (c.next()) {
                    if (c.type() != RecordType.MC_PACKET) continue;
                    byte[] b = new byte[c.length()];
                    c.buffer().get(c.payloadIndex(), b);
                    recs.add(new Rec(c.type(), c.timeUs(), b));
                }
            }
        }
        long t0 = recs.getFirst().t;
        Path file = rerecord(recs, t0, intervalUs);
        try (ReplayStream stream = ReplayStream.open(file)) {
            PlaybackCursor cursor = new PlaybackCursor(stream);
            long first = stream.firstUs(), last = stream.lastUs();
            Random rnd = new Random(11);
            viewer = new Viewer();
            long[] now = {0};
            PlaybackCursor.PacketSink play = (b, i, n) -> {
                byte[] p = new byte[n];
                b.get(i, p);
                viewer.apply(p, stream.timeUs());
            };
            clock = first + (last - first) / 3;
            cursor.applyUntil(clock, play);
            int inPlace = 0, fresh = 0, kept = 0, replaced = 0, checked = 0;
            List<String> lines = new ArrayList<>();
            for (int k = 0; k < 30; k++) {
                // mostly short jumps back (what "," and J do), some long ones and some forwards
                long back = k % 5 == 4 ? (long) (rnd.nextDouble() * 60_000_000) : 1_000_000 + rnd.nextInt(10_000_000);
                long target = Math.max(first, clock - back);
                if (k % 7 == 6) target = Math.min(last, clock + 70_000_000);
                int seg = Math.max(0, stream.keyframeSegmentAtOrBefore(target));
                long keyframeUs = stream.segmentStartUs(seg);
                long stateUs = keyframeUs - 1;
                boolean replaceAll = keyframeUs > clock;
                int[] mode = {0};
                long s0 = System.nanoTime();
                cursor.restartAt(seg);
                boolean had = cursor.applyKeyframe((b, i, n) -> {
                    byte[] p = new byte[n];
                    b.get(i, p);
                    if (mode[0] == 0) {
                        if ((p[0] & 0xFF) == 0x01 && viewer.joined && p[6] == viewer.dimension) {
                            mode[0] = 1;
                            viewer.history.beginKeyframe(keyframeUs, replaceAll);
                            return;
                        }
                        mode[0] = 2;
                        viewer = new Viewer();
                    }
                    if (mode[0] == 1) {
                        if (!ChunkTouch.mayTouch(p[0] & 0xFF)) return;
                        byte[] q = viewer.history.keyframePacket(p, key -> viewer.apply(
                            ChunkTouch.unloadPacket(ChunkTouch.keyX(key), ChunkTouch.keyZ(key)), stateUs));
                        if (q != null) viewer.apply(q, stateUs);
                    } else {
                        viewer.apply(p, stateUs);
                    }
                }, null);
                String how;
                if (mode[0] == 1) {
                    long[] gone = viewer.history.endKeyframe();
                    for (long key : gone) {
                        viewer.apply(ChunkTouch.unloadPacket(ChunkTouch.keyX(key), ChunkTouch.keyZ(key)), stateUs);
                    }
                    inPlace++;
                    kept += viewer.history.keptCount();
                    replaced += viewer.history.replacedCount();
                    how = String.format("in place: kept %d, replaced %d, unloaded %d", viewer.history.keptCount(),
                        viewer.history.replacedCount(), gone.length);
                } else {
                    if (!had) viewer = new Viewer();
                    fresh++;
                    how = "new world";
                }
                cursor.applyUntil(target, play);
                double ms = (System.nanoTime() - s0) / 1e6;
                lines.add(String.format("  %7.1f s -> %7.1f s (keyframe %7.1f s): %s  [%.1f ms]", (clock - first) / 1e6,
                    (target - first) / 1e6, (keyframeUs - first) / 1e6, how, ms));
                clock = target;
                String diff = compare(truth(recs, t0, target), viewer.world);
                if (diff != null) throw new AssertionError("jump to " + (target - first) / 1e6 + " s: " + diff);
                checked++;
                // play on a bit, like watching
                long later = Math.min(last, clock + 3_000_000 + rnd.nextInt(20_000_000));
                cursor.applyUntil(later, play);
                clock = later;
            }
            lines.forEach(System.out::println);
            System.out.printf("%s: %d jumps checked, chunks identical to a fresh world every time; in place %d (kept %d"
                    + " chunks, replaced %d = %.0f %% kept), new world %d%n", Path.of(a[0]).getFileName(), checked, inPlace,
                kept, replaced, 100.0 * kept / Math.max(1, kept + replaced), fresh);
        }
        Files.delete(file);
    }

    static Path rerecord(List<Rec> recs, long t0, long intervalUs) throws Exception {
        SpscByteRing net = new SpscByteRing("net", 64 << 20);
        SpscByteRing main = new SpscByteRing("main", 16 << 20);
        List<SealedSegment> sealed = Collections.synchronizedList(new ArrayList<>());
        long start = System.nanoTime() - 3_600_000_000_000L;
        RecorderSettings d = RecorderSettings.defaults();
        RecorderSettings settings = new RecorderSettings(d.segmentDurationUs(), d.segmentMaxBytes(), 1_000_000, 200_000,
            1 << 20, intervalUs);
        Recorder rec = new Recorder(net, main, new DeflateCodec(3), settings, start, sealed::add);
        rec.start();
        for (Rec r : recs) {
            long ns = start + (r.t - t0) * 1000L;
            while (!net.tryWrite(r.type, (byte) 0, ns, r.b, 0, r.b.length)) Thread.onSpinWait();
        }
        Thread.sleep(500);
        rec.stopAndFlush();
        Path file = Files.createTempFile("inplace", ".grw");
        SegmentFiles.writeFile(file, sealed, 0, "{}".getBytes());
        return file;
    }

    static WorldState truth(List<Rec> recs, long t0, long untilUs) {
        WorldState s = new WorldState();
        for (Rec r : recs) {
            long rt = r.t - t0;
            if (rt > untilUs) break;
            s.accept(r.type, rt, ByteBuffer.wrap(r.b), 0, r.b.length);
        }
        return s;
    }

    static Map<Long, List<String>> chunksOf(WorldState s) {
        TreeMap<Long, List<String>> out = new TreeMap<>();
        s.writeKeyframe(0, (type, d, off, len) -> {
            if (type != RecordType.MC_PACKET) return;
            Rd r = new Rd().set(Arrays.copyOfRange(d, off, off + len));
            int id = r.varInt();
            switch (id) {
                case 0x26 -> {
                    boolean sky = r.bool();
                    int n = r.varInt();
                    long[] keys = new long[n];
                    int[] masks = new int[n];
                    for (int i = 0; i < n; i++) {
                        keys[i] = ChunkTouch.key(r.i32(), r.i32());
                        masks[i] = r.u16();
                    }
                    int pos = r.pos();
                    byte[] all = Arrays.copyOfRange(d, off, off + len);
                    for (int i = 0; i < n; i++) {
                        int l = Proto.chunkDataLength(masks[i], sky, true);
                        out.computeIfAbsent(keys[i], k -> new ArrayList<>()).add(0, "data " + masks[i] + " "
                            + Arrays.hashCode(Arrays.copyOfRange(all, pos, pos + l)));
                        pos += l;
                    }
                }
                case 0x21, 0x22 -> out.computeIfAbsent(ChunkTouch.key(r.i32(), r.i32()), k -> new ArrayList<>())
                    .add(Arrays.toString(Arrays.copyOfRange(d, off, off + len)));
                case 0x33, 0x35 -> {
                    long p = r.i64();
                    out.computeIfAbsent(ChunkTouch.key(Proto.posX(p) >> 4, Proto.posZ(p) >> 4), k -> new ArrayList<>())
                        .add(Arrays.toString(Arrays.copyOfRange(d, off, off + len)));
                }
                default -> { }
            }
        });
        return out;
    }

    static String compare(WorldState expected, WorldState actual) {
        Map<Long, List<String>> e = chunksOf(expected), a = chunksOf(actual);
        if (e.equals(a)) return null;
        int differ = 0, missing = 0, extra = 0;
        for (long k : e.keySet()) {
            if (!a.containsKey(k)) missing++;
            else if (!e.get(k).equals(a.get(k))) differ++;
        }
        for (long k : a.keySet()) if (!e.containsKey(k)) extra++;
        return "chunks differ: " + differ + " different, " + missing + " missing, " + extra + " extra (of " + e.size() + ")";
    }
}

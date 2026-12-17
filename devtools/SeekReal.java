import dev.gamerewind.capture.SpscByteRing;
import dev.gamerewind.format.*;
import dev.gamerewind.keyframe.WorldState;
import dev.gamerewind.record.*;
import dev.gamerewind.replay.*;
import io.netty.buffer.Unpooled;
import net.minecraft.network.*;
import net.minecraft.network.packet.Packet;

import java.nio.ByteBuffer;
import java.nio.file.*;
import java.util.*;

/**
 * Offline end-to-end check with a REAL recording: its records are fed through the real Recorder (keyframes
 * every N s, like M3 records live), written to a file, then played back with PlaybackCursor: full playback
 * must equal the original packets, and jumps to many targets must rebuild exactly the state of playing up
 * to the target. Every packet handed out is decoded with Minecraft's own decoder. Prints sizes and timings.
 */
public class SeekReal {
    record Rec(byte type, long t, byte[] b) {}

    public static void main(String[] a) throws Exception {
        long intervalUs = (a.length > 1 ? Long.parseLong(a[1]) : 30) * 1_000_000L;
        List<Rec> recs = new ArrayList<>();
        try (GrwReader r = GrwReader.openLenient(Path.of(a[0]))) {
            RecordCursor c = new RecordCursor();
            for (int i = 0; i < r.segments().size(); i++) {
                c.reset(r.readPayload(i), r.segments().get(i).startUs());
                while (c.next()) {
                    if (c.type() != RecordType.MC_PACKET && c.type() != RecordType.SELF_CAMERA) continue;
                    byte[] b = new byte[c.length()];
                    c.buffer().get(c.payloadIndex(), b);
                    recs.add(new Rec(c.type(), c.timeUs(), b));
                }
            }
        }
        long t0 = recs.getFirst().t;
        SpscByteRing net = new SpscByteRing("net", 64 << 20);
        SpscByteRing main = new SpscByteRing("main", 16 << 20);
        List<SealedSegment> sealed = Collections.synchronizedList(new ArrayList<>());
        long start = System.nanoTime() - 3_600_000_000_000L;
        RecorderSettings settings = RecorderSettings.defaults().withKeyframeInterval(intervalUs);
        settings = new RecorderSettings(settings.segmentDurationUs(), settings.segmentMaxBytes(), 1_000_000, 200_000,
            1 << 20, intervalUs);
        Recorder rec = new Recorder(net, main, new DeflateCodec(3), settings, start, sealed::add);
        rec.start();
        for (Rec r : recs) {
            SpscByteRing ring = r.type == RecordType.MC_PACKET ? net : main;
            long ns = start + (r.t - t0) * 1000L;
            while (!ring.tryWrite(r.type, (byte) 0, ns, r.b, 0, r.b.length)) Thread.onSpinWait();
        }
        Thread.sleep(500);
        rec.stopAndFlush();
        RecorderMetrics m = rec.metrics();
        Path file = Files.createTempFile("seekreal", ".grw");
        SegmentFiles.writeFile(file, sealed, 0, "{}".getBytes());
        System.out.printf("%s: %d records, original %.2f MB -> with keyframes every %d s: %.2f MB, %d keyframes, last %.2f MB raw in %.1f ms, state errors %d%n",
            Path.of(a[0]).getFileName(), recs.size(), Files.size(Path.of(a[0])) / 1e6, intervalUs / 1_000_000,
            Files.size(file) / 1e6, m.keyframes, m.lastKeyframeBytes / 1e6, m.lastKeyframeMicros / 1000.0, m.stateParseErrors);

        List<Rec> packets = recs.stream().filter(r -> r.type == RecordType.MC_PACKET).toList();
        try (ReplayStream stream = ReplayStream.open(file)) {
            PlaybackCursor cursor = new PlaybackCursor(stream);
            List<byte[]> played = new ArrayList<>();
            cursor.applyUntil(Long.MAX_VALUE, (b, i, n) -> {
                byte[] p = new byte[n];
                b.get(i, p);
                played.add(p);
            });
            if (played.size() != packets.size()) throw new AssertionError("played " + played.size() + " vs " + packets.size());
            for (int i = 0; i < played.size(); i++) {
                if (!Arrays.equals(played.get(i), packets.get(i).b)) throw new AssertionError("packet " + i + " differs");
            }
            System.out.println("  full playback: identical to the original (" + played.size() + " packets)");

            long first = stream.firstUs(), last = stream.lastUs();
            Random rnd = new Random(7);
            int jumps = 0;
            long worstMs = 0;
            List<Long> times = new ArrayList<>();
            List<Integer> counts = new ArrayList<>();
            for (int k = 0; k < 25; k++) {
                long target = first + (long) (rnd.nextDouble() * (last - first));
                int seg = Math.max(0, stream.keyframeSegmentAtOrBefore(target));
                long s0 = System.nanoTime();
                cursor.restartAt(seg);
                WorldState viewer = new WorldState();
                int[] n = {0};
                cursor.applyUntil(target, (b, i, len) -> {
                    viewer.accept(RecordType.MC_PACKET, stream.timeUs(), b, i, len);
                    decode(b, i, len);
                    n[0]++;
                });
                long ms = (System.nanoTime() - s0) / 1_000_000;
                if (k > 0) worstMs = Math.max(worstMs, ms); // the first jump loads Minecraft's classes
                times.add(ms);
                counts.add(n[0]);
                WorldState truth = new WorldState();
                for (Rec r : recs) {
                    long rt = r.t - t0; // the re-recorded file starts its clock at the first record
                    if (rt > target) break;
                    if (r.type == RecordType.MC_PACKET) truth.accept(r.type, rt, ByteBuffer.wrap(r.b), 0, r.b.length);
                }
                String diff = compare(truth, viewer, target);
                if (diff != null) dump(truth, viewer, target);
                if (diff != null) throw new AssertionError("jump to " + (target - first) / 1e6 + " s: " + diff);
                jumps++;
            }
            System.out.printf("  %d random jumps: state identical every time; time to read+decode+track (first = class loading): %s ms for %s packets; worst after warm-up %d ms%n", jumps, times, counts, worstMs);
        }
        Files.delete(file);
    }

    static void decode(ByteBuffer b, int i, int len) {
        try {
            ByteBuffer s = b.duplicate();
            s.limit(i + len).position(i);
            PacketByteBuf pb = new PacketByteBuf(Unpooled.wrappedBuffer(s));
            int id = pb.readVarInt();
            Packet<?> p = NetworkProtocol.PLAY.createPacket(PacketFlow.CLIENTBOUND, id);
            p.read(pb);
            if (pb.readableBytes() != 0) throw new AssertionError("leftover in 0x" + Integer.toHexString(id));
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    static void dump(WorldState x, WorldState y, long at) {
        List<byte[]> a = new ArrayList<>(), b = new ArrayList<>();
        x.writeKeyframe(at, (t, d, o, l) -> a.add(Arrays.copyOfRange(d, o, o + l)));
        y.writeKeyframe(at, (t, d, o, l) -> b.add(Arrays.copyOfRange(d, o, o + l)));
        for (int i = 0; i < Math.min(a.size(), b.size()); i++) {
            if (!Arrays.equals(a.get(i), b.get(i))) {
                System.out.println("  truth : " + HexFormat.of().formatHex(a.get(i), 0, Math.min(80, a.get(i).length)));
                System.out.println("  viewer: " + HexFormat.of().formatHex(b.get(i), 0, Math.min(80, b.get(i).length)));
                System.out.println("  next truth : " + (i + 1 < a.size() ? HexFormat.of().formatHex(a.get(i + 1), 0, Math.min(40, a.get(i + 1).length)) : "-"));
                System.out.println("  next viewer: " + (i + 1 < b.size() ? HexFormat.of().formatHex(b.get(i + 1), 0, Math.min(40, b.get(i + 1).length)) : "-"));
                return;
            }
        }
    }

    /** Compares everything except the camera placement (0x08): the viewer gets it from the keyframe's own camera. */
    static String compare(WorldState x, WorldState y, long at) {
        List<byte[]> a = new ArrayList<>(), b = new ArrayList<>();
        x.writeKeyframe(at, (t, d, o, l) -> { if (l == 0 || d[o] != 0x08) a.add(Arrays.copyOfRange(d, o, o + l)); });
        y.writeKeyframe(at, (t, d, o, l) -> { if (l == 0 || d[o] != 0x08) b.add(Arrays.copyOfRange(d, o, o + l)); });
        if (a.size() != b.size()) return "records " + a.size() + " vs " + b.size();
        for (int i = 0; i < a.size(); i++) if (!Arrays.equals(a.get(i), b.get(i))) return "record " + i + " id 0x" + Integer.toHexString(a.get(i)[0] & 0xFF);
        return null;
    }
}

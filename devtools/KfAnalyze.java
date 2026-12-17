import dev.gamerewind.format.*;
import dev.gamerewind.keyframe.*;
import io.netty.buffer.Unpooled;
import net.minecraft.network.*;
import net.minecraft.network.packet.Packet;

import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.*;

/**
 * Offline check of the keyframe state against a real recording:
 *  1. feeds the whole stream into WorldState A, writes a keyframe every N seconds (like the recorder),
 *  2. decodes every keyframe packet with Minecraft's own decoder (no leftover bytes allowed),
 *  3. round trip: a fresh WorldState B fed with keyframe i + the stream after it must produce exactly the
 *     same keyframe i+1 as A (proves the keyframe contains everything the state tracks),
 *  4. measures sizes (raw / deflate level 3) and time.
 */
public class KfAnalyze {
    record Rec(byte type, long t, byte[] b) {}

    public static void main(String[] a) throws Exception {
        long intervalUs = (a.length > 1 ? Long.parseLong(a[1]) : 30) * 1_000_000L;
        List<Rec> recs = new ArrayList<>();
        try (GrwReader r = GrwReader.openLenient(Path.of(a[0]))) {
            RecordCursor c = new RecordCursor();
            for (int i = 0; i < r.segments().size(); i++) {
                c.reset(r.readPayload(i), r.segments().get(i).startUs());
                while (c.next()) {
                    byte[] b = new byte[c.length()];
                    c.buffer().get(c.payloadIndex(), b);
                    recs.add(new Rec(c.type(), c.timeUs(), b));
                }
            }
        }
        System.out.printf("%s: %d records, %.1f s%n", Path.of(a[0]).getFileName(), recs.size(),
            (recs.getLast().t - recs.getFirst().t) / 1e6);

        WorldState A = new WorldState();
        List<List<Rec>> keyframes = new ArrayList<>();
        List<Integer> kfIndex = new ArrayList<>();
        long next = recs.getFirst().t + intervalUs;
        Map<Integer, Integer> idCount = new TreeMap<>();
        int decoded = 0;
        for (int i = 0; i <= recs.size(); i++) {
            boolean end = i == recs.size();
            long t = end ? recs.getLast().t : recs.get(i).t;
            if ((t >= next || end) && A.canWriteKeyframe()) {
                if (A.takeWorldChange()) System.out.println("  (world change before keyframe)");
                List<Rec> kf = new ArrayList<>();
                long t0 = System.nanoTime();
                WorldState.KeyframeStats st = A.writeKeyframe(t, (type, d, off, len) ->
                    kf.add(new Rec(type, t, Arrays.copyOfRange(d, off, off + len))));
                long us = (System.nanoTime() - t0) / 1000;
                long raw = 0;
                for (Rec k : kf) raw += k.b.length + 4;
                int comp = deflate(kf);
                System.out.printf("  keyframe @%6.1f s: %5d packets, %8d bytes raw, %8d deflate-3 (%.1fx), %d chunks (%d KB), %d entities, %d us%n",
                    (t - recs.getFirst().t) / 1e6, st.packets(), raw, comp, raw / (double) comp, A.chunkCount(),
                    A.chunkBytes() / 1024, A.entityCount(), us);
                for (Rec k : kf) {
                    if (k.type != RecordType.MC_PACKET) continue;
                    int id = decode(k.b);
                    idCount.merge(id, 1, Integer::sum);
                    decoded++;
                }
                keyframes.add(kf);
                kfIndex.add(i);
                next = t + intervalUs;
            }
            if (!end) {
                Rec rec = recs.get(i);
                A.accept(rec.type, rec.t, ByteBuffer.wrap(rec.b), 0, rec.b.length);
            }
        }
        System.out.println("decoded " + decoded + " keyframe packets with Minecraft's decoder, by id: " + hex(idCount));
        System.out.println("parse errors in state: " + A.parseErrors());

        // round trip
        int ok = 0;
        for (int k = 0; k + 1 < keyframes.size(); k++) {
            WorldState B = new WorldState();
            for (Rec rec : keyframes.get(k)) B.accept(rec.type, rec.t, ByteBuffer.wrap(rec.b), 0, rec.b.length);
            int from = kfIndex.get(k), to = kfIndex.get(k + 1);
            for (int i = from; i < to; i++) {
                Rec rec = recs.get(i);
                B.accept(rec.type, rec.t, ByteBuffer.wrap(rec.b), 0, rec.b.length);
            }
            long t = to == recs.size() ? recs.getLast().t : recs.get(to).t;
            List<Rec> kb = new ArrayList<>();
            B.writeKeyframe(t, (type, d, off, len) -> kb.add(new Rec(type, t, Arrays.copyOfRange(d, off, off + len))));
            List<Rec> ka = keyframes.get(k + 1);
            String diff = compare(ka, kb);
            if (diff == null) ok++;
            else System.out.println("  ROUND TRIP " + k + "->" + (k + 1) + " differs: " + diff);
            if (B.parseErrors() > 0) System.out.println("  B parse errors: " + B.parseErrors());
        }
        System.out.println("round trip identical: " + ok + "/" + (keyframes.size() - 1));
    }

    static String compare(List<Rec> a, List<Rec> b) {
        if (a.size() != b.size()) {
            // find first differing
        }
        int n = Math.min(a.size(), b.size());
        for (int i = 0; i < n; i++) {
            if (a.get(i).type != b.get(i).type || !Arrays.equals(a.get(i).b, b.get(i).b)) {
                return "record " + i + " type " + a.get(i).type + " id 0x" + Integer.toHexString(a.get(i).b.length > 0 ? a.get(i).b[0] & 0xFF : -1)
                    + " vs 0x" + Integer.toHexString(b.get(i).b.length > 0 ? b.get(i).b[0] & 0xFF : -1)
                    + " len " + a.get(i).b.length + " vs " + b.get(i).b.length + " (sizes " + a.size() + "/" + b.size() + ")";
            }
        }
        return a.size() == b.size() ? null : "count " + a.size() + " vs " + b.size();
    }

    static int deflate(List<Rec> kf) {
        java.util.zip.Deflater d = new java.util.zip.Deflater(3, true);
        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
        for (Rec r : kf) bo.writeBytes(r.b);
        byte[] in = bo.toByteArray();
        d.setInput(in);
        d.finish();
        byte[] out = new byte[in.length + 1024];
        int n = 0;
        while (!d.finished()) n += d.deflate(out, n, out.length - n);
        d.end();
        return n;
    }

    static int decode(byte[] b) throws Exception {
        PacketByteBuf pb = new PacketByteBuf(Unpooled.wrappedBuffer(b));
        int id = pb.readVarInt();
        Packet<?> p = NetworkProtocol.PLAY.createPacket(PacketFlow.CLIENTBOUND, id);
        if (p == null) throw new AssertionError("unknown id " + id);
        p.read(pb);
        if (pb.readableBytes() != 0) throw new AssertionError("leftover " + pb.readableBytes() + " bytes in 0x" + Integer.toHexString(id));
        return id;
    }

    static String hex(Map<Integer, Integer> m) {
        StringBuilder sb = new StringBuilder();
        m.forEach((k, v) -> sb.append(String.format("0x%02X=%d ", k, v)));
        return sb.toString();
    }
}

import dev.gamerewind.format.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.*;

/** Actions of other players vs the server's sound, by distance from you. */
public class FarCensus {
    static int at;
    static int varInt(byte[] b) { int v = 0; for (int k = 0; k < 5 && at < b.length; k++) { int c = b[at++] & 0xFF; v |= (c & 0x7F) << (7 * k); if ((c & 0x80) == 0) break; } return v; }
    static int i32(byte[] b) { int v = ByteBuffer.wrap(b, at, 4).getInt(); at += 4; return v; }
    record Snd(long t, String n, double x, double y, double z) {}
    record Ev(String kind, long t, double x, double y, double z, double dist, String like, double radius) {}
    static final class E { double x, y, z; int type = -1; int data; boolean player; long spawnUs; int held = -1; }
    static final Map<String, long[]> stats = new TreeMap<>();
    static final Map<String, Map<String, Integer>> near = new TreeMap<>();
    static final Map<String, List<Long>> delay = new TreeMap<>();

    public static void main(String[] a) throws Exception {
        for (String f : a) scan(Path.of(f));
        System.out.println("kind: matched/total  near(<14) | border | far(>=18)");
        for (var e : stats.entrySet()) {
            long[] s = e.getValue();
            List<Long> d = delay.getOrDefault(e.getKey(), new ArrayList<>());
            Collections.sort(d);
            System.out.printf("  %-14s near %3d/%-3d border %3d/%-3d far %3d/%-3d  %s%n", e.getKey(), s[0], s[1], s[2], s[3], s[4], s[5],
                d.isEmpty() ? "" : "sound-action ms: min " + d.get(0) / 1000 + " med " + d.get(d.size() / 2) / 1000 + " max " + d.get(d.size() - 1) / 1000);
        }
        System.out.println("sounds near events (any name, 300 ms, 3 blocks): " + near);
    }

    static void scan(Path file) throws Exception {
        Map<Integer, E> ents = new HashMap<>();
        Map<Long, long[]> cracks = new HashMap<>(); // pos -> breaker, t
        Map<Integer, Long> swings = new HashMap<>();
        List<Snd> sounds = new ArrayList<>();
        List<Ev> evs = new ArrayList<>();
        List<Ev> anyNear = new ArrayList<>();
        double sx = 0, sy = 0, sz = 0; boolean hasSelf = false;
        int kf = 0, self = Integer.MIN_VALUE;
        try (GrwReader r = GrwReader.openLenient(file)) {
            RecordCursor c = new RecordCursor();
            for (int i = 0; i < r.segments().size(); i++) {
                c.reset(r.readPayload(i), r.segments().get(i).startUs());
                while (c.next()) {
                    if (c.type() == RecordType.KEYFRAME_BEGIN) { kf = 1; continue; }
                    if (c.type() == RecordType.KEYFRAME_END) { kf = 0; continue; }
                    if (kf > 0) continue;
                    long t = c.timeUs();
                    if (c.type() == RecordType.SELF_CAMERA) {
                        ByteBuffer bb = c.buffer(); int ix = c.payloadIndex();
                        sx = bb.getDouble(ix + 8); sy = bb.getDouble(ix + 16); sz = bb.getDouble(ix + 24); hasSelf = true; continue;
                    }
                    if (c.type() != RecordType.MC_PACKET) continue;
                    byte[] b = c.copyBytes();
                    int id = b[0] & 0xFF;
                    at = 1;
                    double dist = Math.sqrt(0);
                    switch (id) {
                        case 0x01 -> self = ByteBuffer.wrap(b).getInt(1);
                        case 0x0C -> { int e = varInt(b); at += 16; E p = new E(); p.player = true; p.x = i32(b) / 32.0; p.y = i32(b) / 32.0; p.z = i32(b) / 32.0; at += 2; p.held = ByteBuffer.wrap(b, at, 2).getShort(); ents.put(e, p); }
                        case 0x04 -> { int e = varInt(b); E p = ents.get(e); if (p != null && ByteBuffer.wrap(b, at, 2).getShort() == 0) p.held = ByteBuffer.wrap(b, at + 2, 2).getShort(); }
                        case 0x0E -> { int e = varInt(b); int type = b[at++]; E o = new E(); o.type = type; o.x = i32(b) / 32.0; o.y = i32(b) / 32.0; o.z = i32(b) / 32.0; at += 2; o.data = i32(b); o.spawnUs = t; ents.put(e, o);
                            String kind = switch (type) { case 90 -> "hook cast"; case 50 -> "tnt primed"; case 63 -> "fireball"; case 60 -> "arrow"; case 61, 62, 65, 73, 75 -> "throw"; case 76 -> "firework"; default -> null; };
                            if (kind != null) {
                                E owner = type == 90 || type == 60 ? ents.get(type == 60 ? o.data - 1 : o.data) : null;
                                double ex = owner != null ? owner.x : o.x, ey = owner != null ? owner.y : o.y, ez = owner != null ? owner.z : o.z;
                                if (type == 60 && owner == null) { owner = ents.get(o.data); if (owner != null) { ex = owner.x; ey = owner.y; ez = owner.z; } }
                                String like = switch (type) { case 90, 60, 61, 62, 65, 73, 75 -> "random.bow"; case 50 -> "game.tnt"; case 76 -> "fireworks.launch"; default -> ""; };
                                evs.add(new Ev(kind, t, ex, ey, ez, hasSelf ? d(sx, sy, sz, ex, ey, ez) : -1, like, 3));
                            } }
                        case 0x13 -> { int n = varInt(b); for (int k = 0; k < n; k++) { int e = varInt(b); E o = ents.remove(e);
                            if (o != null && o.type == 90) { E owner = ents.get(o.data); if (System.getenv("HOOK") != null) System.out.println("hook gone owner " + o.data + " held " + (owner == null ? "?" : owner.held) + " self " + self); if (owner != null && owner.held == 346 && o.data != self) evs.add(new Ev("hook reel", t, owner.x, owner.y, owner.z, hasSelf ? d(sx, sy, sz, owner.x, owner.y, owner.z) : -1, "random.bow", 3)); }
                            if (o != null && o.type == 50) evs.add(new Ev("tnt gone", t, o.x, o.y, o.z, hasSelf ? d(sx, sy, sz, o.x, o.y, o.z) : -1, "random.explode", 4));
                            if (o != null && o.type == 63) evs.add(new Ev("fireball gone", t, o.x, o.y, o.z, hasSelf ? d(sx, sy, sz, o.x, o.y, o.z) : -1, "random.explode", 4));
                        } }
                        case 0x15, 0x17 -> { int e = varInt(b); E o = ents.get(e); if (o != null) { o.x += b[at] / 32.0; o.y += b[at + 1] / 32.0; o.z += b[at + 2] / 32.0; } }
                        case 0x18 -> { int e = varInt(b); E o = ents.get(e); if (o != null) { o.x = i32(b) / 32.0; o.y = i32(b) / 32.0; o.z = i32(b) / 32.0; } }
                        case 0x0B -> { int e = varInt(b); if (at < b.length && b[at] == 0) swings.put(e, t); }
                        case 0x0D -> { int item = varInt(b); int col = varInt(b); E p = ents.get(col); E it = ents.get(item);
                            if (p != null && col != self) evs.add(new Ev(it != null && it.type == 2 ? "pickup item" : it == null ? "pickup ?" : "pickup type" + it.type, t, p.x, p.y, p.z, hasSelf ? d(sx, sy, sz, p.x, p.y, p.z) : -1, "random.", 3)); }
                        case 0x25 -> { int e = varInt(b); long pos = ByteBuffer.wrap(b, at, 8).getLong(); cracks.put(pos, new long[]{e, t}); }
                        case 0x23 -> { long pos = ByteBuffer.wrap(b, 1, 8).getLong(); at = 9; int state = varInt(b);
                            int x = (int) (pos >> 38), y = (int) ((pos >> 26) & 0xFFF), z = (int) (pos << 38 >> 38);
                            if (state == 0) {
                                long[] cr = cracks.get(pos);
                                String kind = cr != null && t - cr[1] < 2_000_000 && cr[0] != self ? "break cracked" : null;
                                boolean selfNear = hasSelf && d(sx, sy + 1.62, sz, x + .5, y + .5, z + .5) <= 6;
                                if (kind == null && !selfNear) for (var s : swings.entrySet()) { E p = ents.get(s.getKey()); if (p != null && p.player && s.getKey() != self && t - s.getValue() < 300_000 && d(p.x, p.y + 1.62, p.z, x + .5, y + .5, z + .5) < 5.5) kind = "break swing"; }
                                if (kind != null) evs.add(new Ev(kind, t, x + .5, y + .5, z + .5, hasSelf ? d(sx, sy, sz, x + .5, y + .5, z + .5) : -1, "dig.", 1.5));
                            } }
                        case 0x29 -> { int n = varInt(b); String name = new String(b, at, n, StandardCharsets.UTF_8); at += n; sounds.add(new Snd(t, name, i32(b) / 8.0, i32(b) / 8.0, i32(b) / 8.0)); }
                        case 0x27 -> { float x = ByteBuffer.wrap(b, 1, 12).getFloat(), y = ByteBuffer.wrap(b, 5, 4).getFloat(), z = ByteBuffer.wrap(b, 9, 4).getFloat(); evs.add(new Ev("explosion pkt", t, x, y, z, hasSelf ? d(sx, sy, sz, x, y, z) : -1, "random.explode", 4)); }
                        default -> { }
                    }
                }
            }
        }
        for (Ev e : evs) {
            int band = e.dist < 0 ? 0 : e.dist < 14 ? 0 : e.dist < 18 ? 1 : 2;
            long[] s = stats.computeIfAbsent(e.kind, k -> new long[6]);
            s[band * 2 + 1]++;
            Snd best = null;
            for (Snd s2 : sounds) {
                if (Math.abs(s2.t - e.t) > 400_000) continue;
                double dd = d(s2.x, s2.y, s2.z, e.x, e.y, e.z);
                if (dd <= 3) near.computeIfAbsent(e.kind, k -> new TreeMap<>()).merge(s2.n, 1, Integer::sum);
                if (s2.n.startsWith(e.like) && dd <= e.radius && Math.abs(s2.t - e.t) <= 300_000) best = s2;
            }
            if (best != null) { s[band * 2]++; delay.computeIfAbsent(e.kind, k -> new ArrayList<>()).add(best.t - e.t); }
            else if (System.getenv("DBG") != null && e.kind.startsWith(System.getenv("DBG"))) System.out.printf("  unmatched %s t=%d ms at %.1f %.1f %.1f dist %.1f%n", e.kind, e.t / 1000, e.x, e.y, e.z, e.dist);
        }
    }
    static double d(double ax, double ay, double az, double bx, double by, double bz) { double dx = ax - bx, dy = ay - by, dz = az - bz; return Math.sqrt(dx * dx + dy * dy + dz * dz); }
}

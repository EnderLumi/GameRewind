import dev.gamerewind.format.*;

import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.*;

/**
 * How often another player is out of the server's sound range of the recording player but still visible
 * (0.8.0, the client's idea "make the sounds of the viewed player when they are too far from you"). Per 50 ms:
 * distance from your recorded position (SELF_CAMERA) to every other player (spawn, moves, teleports). Then, for
 * events of that player: arm swings, "using an item" starting (eat, drink, bow, block), arrows spawned next to them,
 * blocks changed next to them – each counted near (≤ 16 blocks from you) and far; plus the sound effects the
 * server sent next to them, near and far (shows whether the server's range really is 16 blocks).
 * Usage: RangeScan recording.grw ...
 */
public class RangeScan {
    static int varInt(ByteBuffer b) {
        int v = 0;
        for (int k = 0; k < 5; k++) { int c = b.get() & 0xFF; v |= (c & 0x7F) << (7 * k); if ((c & 0x80) == 0) break; }
        return v;
    }

    static final class P { double x, y, z; boolean known; }

    static final String[] EVENTS = {"swing", "use item", "arrow", "block changed", "sound sent"};
    static final long[][] total = new long[EVENTS.length][2];
    static long ticksNear, ticksFar, ticksFarOver48;

    public static void main(String[] a) throws Exception {
        for (String f : a) scan(Path.of(f));
        System.out.printf("== all: other player within 16 blocks %d ticks, 16+ blocks %d ticks (%.0f %%), of which 48+ blocks %d%n",
            ticksNear, ticksFar, 100.0 * ticksFar / Math.max(1, ticksNear + ticksFar), ticksFarOver48);
        for (int e = 0; e < EVENTS.length; e++) System.out.printf("   %-14s near %5d   far %5d%n", EVENTS[e], total[e][0], total[e][1]);
    }

    static void scan(Path file) throws Exception {
        Map<Integer, P> players = new HashMap<>();
        Map<Integer, Boolean> using = new HashMap<>();
        double sx = 0, sy = 0, sz = 0;
        boolean self = false;
        int ownId = Integer.MIN_VALUE, kf = 0;
        long nextTick = -1, near = 0, far = 0, far48 = 0;
        long[][] ev = new long[EVENTS.length][2];
        try (GrwReader r = GrwReader.openLenient(file)) {
            RecordCursor c = new RecordCursor();
            for (int i = 0; i < r.segments().size(); i++) {
                c.reset(r.readPayload(i), r.segments().get(i).startUs());
                while (c.next()) {
                    long t = c.timeUs();
                    if (c.type() == RecordType.KEYFRAME_BEGIN) { kf = 1; continue; }
                    if (c.type() == RecordType.KEYFRAME_END) { kf = 0; continue; }
                    if (kf > 0) continue;
                    if (c.type() == RecordType.SELF_CAMERA) {
                        ByteBuffer b = c.buffer();
                        int at = c.payloadIndex();
                        sx = b.getDouble(at + 8); sy = b.getDouble(at + 16); sz = b.getDouble(at + 24);
                        self = true;
                        if (nextTick < 0) nextTick = t;
                        while (t >= nextTick) {
                            for (var e : players.entrySet()) {
                                P p = e.getValue();
                                if (!p.known || e.getKey() == ownId) continue;
                                double d = dist(p, sx, sy, sz);
                                if (d > 16) { far++; if (d > 48) far48++; } else near++;
                            }
                            nextTick += 50_000;
                        }
                        continue;
                    }
                    if (c.type() != RecordType.MC_PACKET) continue;
                    ByteBuffer b = c.buffer().duplicate();
                    b.position(c.payloadIndex()).limit(c.payloadIndex() + c.length());
                    int id = b.get() & 0xFF;
                    switch (id) {
                        case 0x01 -> ownId = b.getInt();
                        case 0x0C -> { // spawn player
                            int eid = varInt(b);
                            b.position(b.position() + 16);
                            P p = new P();
                            p.x = b.getInt() / 32.0; p.y = b.getInt() / 32.0; p.z = b.getInt() / 32.0; p.known = true;
                            players.put(eid, p);
                        }
                        case 0x13 -> { // destroy entities
                            int n = varInt(b);
                            for (int k = 0; k < n; k++) players.remove(varInt(b));
                        }
                        case 0x15, 0x17 -> {
                            P p = players.get(varInt(b));
                            if (p != null) { p.x += b.get() / 32.0; p.y += b.get() / 32.0; p.z += b.get() / 32.0; }
                        }
                        case 0x18 -> {
                            P p = players.get(varInt(b));
                            if (p != null) { p.x = b.getInt() / 32.0; p.y = b.getInt() / 32.0; p.z = b.getInt() / 32.0; }
                        }
                        case 0x0B -> { // animation
                            int eid = varInt(b);
                            int anim = b.get() & 0xFF;
                            P p = players.get(eid);
                            if (anim == 0 && p != null && self && eid != ownId) count(ev, 0, p, sx, sy, sz);
                        }
                        case 0x1C -> { // entity data: flags byte (index 0, type 0) bit 0x10 = using an item
                            int eid = varInt(b);
                            P p = players.get(eid);
                            if (p == null || eid == ownId) break;
                            while (b.hasRemaining()) {
                                int key = b.get() & 0xFF;
                                if (key == 0x7F) break;
                                int type = key >> 5, index = key & 0x1F;
                                if (type == 0) {
                                    byte v = b.get();
                                    if (index == 0) {
                                        boolean u = (v & 0x10) != 0;
                                        Boolean was = using.put(eid, u);
                                        if (u && !Boolean.TRUE.equals(was) && self) count(ev, 1, p, sx, sy, sz);
                                    }
                                } else break; // only the first entries matter; stop at anything longer
                            }
                        }
                        case 0x0E -> { // spawn object: 60 = arrow
                            varInt(b);
                            int type = b.get();
                            double x = b.getInt() / 32.0, y = b.getInt() / 32.0, z = b.getInt() / 32.0;
                            if (type == 60 && self) nearest(ev, 2, players, ownId, x, y, z, 2.5, sx, sy, sz);
                        }
                        case 0x23 -> { // block change
                            long pos = b.getLong();
                            double x = (pos >> 38), y = ((pos << 26) >> 52), z = ((pos << 38) >> 38);
                            if (self) nearest(ev, 3, players, ownId, x + 0.5, y + 0.5, z + 0.5, 5.5, sx, sy, sz);
                        }
                        case 0x29 -> { // named sound effect: string, then x,y,z *8
                            int len = varInt(b);
                            b.position(b.position() + len);
                            double x = b.getInt() / 8.0, y = b.getInt() / 8.0, z = b.getInt() / 8.0;
                            if (self) nearest(ev, 4, players, ownId, x, y, z, 2.5, sx, sy, sz);
                        }
                        default -> { }
                    }
                }
            }
        }
        System.out.printf("%s: within 16 blocks %d ticks, 16+ %d ticks (%.0f %%), 48+ %d;", file.getFileName(), near, far,
            100.0 * far / Math.max(1, near + far), far48);
        for (int e = 0; e < EVENTS.length; e++) System.out.printf(" %s %d/%d", EVENTS[e], ev[e][0], ev[e][1]);
        System.out.println("  (near/far)");
        ticksNear += near; ticksFar += far; ticksFarOver48 += far48;
        for (int e = 0; e < EVENTS.length; e++) { total[e][0] += ev[e][0]; total[e][1] += ev[e][1]; }
    }

    static double dist(P p, double x, double y, double z) {
        double dx = p.x - x, dy = p.y - y, dz = p.z - z;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    static void count(long[][] ev, int e, P p, double sx, double sy, double sz) {
        ev[e][dist(p, sx, sy, sz) > 16 ? 1 : 0]++;
    }

    /** An event at x,y,z that belongs to the nearest other player within {@code radius}. */
    static void nearest(long[][] ev, int e, Map<Integer, P> players, int ownId, double x, double y, double z, double radius,
                        double sx, double sy, double sz) {
        P best = null;
        double bestD = radius;
        for (var en : players.entrySet()) {
            if (en.getKey() == ownId) continue;
            P p = en.getValue();
            double dx = p.x - x, dy = p.y + 1 - y, dz = p.z - z;
            double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (d < bestD) { bestD = d; best = p; }
        }
        if (best == null) return;
        double dx = x - sx, dy = y - sy, dz = z - sz;
        ev[e][Math.sqrt(dx * dx + dy * dy + dz * dz) > 16 ? 1 : 0]++;
    }
}

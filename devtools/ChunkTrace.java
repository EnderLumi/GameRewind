import dev.gamerewind.format.*;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.*;

/** Chunk unloads/loads where a player stands (players re-queued by Minecraft 1.8 → duplicate players-list entries). */
public class ChunkTrace {
    static int at;
    static int varInt(byte[] b) { int v = 0; for (int k = 0; k < 5 && at < b.length; k++) { int c = b[at++] & 0xFF; v |= (c & 0x7F) << (7 * k); if ((c & 0x80) == 0) break; } return v; }
    public static void main(String[] a) throws Exception {
        int kf = 0; long t0 = Long.MIN_VALUE;
        Map<Integer, double[]> pos = new HashMap<>();
        Set<Long> loaded = new HashSet<>();
        int unloadsWithPlayer = 0, unloads = 0, playersUnloaded = 0, spawnsInUnloaded = 0, movesIntoUnloaded = 0;
        int selfId = -1;
        try (GrwReader r = GrwReader.openLenient(Path.of(a[0]))) {
            RecordCursor c = new RecordCursor();
            for (int i = 0; i < r.segments().size(); i++) {
                c.reset(r.readPayload(i), r.segments().get(i).startUs());
                while (c.next()) {
                    if (t0 == Long.MIN_VALUE) t0 = c.timeUs();
                    double s = (c.timeUs() - t0) / 1e6;
                    if (c.type() == RecordType.KEYFRAME_BEGIN) { kf = 1; continue; }
                    if (c.type() == RecordType.KEYFRAME_END) { kf = 0; continue; }
                    if (kf > 0 || c.type() != RecordType.MC_PACKET) continue;
                    byte[] b = c.copyBytes(); int id = b[0] & 0xFF; at = 1;
                    ByteBuffer bb = ByteBuffer.wrap(b);
                    switch (id) {
                        case 0x01 -> { selfId = bb.getInt(1); loaded.clear(); pos.clear(); }
                        case 0x07 -> { loaded.clear(); pos.keySet().removeIf(k -> true); }
                        case 0x08 -> { if (selfId >= 0) pos.put(selfId, new double[]{bb.getDouble(1), bb.getDouble(9), bb.getDouble(17)}); }
                        case 0x0C -> { int e = varInt(b); at += 16; double x = bb.getInt(at) / 32.0, y = bb.getInt(at + 4) / 32.0, z = bb.getInt(at + 8) / 32.0;
                            pos.put(e, new double[]{x, y, z});
                            if (!loaded.contains(key(x, z))) { spawnsInUnloaded++; System.out.printf("%8.2f spawn of %d in a chunk not loaded (%d,%d)%n", s, e, cx(x), cx(z)); } }
                        case 0x15, 0x17 -> { int e = varInt(b); double[] p = pos.get(e); if (p != null) { long before = key(p[0], p[2]); p[0] += b[at] / 32.0; p[1] += b[at + 1] / 32.0; p[2] += b[at + 2] / 32.0;
                            long k = key(p[0], p[2]); if (k != before && !loaded.contains(k)) { movesIntoUnloaded++; System.out.printf("%8.2f %d moved into a chunk not loaded (%d,%d)%n", s, e, cx(p[0]), cx(p[2])); } } }
                        case 0x18 -> { int e = varInt(b); double[] p = pos.get(e); if (p != null) { long before = key(p[0], p[2]); p[0] = bb.getInt(at) / 32.0; p[1] = bb.getInt(at + 4) / 32.0; p[2] = bb.getInt(at + 8) / 32.0;
                            long k = key(p[0], p[2]); if (k != before && !loaded.contains(k)) { movesIntoUnloaded++; System.out.printf("%8.2f %d teleported into a chunk not loaded (%d,%d)%n", s, e, cx(p[0]), cx(p[2])); } } }
                        case 0x13 -> { int n = varInt(b); for (int k = 0; k < n; k++) pos.remove(varInt(b)); }
                        case 0x21 -> { int x = bb.getInt(1), z = bb.getInt(5); boolean full = b[9] != 0; int mask = bb.getShort(10) & 0xFFFF;
                            long k = ((long) x << 32) ^ (z & 0xFFFFFFFFL);
                            if (full && mask == 0) {
                                unloads++;
                                loaded.remove(k);
                                List<Integer> in = new ArrayList<>();
                                for (var en : pos.entrySet()) if (key(en.getValue()[0], en.getValue()[2]) == k) in.add(en.getKey());
                                if (!in.isEmpty()) { unloadsWithPlayer++; playersUnloaded += in.size(); System.out.printf("%8.2f UNLOAD chunk (%d,%d) with players %s%n", s, x, z, in); }
                            } else if (full) loaded.add(k); }
                        case 0x26 -> { boolean sky = b[1] != 0; at = 2; int n = varInt(b); for (int k = 0; k < n; k++) { int x = bb.getInt(at), z = bb.getInt(at + 4); at += 10; loaded.add(((long) x << 32) ^ (z & 0xFFFFFFFFL)); } }
                        default -> { }
                    }
                }
            }
        }
        System.out.printf("chunk unloads %d, with a player inside %d (%d players); spawns into unloaded chunks %d; moves into unloaded chunks %d%n",
            unloads, unloadsWithPlayer, playersUnloaded, spawnsInUnloaded, movesIntoUnloaded);
    }
    static int cx(double v) { return (int) Math.floor(v / 16); }
    static long key(double x, double z) { return ((long) cx(x) << 32) ^ (cx(z) & 0xFFFFFFFFL); }
}

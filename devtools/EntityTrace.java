import dev.gamerewind.format.*;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.*;

/** Spawns, removals, respawns of players (with time from the file start), to find entity id clashes. */
public class EntityTrace {
    static int at;
    static int varInt(byte[] b) { int v = 0; for (int k = 0; k < 5 && at < b.length; k++) { int c = b[at++] & 0xFF; v |= (c & 0x7F) << (7 * k); if ((c & 0x80) == 0) break; } return v; }
    public static void main(String[] a) throws Exception {
        long from = a.length > 1 ? Long.parseLong(a[1]) * 1000 : 0, to = a.length > 2 ? Long.parseLong(a[2]) * 1000 : Long.MAX_VALUE;
        int kf = 0; long t0 = Long.MIN_VALUE;
        Map<Integer, Integer> alive = new HashMap<>();
        try (GrwReader r = GrwReader.openLenient(Path.of(a[0]))) {
            RecordCursor c = new RecordCursor();
            for (int i = 0; i < r.segments().size(); i++) {
                c.reset(r.readPayload(i), r.segments().get(i).startUs());
                while (c.next()) {
                    if (t0 == Long.MIN_VALUE) t0 = c.timeUs();
                    long ms = (c.timeUs() - t0) / 1000;
                    if (c.type() == RecordType.KEYFRAME_BEGIN) { kf = 1; continue; }
                    if (c.type() == RecordType.KEYFRAME_END) { kf = 0; continue; }
                    if (kf > 0) continue;
                    boolean own = c.type() == RecordType.OWN_EFFECT;
                    if (c.type() != RecordType.MC_PACKET && !own) { continue; }
                    byte[] b = c.copyBytes(); int id = b[0] & 0xFF; at = 1;
                    String s = null;
                    switch (id) {
                        case 0x01 -> s = "JOIN self=" + ByteBuffer.wrap(b).getInt(1);
                        case 0x07 -> s = "RESPAWN dim=" + ByteBuffer.wrap(b).getInt(1);
                        case 0x0C -> { int e = varInt(b); int n = alive.merge(e, 1, Integer::sum); s = "SPAWN player " + e + (n > 1 ? "  (already alive! x" + n + ")" : ""); }
                        case 0x13 -> { int n = varInt(b); StringBuilder sb = new StringBuilder("DESTROY"); for (int k = 0; k < n; k++) { int e = varInt(b); if (alive.containsKey(e)) { sb.append(" ").append(e); alive.remove(e); } } s = sb.toString().equals("DESTROY") ? null : sb.toString(); }
                        case 0x08 -> s = "PLAYER POSITION (teleport self)";
                        default -> { }
                    }
                    if (s != null && ms >= from && ms <= to) System.out.printf("%8.2f s %s%s%n", ms / 1000.0, own ? "[own] " : "", s);
                }
            }
        }
    }
}

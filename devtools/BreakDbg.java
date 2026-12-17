import dev.gamerewind.format.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.*;

/** Every dig sound and every block change at its position (±1 s), to see how breaks look in a recording. */
public class BreakDbg {
    static int at;
    static int varInt(byte[] b) { int v = 0; for (int k = 0; k < 5 && at < b.length; k++) { int c = b[at++] & 0xFF; v |= (c & 0x7F) << (7 * k); if ((c & 0x80) == 0) break; } return v; }
    record Ch(long t, int x, int y, int z, int state, String how) {}
    public static void main(String[] a) throws Exception {
        List<Ch> ch = new ArrayList<>(); List<Object[]> digs = new ArrayList<>(); List<long[]> cracks = new ArrayList<>();
        int kf = 0;
        try (GrwReader r = GrwReader.openLenient(Path.of(a[0]))) {
            RecordCursor c = new RecordCursor();
            for (int i = 0; i < r.segments().size(); i++) {
                c.reset(r.readPayload(i), r.segments().get(i).startUs());
                while (c.next()) {
                    if (c.type() == RecordType.KEYFRAME_BEGIN) { kf = 1; continue; }
                    if (c.type() == RecordType.KEYFRAME_END) { kf = 0; continue; }
                    if (kf > 0) continue;
                    boolean own = c.type() == RecordType.OWN_EFFECT;
                    if (c.type() != RecordType.MC_PACKET && !own) continue;
                    byte[] b = c.copyBytes(); long t = c.timeUs(); int id = b[0] & 0xFF; at = 1;
                    if (id == 0x23) { long pos = ByteBuffer.wrap(b, 1, 8).getLong(); at = 9; int st = varInt(b);
                        ch.add(new Ch(t, (int) (pos >> 38), (int) ((pos >> 26) & 0xFFF), (int) (pos << 38 >> 38), st, own ? "own" : "single")); }
                    if (id == 0x22 && !own) { int cx = ByteBuffer.wrap(b, 1, 4).getInt(), cz = ByteBuffer.wrap(b, 5, 4).getInt(); at = 9; int n = varInt(b);
                        for (int k = 0; k < n; k++) { int hp = b[at] & 0xFF; int yy = b[at + 1] & 0xFF; at += 2; int st = varInt(b);
                            ch.add(new Ch(t, cx * 16 + (hp >> 4), yy, cz * 16 + (hp & 15), st, "multi")); } }
                    if (id == 0x29) { int n = varInt(b); String name = new String(b, at, n, StandardCharsets.UTF_8); at += n;
                        if (name.startsWith("dig.")) digs.add(new Object[]{t, name, ByteBuffer.wrap(b, at, 4).getInt() / 8.0, ByteBuffer.wrap(b, at + 4, 4).getInt() / 8.0, ByteBuffer.wrap(b, at + 8, 4).getInt() / 8.0, own}); }
                    if (id == 0x25) { int e = varInt(b); long pos = ByteBuffer.wrap(b, at, 8).getLong(); cracks.add(new long[]{t, e, pos >> 38, (pos >> 26) & 0xFFF, pos << 38 >> 38, b[at + 8], own ? 1 : 0}); }
                }
            }
        }
        int shown = 0;
        Map<String, Integer> summary = new TreeMap<>();
        for (Object[] d : digs) {
            long t = (long) d[0]; double x = (double) d[2], y = (double) d[3], z = (double) d[4];
            StringBuilder s = new StringBuilder();
            String kind = "no change";
            for (Ch c : ch) if (Math.abs(c.t - t) < 1_000_000 && Math.abs(c.x + .5 - x) < 0.6 && Math.abs(c.y + .5 - y) < 0.6 && Math.abs(c.z + .5 - z) < 0.6) {
                s.append(String.format(" [%+d ms %s state %d]", (c.t - t) / 1000, c.how, c.state));
                kind = (c.state == 0 ? "to air " : "to block ") + c.how;
            }
            boolean cr = false;
            for (long[] k : cracks) if (Math.abs(k[0] - t) < 3_000_000 && k[2] == Math.floor(x) && k[3] == Math.floor(y) && k[4] == Math.floor(z)) cr = true;
            String key = d[1] + " " + ((boolean) d[5] ? "OWN " : "") + kind + (cr ? " +cracks" : "");
            summary.merge(key, 1, Integer::sum);
            if (shown++ < 25 && a.length > 1) System.out.println(String.format("%d %s own=%s at %.1f %.1f %.1f:", t / 1000, d[1], d[5], x, y, z) + s + (cr ? " cracks" : ""));
        }
        summary.forEach((k, v) -> System.out.println(v + "  " + k));
        System.out.println("cracks: " + cracks.size() + " (own " + cracks.stream().filter(k -> k[6] == 1).count() + ")");
    }
}

import dev.gamerewind.format.*;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.*;

/** Head-look / look packets of other players: arrival gaps, step sizes, and turning around arm swings. */
public class TurnScan {
    static int at;
    static int varInt(byte[] b) { int v = 0; for (int k = 0; k < 5 && at < b.length; k++) { int c = b[at++] & 0xFF; v |= (c & 0x7F) << (7 * k); if ((c & 0x80) == 0) break; } return v; }
    public static void main(String[] a) throws Exception {
        Set<Integer> players = new HashSet<>();
        int self = Integer.MIN_VALUE, kf = 0;
        Map<Integer, List<long[]>> heads = new HashMap<>(); // t, yawByte
        Map<Integer, List<long[]>> looks = new HashMap<>(); // t, yawByte, pitchByte
        Map<Integer, List<Long>> swings = new HashMap<>();
        try (GrwReader r = GrwReader.openLenient(Path.of(a[0]))) {
            RecordCursor c = new RecordCursor();
            for (int i = 0; i < r.segments().size(); i++) {
                c.reset(r.readPayload(i), r.segments().get(i).startUs());
                while (c.next()) {
                    if (c.type() == RecordType.KEYFRAME_BEGIN) { kf = 1; continue; }
                    if (c.type() == RecordType.KEYFRAME_END) { kf = 0; continue; }
                    if (c.type() != RecordType.MC_PACKET || kf > 0) continue;
                    byte[] b = c.copyBytes();
                    int id = b[0] & 0xFF; long t = c.timeUs();
                    if (id == 0x01) { self = ByteBuffer.wrap(b).getInt(1); continue; }
                    at = 1;
                    if (id == 0x0C) { players.add(varInt(b)); continue; }
                    if (id == 0x19) { int e = varInt(b); if (players.contains(e)) heads.computeIfAbsent(e, k -> new ArrayList<>()).add(new long[]{t, b[at]}); }
                    if (id == 0x16 || id == 0x17) { int e = varInt(b); int off = id == 0x16 ? 0 : 3; if (players.contains(e)) looks.computeIfAbsent(e, k -> new ArrayList<>()).add(new long[]{t, b[at + off], b[at + off + 1]}); }
                    if (id == 0x0B) { int e = varInt(b); if (players.contains(e) && at < b.length && b[at] == 0) swings.computeIfAbsent(e, k -> new ArrayList<>()).add(t); }
                }
            }
        }
        System.out.println("== " + Path.of(a[0]).getFileName() + " self=" + self);
        for (int e : heads.keySet()) {
            List<long[]> h = heads.get(e);
            if (h.size() < 200) continue;
            int[] gap = new int[12]; // 10ms buckets up to 110+
            int[] step = new int[8];
            for (int i = 1; i < h.size(); i++) {
                long g = (h.get(i)[0] - h.get(i - 1)[0]) / 1000;
                gap[(int) Math.min(11, g / 10)]++;
                int d = Math.abs((byte) (h.get(i)[1] - h.get(i - 1)[1]));
                step[Math.min(7, d)]++;
            }
            List<long[]> l = looks.getOrDefault(e, List.of());
            int[] lgap = new int[12];
            for (int i = 1; i < l.size(); i++) lgap[(int) Math.min(11, (l.get(i)[0] - l.get(i - 1)[0]) / 10000)]++;
            System.out.println("player " + e + (e == self ? " (self)" : "") + ": head packets " + h.size() + ", look packets " + l.size() + ", swings " + swings.getOrDefault(e, List.of()).size());
            System.out.println("  head gaps (10ms buckets 0..110+): " + Arrays.toString(gap));
            System.out.println("  look gaps (10ms buckets 0..110+): " + Arrays.toString(lgap));
            System.out.println("  head steps (units of 1.41°, 0..7+): " + Arrays.toString(step));
        }
    }
}

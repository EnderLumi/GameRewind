import dev.gamerewind.format.*;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.*;

/**
 * Which sounds a recording holds and where they were played: distance from your own eyes (SELF_CAMERA) at
 * that moment. Sounds exactly at your position were played for you alone (the server leaves you out of
 * the sounds your own actions make). Usage: SoundScan recording.grw
 */
public class SoundScan {
    public static void main(String[] a) throws Exception {
        Map<String, int[]> bySound = new TreeMap<>(); // name -> {at self (<1 block), near (<4), far}
        double[] self = null;
        boolean inKf = false;
        try (GrwReader r = GrwReader.openLenient(Path.of(a[0]))) {
            RecordCursor c = new RecordCursor();
            for (int i = 0; i < r.segments().size(); i++) {
                c.reset(r.readPayload(i), r.segments().get(i).startUs());
                while (c.next()) {
                    if (c.type() == RecordType.KEYFRAME_BEGIN) { inKf = true; continue; }
                    if (c.type() == RecordType.KEYFRAME_END) { inKf = false; continue; }
                    byte[] b = new byte[c.length()];
                    c.buffer().get(c.payloadIndex(), b);
                    ByteBuffer bb = ByteBuffer.wrap(b);
                    if (c.type() == RecordType.SELF_CAMERA && b.length >= 33) {
                        self = new double[] {bb.getDouble(8), bb.getDouble(16), bb.getDouble(24)};
                        continue;
                    }
                    if (c.type() != RecordType.MC_PACKET || inKf || b.length == 0 || b[0] != 0x29) continue;
                    int len = b[1] & 0x7F; // names are short (< 128 bytes)
                    String name = new String(b, 2, len, StandardCharsets.UTF_8);
                    int o = 2 + len;
                    double x = bb.getInt(o) / 8.0, y = bb.getInt(o + 4) / 8.0, z = bb.getInt(o + 8) / 8.0;
                    int[] n = bySound.computeIfAbsent(name, k -> new int[3]);
                    if (self == null) { n[2]++; continue; }
                    // SELF_CAMERA holds the eye position; sounds of an entity are played at its feet
                    double dx = x - self[0], dy = y - (self[1] - 1.62), dz = z - self[2];
                    double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
                    n[d < 1.0 ? 0 : d < 4 ? 1 : 2]++;
                }
            }
        }
        System.out.println("== " + Path.of(a[0]).getFileName() + "   sound: [at your feet (<1 block), within 4 blocks, farther]");
        bySound.forEach((k, v) -> System.out.println("  " + k + " " + Arrays.toString(v)));
    }
}

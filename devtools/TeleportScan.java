import dev.gamerewind.format.*;
import java.nio.ByteBuffer;
import java.nio.file.Path;

/** Lists every Player Position (S08) of a recording: own position before (SELF_CAMERA), target, distance. */
public class TeleportScan {
    public static void main(String[] a) throws Exception {
        try (GrwReader r = GrwReader.openLenient(Path.of(a[0]))) {
            RecordCursor c = new RecordCursor();
            double[] self = null;
            long t0 = Long.MIN_VALUE;
            boolean inKf = false;
            System.out.println(Path.of(a[0]).getFileName());
            for (int i = 0; i < r.segments().size(); i++) {
                c.reset(r.readPayload(i), r.segments().get(i).startUs());
                while (c.next()) {
                    if (t0 == Long.MIN_VALUE) t0 = c.timeUs();
                    if (c.type() == RecordType.KEYFRAME_BEGIN) { inKf = true; continue; }
                    if (c.type() == RecordType.KEYFRAME_END) { inKf = false; continue; }
                    byte[] b = new byte[c.length()];
                    c.buffer().get(c.payloadIndex(), b);
                    ByteBuffer bb = ByteBuffer.wrap(b);
                    if (c.type() == RecordType.SELF_CAMERA && b.length >= 33) {
                        self = new double[] {bb.getDouble(8), bb.getDouble(16), bb.getDouble(24)};
                    } else if (c.type() == RecordType.MC_PACKET && !inKf && b.length > 0) {
                        int id = b[0];
                        if (id == 0x08 && b.length >= 34) {
                            int flags = b[33];
                            double x = bb.getDouble(1), y = bb.getDouble(9), z = bb.getDouble(17);
                            String d = "?";
                            if (self != null) {
                                double tx = (flags & 1) != 0 ? self[0] + x : x, ty = (flags & 2) != 0 ? self[1] + y : y, tz = (flags & 4) != 0 ? self[2] + z : z;
                                d = String.format("%.1f", Math.sqrt((tx-self[0])*(tx-self[0])+(ty-self[1])*(ty-self[1])+(tz-self[2])*(tz-self[2])));
                            }
                            System.out.printf("  %7.2f s  S08 -> (%.1f, %.1f, %.1f) flags %d  from %s  distance %s%n", (c.timeUs()-t0)/1e6, x, y, z, flags,
                                self == null ? "-" : String.format("(%.1f, %.1f, %.1f)", self[0], self[1], self[2]), d);
                        } else if (id == 0x07) {
                            System.out.printf("  %7.2f s  Respawn dimension %d%n", (c.timeUs()-t0)/1e6, bb.getInt(1));
                        } else if (id == 0x01) {
                            System.out.printf("  %7.2f s  Join Game%n", (c.timeUs()-t0)/1e6);
                        }
                    }
                }
            }
        }
    }
}

import dev.gamerewind.format.*;
import dev.gamerewind.replay.CameraFollow;
import java.nio.ByteBuffer;
import java.nio.file.Path;

/** Plays the camera rule over a real recording: where would the free camera jump? (range = arg 2) */
public class CameraSim {
    public static void main(String[] a) throws Exception {
        double range = Double.parseDouble(a[1]);
        try (GrwReader r = GrwReader.openLenient(Path.of(a[0]))) {
            RecordCursor c = new RecordCursor();
            double[] self = null, cam = null;
            long t0 = Long.MIN_VALUE;
            boolean inKf = false;
            int follows = 0, stays = 0;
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
                        if (cam == null) cam = new double[] {self[0] + 3, self[1] + 2, self[2] - 4}; // camera near the player
                    } else if (c.type() == RecordType.MC_PACKET && !inKf && b.length >= 34 && b[0] == 0x08 && self != null && cam != null) {
                        double[] target = CameraFollow.target(self, bb.getDouble(1), bb.getDouble(9), bb.getDouble(17), b[33]);
                        double[] moved = CameraFollow.onTeleport(cam, self, target, range);
                        double d = CameraFollow.distance(self, target);
                        if (d > 1) {
                            System.out.printf("  %6.1f s teleport %9.1f blocks -> camera %s%n", (c.timeUs() - t0) / 1e6, d,
                                moved == null ? "stays" : String.format("follows (now %.1f blocks from the player)", CameraFollow.distance(moved, target)));
                            if (moved == null) stays++; else follows++;
                        }
                        if (moved != null) cam = moved;
                        self = target;
                    }
                }
            }
            System.out.printf("%s: camera followed %d times, stayed %d times (range %.0f)%n", Path.of(a[0]).getFileName(), follows, stays, range);
        }
    }
}

package dev.gamerewind.replay;

import dev.gamerewind.format.*;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.*;

/**
 * 0.9.5: the camera of a player view in slow motion, tick by tick, as the replay drives it: the world ticks (and
 * applies the packets up to its time) every 1/speed game ticks, the camera's time ({@code WorldClock.cameraTimeUs})
 * runs smoothly behind it. Prints how often the camera's turn per tick jumps (more than twice the ticks around it)
 * or stops between turning ticks, with and without the pose behind the last applied packet
 * ({@code PlayerMotion.behindLastPacket}). Usage: dev.gamerewind.replay.SlowSim file [speed]
 */
public class SlowSim {
    static int at;
    static int varInt(byte[] b) { int v = 0; for (int k = 0; k < 5 && at < b.length; k++) { int c = b[at++] & 0xFF; v |= (c & 0x7F) << (7 * k); if ((c & 0x80) == 0) break; } return v; }

    record Rec(long t, byte type, byte[] b) {}

    public static void main(String[] a) throws Exception {
        double speed = a.length > 1 ? Double.parseDouble(a[1]) : 0.25;
        List<Rec> recs = new ArrayList<>();
        try (GrwReader r = GrwReader.openLenient(Path.of(a[0]))) {
            RecordCursor c = new RecordCursor();
            for (int i = 0; i < r.segments().size(); i++) {
                c.reset(r.readPayload(i), r.segments().get(i).startUs());
                while (c.next()) recs.add(new Rec(c.timeUs(), c.type(), c.copyBytes()));
            }
        }
        // the player with the most head packets
        Map<Integer, Integer> count = new HashMap<>();
        Set<Integer> players = new HashSet<>();
        for (Rec r : recs) {
            if (r.type != RecordType.MC_PACKET || r.b.length < 2) continue;
            at = 1;
            int id = r.b[0] & 0xFF;
            if (id == 0x0C) players.add(varInt(r.b));
            else if (id == 0x19) { int e = varInt(r.b); if (players.contains(e)) count.merge(e, 1, Integer::sum); }
        }
        int target = count.entrySet().stream().max(Map.Entry.comparingByValue()).get().getKey();
        for (int mode = 0; mode < 2; mode++) {
            PlayerMotion.behindLastPacket = mode == 1;
            PlayerMotion m = new PlayerMotion();
            int sx = 0, sy = 0, sz = 0;
            boolean spawned = false, kf = false, played = false;
            int next = 0;
            long t0 = recs.get(0).t, timeUs = t0;
            double acc = 0;
            List<double[]> poses = new ArrayList<>();
            for (int tick = 0; next < recs.size(); tick++) {
                acc += speed;
                boolean worldTick = acc >= 1 - 1e-9;
                if (worldTick) {
                    acc = Math.max(0, acc - 1);
                    timeUs += 50_000;
                    while (next < recs.size() && recs.get(next).t <= timeUs) {
                        Rec r = recs.get(next++);
                        if (r.type == RecordType.KEYFRAME_BEGIN) { kf = true; continue; }
                        if (r.type == RecordType.KEYFRAME_END) { kf = false; continue; }
                        // the first keyframe builds the world (as when the replay opens), later ones are skipped
                        if (r.type != RecordType.MC_PACKET || kf && played || r.b.length < 2) continue;
                        if (!kf) played = true;
                        int id = r.b[0] & 0xFF;
                        at = 1;
                        int e = varInt(r.b);
                        if (e == target) {
                            ByteBuffer bb = ByteBuffer.wrap(r.b);
                            switch (id) {
                                case 0x0C -> { at += 16; sx = bb.getInt(at); sy = bb.getInt(at + 4); sz = bb.getInt(at + 8); spawned = true; }
                                case 0x15, 0x17 -> { sx += r.b[at]; sy += r.b[at + 1]; sz += r.b[at + 2]; }
                                case 0x18 -> { sx = bb.getInt(at); sy = bb.getInt(at + 4); sz = bb.getInt(at + 8); }
                                case 0x13 -> spawned = false;
                                default -> { }
                            }
                        }
                        m.noteApplied(id, r.b, r.t);
                    }
                }
                if (!spawned) continue;
                long camera = timeUs + Math.round((acc + speed - 1.0) * 50_000);

                m.begin(target, sx, sy, sz);
                boolean kf2 = kf;
                for (int i = next; i < recs.size() && recs.get(i).t <= camera + PlayerMotion.LOOKAHEAD_US; i++) {
                    Rec r = recs.get(i);
                    if (!m.visit(r.type, r.t, ByteBuffer.wrap(r.b), 0, r.b.length)) break;
                }
                double[] out = new double[5];
                m.pose(camera, 0, 0, out);
                poses.add(out);
                if (Boolean.getBoolean("dbg2") && mode == 1 && poses.size() >= 905 && poses.size() <= 922)
                    System.out.printf("tick %d world %s camera %.1f ms timeUs %.1f x %.4f z %.4f %s%n", poses.size() - 1, worldTick, (camera - t0) / 1000.0, (timeUs - t0) / 1000.0, out[0], out[2], m.debug());
            }
            // turning per tick (head yaw) and moving per tick (x/z)
            int jumps = 0, stops = 0, moving = 0;
            for (int i = 2; i < poses.size() - 1; i++) {
                double v0 = Math.abs(PlayerMotion.wrap((float) (poses.get(i - 1)[3] - poses.get(i - 2)[3])));
                double v1 = Math.abs(PlayerMotion.wrap((float) (poses.get(i)[3] - poses.get(i - 1)[3])));
                double v2 = Math.abs(PlayerMotion.wrap((float) (poses.get(i + 1)[3] - poses.get(i)[3])));
                if (v1 > 0.01) moving++;
                if (v1 > 0.3 && v1 > 2 * v0 && v1 > 2 * v2) {
                    jumps++;
                    if (Boolean.getBoolean("dbg") && jumps < 6) {
                        StringBuilder sb = new StringBuilder("yaw jump at tick " + i + ":");
                        for (int k = Math.max(0, i - 6); k < Math.min(poses.size(), i + 6); k++) sb.append(String.format(" %.2f", poses.get(k)[3]));
                        System.out.println(sb);
                    }
                }
                double s0 = PlayerMotion.wrap((float) (poses.get(i - 1)[3] - poses.get(i - 2)[3]));
                double s2 = PlayerMotion.wrap((float) (poses.get(i + 1)[3] - poses.get(i)[3]));
                if (v1 < 0.001 && v0 > 0.1 && v2 > 0.1 && Math.signum(s0) == Math.signum(s2)) { // a stop, not turning back
                    stops++;
                    if (Boolean.getBoolean("dbg") && mode == 1 && stops < 5) {
                        StringBuilder sb = new StringBuilder("yaw stop at tick " + i + ":");
                        for (int k = Math.max(0, i - 6); k < Math.min(poses.size(), i + 6); k++) sb.append(String.format(" %.2f", poses.get(k)[3]));
                        System.out.println(sb);
                    }
                }
                double p0 = Math.hypot(poses.get(i - 1)[0] - poses.get(i - 2)[0], poses.get(i - 1)[2] - poses.get(i - 2)[2]);
                double p1 = Math.hypot(poses.get(i)[0] - poses.get(i - 1)[0], poses.get(i)[2] - poses.get(i - 1)[2]);
                double p2 = Math.hypot(poses.get(i + 1)[0] - poses.get(i)[0], poses.get(i + 1)[2] - poses.get(i)[2]);
                if (p1 > 0.02 && p1 > 2 * p0 && p1 > 2 * p2) {
                    jumps++;
                    if (Boolean.getBoolean("dbg") && jumps > 200 && jumps < 204) {
                        StringBuilder sb = new StringBuilder("move jump at tick " + i + ":");
                        for (int k = Math.max(1, i - 8); k < Math.min(poses.size(), i + 8); k++)
                            sb.append(String.format(" %.3f", Math.hypot(poses.get(k)[0] - poses.get(k - 1)[0], poses.get(k)[2] - poses.get(k - 1)[2])));
                        System.out.println(sb);
                    }
                }
                double dot = (poses.get(i - 1)[0] - poses.get(i - 2)[0]) * (poses.get(i + 1)[0] - poses.get(i)[0])
                    + (poses.get(i - 1)[2] - poses.get(i - 2)[2]) * (poses.get(i + 1)[2] - poses.get(i)[2]);
                if (p1 < 1e-6 && p0 > 0.01 && p2 > 0.01 && dot > 0) {
                    stops++;
                    if (Boolean.getBoolean("dbg") && mode == 1 && stops < 4) {
                        StringBuilder sb = new StringBuilder("move stop at tick " + i + ":");
                        for (int k = Math.max(1, i - 6); k < Math.min(poses.size(), i + 6); k++)
                            sb.append(String.format(" %.3f", Math.hypot(poses.get(k)[0] - poses.get(k - 1)[0], poses.get(k)[2] - poses.get(k - 1)[2])));
                        System.out.println(sb);
                    }
                }
            }
            System.out.printf("%s speed %.2f, %s: %d game ticks (%d turning), jumps %d, stops %d%n", Path.of(a[0]).getFileName(), speed,
                mode == 0 ? "until 0.9.4" : "now", poses.size(), moving, jumps, stops);
        }
    }
}

package dev.gamerewind.replay;

import dev.gamerewind.format.*;

import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.*;

/**
 * The view of another player on a real recording (0.5.4): plays the recording tick by tick, moves each other
 * player like Minecraft does (3-step gliding towards every new server position) and like the viewer's
 * {@link PlayerMotion} does (between the last and the next position in the file), and prints how far Minecraft's
 * gliding trails behind, the largest jump per tick of both and the turning speed of the head.
 * Usage: MotionSim recording.grw
 */
public class MotionSim {
    record Rec(long t, byte[] b) {}

    public static void main(String[] a) throws Exception {
        List<Rec> recs = new ArrayList<>();
        int self = Integer.MIN_VALUE;
        try (GrwReader r = GrwReader.openLenient(Path.of(a[0]))) {
            RecordCursor c = new RecordCursor();
            int kf = 0;
            for (int i = 0; i < r.segments().size(); i++) {
                c.reset(r.readPayload(i), r.segments().get(i).startUs());
                while (c.next()) {
                    if (c.type() == RecordType.KEYFRAME_BEGIN) { kf = 1; continue; }
                    if (c.type() == RecordType.KEYFRAME_END) { kf = 0; continue; }
                    if (c.type() != RecordType.MC_PACKET || kf > 0) continue;
                    byte[] b = c.copyBytes();
                    if ((b[0] & 0xFF) == 0x01) self = ByteBuffer.wrap(b).getInt(1);
                    recs.add(new Rec(c.timeUs(), b));
                }
            }
        }
        // the other player with the most movement packets
        Map<Integer, Integer> count = new HashMap<>();
        Set<Integer> players = new HashSet<>();
        for (Rec r : recs) {
            int id = r.b[0] & 0xFF;
            if (id == 0x0C) players.add(varInt(r.b, 1));
            if (id >= 0x15 && id <= 0x18) { int e = varInt(r.b, 1); if (players.contains(e) && e != self) count.merge(e, 1, Integer::sum); }
        }
        int target = count.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse(-1);
        System.out.println("== " + Path.of(a[0]).getFileName() + "  target " + target + " (" + count.get(target) + " movement packets)");
        PlayerMotion m = new PlayerMotion();
        int sx = 0, sy = 0, sz = 0; boolean present = false;
        double vx = 0, vy = 0, vz = 0, tx = 0, ty = 0, tz = 0; int steps = 0;
        List<double[]> vanilla = new ArrayList<>(), ours = new ArrayList<>();
        double[] out = new double[5];
        long t0 = recs.get(0).t, tEnd = recs.get(recs.size() - 1).t;
        int i = 0;
        double maxJumpV = 0, maxJumpO = 0, lastYaw = Double.NaN, maxTurn = 0;
        double[] prevO = null, prevV = null;
        for (long t = t0; t <= tEnd; t += 50_000) {
            boolean teleported = false;
            while (i < recs.size() && recs.get(i).t <= t) {
                Rec r = recs.get(i++);
                int id = r.b[0] & 0xFF;
                m.noteApplied(id, r.b, r.t);
                if (id == 0x01 || id == 0x07) { present = false; continue; }
                if (id == 0x0C && varInt(r.b, 1) == target) {
                    int at = 1 + len(r.b, 1) + 16; ByteBuffer bb = ByteBuffer.wrap(r.b);
                    sx = bb.getInt(at); sy = bb.getInt(at + 4); sz = bb.getInt(at + 8);
                    vx = tx = sx / 32.0; vy = ty = sy / 32.0; vz = tz = sz / 32.0; steps = 0; present = true; teleported = true;
                    continue;
                }
                if (id < 0x15 || id > 0x18 || id == 0x16 || varInt(r.b, 1) != target) continue;
                int at = 1 + len(r.b, 1);
                if (id == 0x18) { ByteBuffer bb = ByteBuffer.wrap(r.b); sx = bb.getInt(at); sy = bb.getInt(at + 4); sz = bb.getInt(at + 8); }
                else { sx += r.b[at]; sy += r.b[at + 1]; sz += r.b[at + 2]; }
                tx = sx / 32.0; ty = sy / 32.0; tz = sz / 32.0; steps = 3;
            }
            if (!present) { prevO = prevV = null; continue; }
            if (steps > 0) { vx += (tx - vx) / steps; vy += (ty - vy) / steps; vz += (tz - vz) / steps; steps--; }
            m.begin(target, sx, sy, sz);
            final long now = t;
            for (int k = i; k < recs.size() && recs.get(k).t <= now + PlayerMotion.LOOKAHEAD_US; k++) {
                Rec r = recs.get(k);
                if (!m.visit(RecordType.MC_PACKET, r.t, ByteBuffer.wrap(r.b), 0, r.b.length)) break;
            }
            m.pose(t, 0, 0, out);
            double[] o = {t, out[0], out[1], out[2]}, v = {t, vx, vy, vz};
            if (prevO != null && !teleported) {
                maxJumpO = Math.max(maxJumpO, dist(prevO, o) > 4 ? 0 : dist(prevO, o));
                maxJumpV = Math.max(maxJumpV, dist(prevV, v) > 4 ? 0 : dist(prevV, v));
            }
            if (!Double.isNaN(lastYaw)) maxTurn = Math.max(maxTurn, Math.abs(PlayerMotion.wrap((float) (out[3] - lastYaw))));
            lastYaw = out[3];
            prevO = o; prevV = v;
            ours.add(o); vanilla.add(v);
        }
        // how far behind Minecraft's gliding is: the delay that best matches it to our pose
        double best = Double.MAX_VALUE; int bestMs = 0;
        double[] errAt0 = new double[1];
        for (int d = 0; d <= 300; d += 10) {
            double sum = 0; int n = 0;
            for (int k = 0; k < vanilla.size(); k++) {
                double[] v = vanilla.get(k);
                double[] o = at(ours, v[0] - d * 1000.0);
                if (o == null) continue;
                double e = dist(v, o); if (e > 4) continue;
                sum += e; n++;
            }
            double mean = n == 0 ? Double.MAX_VALUE : sum / n;
            if (d == 0) errAt0[0] = mean;
            if (mean < best) { best = mean; bestMs = d; }
        }
        System.out.printf("  ticks %d; Minecraft's gliding trails the file by ~%d ms (mean distance %.3f blocks at 0 ms, %.3f at %d ms)%n",
            vanilla.size(), bestMs, errAt0[0], best, bestMs);
        System.out.printf("  largest move per tick: gliding %.3f, viewer %.3f blocks; fastest head turn per tick %.1f°%n", maxJumpV, maxJumpO, maxTurn);
    }

    static double[] at(List<double[]> s, double t) {
        int lo = 0, hi = s.size() - 1;
        if (hi < 1 || t < s.get(0)[0] || t > s.get(hi)[0]) return null;
        while (hi - lo > 1) { int mid = (lo + hi) / 2; if (s.get(mid)[0] <= t) lo = mid; else hi = mid; }
        double[] p = s.get(lo), q = s.get(hi); double f = (t - p[0]) / (q[0] - p[0]);
        return new double[] {t, p[1] + (q[1] - p[1]) * f, p[2] + (q[2] - p[2]) * f, p[3] + (q[3] - p[3]) * f};
    }

    static double dist(double[] p, double[] q) {
        double dx = p[1] - q[1], dy = p[2] - q[2], dz = p[3] - q[3];
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    static int varInt(byte[] b, int at) {
        int v = 0;
        for (int k = 0; k < 5 && at + k < b.length; k++) { int c = b[at + k] & 0xFF; v |= (c & 0x7F) << (7 * k); if ((c & 0x80) == 0) break; }
        return v;
    }

    static int len(byte[] b, int at) {
        int n = 1;
        while (at < b.length && (b[at] & 0x80) != 0) { at++; n++; }
        return n;
    }
}

package dev.gamerewind.replay;

import dev.gamerewind.format.*;
import java.nio.file.Path;
import java.util.*;

/** Camera yaw of a player view at 60 fps: old glide (last 100 ms, 200 ms look-ahead) vs new (threshold-aware). */
public class TurnSim {
    static int at;
    static int varInt(byte[] b) { int v = 0; for (int k = 0; k < 5 && at < b.length; k++) { int c = b[at++] & 0xFF; v |= (c & 0x7F) << (7 * k); if ((c & 0x80) == 0) break; } return v; }
    public static void main(String[] a) throws Exception {
        Map<Integer, List<long[]>> heads = new HashMap<>();
        Set<Integer> players = new HashSet<>();
        int kf = 0;
        try (GrwReader r = GrwReader.openLenient(Path.of(a[0]))) {
            RecordCursor c = new RecordCursor();
            for (int i = 0; i < r.segments().size(); i++) {
                c.reset(r.readPayload(i), r.segments().get(i).startUs());
                while (c.next()) {
                    if (c.type() == RecordType.KEYFRAME_BEGIN) { kf = 1; continue; }
                    if (c.type() == RecordType.KEYFRAME_END) { kf = 0; continue; }
                    if (c.type() != RecordType.MC_PACKET || kf > 0) continue;
                    byte[] b = c.copyBytes(); int id = b[0] & 0xFF; at = 1;
                    if (id == 0x0C) players.add(varInt(b));
                    if (id == 0x19) { int e = varInt(b); if (players.contains(e)) heads.computeIfAbsent(e, k -> new ArrayList<>()).add(new long[]{c.timeUs(), b[at]}); }
                }
            }
        }
        int target = heads.entrySet().stream().max(Comparator.comparingInt(e -> e.getValue().size())).get().getKey();
        List<long[]> h = heads.get(target);
        System.out.println("== " + Path.of(a[0]).getFileName() + " player " + target + ", " + h.size() + " head packets");
        for (int mode = 0; mode < 2; mode++) {
            long look = mode == 0 ? 200_000 : PlayerMotion.LOOKAHEAD_US;
            long t0 = h.get(0)[0], t1 = h.get(h.size() - 1)[0];
            double prevTickYaw = Double.NaN, lastV = Double.NaN, jerk = 0, still = 0, moving = 0, prevFrameYaw = Double.NaN;
            int frames = 0;
            List<Double> yawAtTick = new ArrayList<>();
            for (long t = t0; t <= t1; t += 50_000) yawAtTick.add(yaw(h, t, look, mode));
            // unwrap
            for (int i = 1; i < yawAtTick.size(); i++) { double d = PlayerMotion.wrap((float) (yawAtTick.get(i) - yawAtTick.get(i - 1))); yawAtTick.set(i, yawAtTick.get(i - 1) + d); }
            for (int i = 1; i < yawAtTick.size(); i++) {
                for (int f = 0; f < 3; f++) { // 60 fps: 3 frames per tick
                    double y = yawAtTick.get(i - 1) + (yawAtTick.get(i) - yawAtTick.get(i - 1)) * (f / 3.0);
                    if (!Double.isNaN(prevFrameYaw)) {
                        double v = y - prevFrameYaw;
                        if (!Double.isNaN(lastV)) jerk += Math.abs(v - lastV);
                        // a stop in the middle of a turn: no movement this frame, but movement 100 ms before and after
                        lastV = v; frames++;
                    }
                    prevFrameYaw = y;
                }
            }
            // stop-and-go: ticks without turning between turning ticks (both neighbours turn the same way)
            int stops = 0, turningTicks = 0;
            for (int i = 2; i < yawAtTick.size() - 2; i++) {
                double before = yawAtTick.get(i - 1) - yawAtTick.get(i - 2), now = yawAtTick.get(i) - yawAtTick.get(i - 1), after = yawAtTick.get(i + 2) - yawAtTick.get(i + 1);
                if (Math.abs(now) > 0.05) turningTicks++;
                if (Math.abs(now) < 0.05 && Math.abs(before) > 0.5 && Math.abs(after) > 0.5 && Math.signum(before) == Math.signum(after)) stops++;
            }
            System.out.printf("  %s: velocity changes per frame (jerk) %.3f°, stop-and-go ticks %d (of %d turning ticks)%n",
                mode == 0 ? "old" : "new", jerk / frames, stops, turningTicks);
        }
        // flicks: steps >= 10 units after >= 200 ms without a packet: how early does the new glide start moving?
        int flicks = 0; long earliest = 0;
        for (int i = 1; i < h.size(); i++) {
            long gap = h.get(i)[0] - h.get(i - 1)[0];
            int units = Math.abs((byte) (h.get(i)[1] - h.get(i - 1)[1]));
            if (units >= 10 && gap >= 200_000) {
                flicks++;
                double f = PlayerMotion.glide(h.get(i)[0] - 100_001, h.get(i - 1)[0], h.get(i)[0], units);
                if (f > 0) earliest++;
            }
        }
        System.out.println("  flicks (>= 14° after >= 200 ms still): " + flicks + ", started earlier than 100 ms before: " + earliest);
    }

    static double yaw(List<long[]> h, long t, long look, int mode) {
        int i = 0;
        while (i + 1 < h.size() && h.get(i + 1)[0] <= t) i++;
        long[] k = h.get(i);
        double y = PlayerMotion.angle((byte) k[1]);
        if (i + 1 < h.size() && h.get(i + 1)[0] <= t + look) {
            long[] n = h.get(i + 1);
            double f = mode == 0 ? PlayerMotion.fraction(t, k[0], n[0]) : PlayerMotion.glide(t, k[0], n[0], Math.abs((byte) (n[1] - k[1])));
            y = PlayerMotion.lerpAngle((float) y, PlayerMotion.angle((byte) n[1]), f);
        }
        return y;
    }
}

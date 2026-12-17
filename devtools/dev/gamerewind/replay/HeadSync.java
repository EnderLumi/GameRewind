package dev.gamerewind.replay;

import dev.gamerewind.format.*;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.*;

/**
 * 0.9.6 (client: "die Kamera ist immer ungefähr 1/20 Sekunde voraus"): when does another player's view turn compared
 * with that player's head as Minecraft draws it (head yaw: set by the head packet, drawn from the next frame; pitch:
 * glided over 3 ticks like the body) and with the start of their swing? At 1×, frames at 8 points of each tick: the
 * camera as the replay places it (pose at the tick's time, drawn between its last two placements), shifted by
 * -150 … +100 ms, against the drawn head. Only frames where the head turns count. Prints the best shift per file and
 * over all (negative: the camera is ahead). {@code -Ddelay=true}: the camera one tick later, as 0.9.6 shows it
 * ({@link ViewDelay}); {@code -Dskip=id}: leaves out one player (your own body, which your view does not take
 * from here). Usage: dev.gamerewind.replay.HeadSync files…
 */
public class HeadSync {
    static int at;
    static int varInt(byte[] b) { int v = 0; for (int k = 0; k < 5 && at < b.length; k++) { int c = b[at++] & 0xFF; v |= (c & 0x7F) << (7 * k); if ((c & 0x80) == 0) break; } return v; }
    record Rec(long t, byte type, byte[] b) {}
    static final int SHIFTS = 26; // -150 … +100 ms in 10 ms
    static double ang(byte b) { return b * 360.0 / 256.0; }

    public static void main(String[] a) throws Exception {
        double[] allYaw = new double[SHIFTS], allPitch = new double[SHIFTS];
        long allN = 0, allNP = 0;
        double swingLeadSum = 0; long swingN = 0;
        for (String file : a) {
            List<Rec> recs = new ArrayList<>();
            try (GrwReader r = GrwReader.openLenient(Path.of(file))) {
                RecordCursor c = new RecordCursor();
                for (int i = 0; i < r.segments().size(); i++) {
                    c.reset(r.readPayload(i), r.segments().get(i).startUs());
                    while (c.next()) recs.add(new Rec(c.timeUs(), c.type(), c.copyBytes()));
                }
            }
            Map<Integer, Integer> count = new HashMap<>(); Set<Integer> players = new HashSet<>();
            for (Rec r : recs) {
                if (r.type != RecordType.MC_PACKET || r.b.length < 2) continue;
                at = 1; int id = r.b[0] & 0xFF;
                if (id == 0x0C) players.add(varInt(r.b));
                else if (id == 0x19) { int e = varInt(r.b); if (players.contains(e)) count.merge(e, 1, Integer::sum); }
            }
            if (count.isEmpty()) continue;
            // the two players with most head packets (the recorded self has synthesized ones too: skip players whose
            // head packets come every tick exactly … simply take the top 2 and report both)
            List<Integer> targets = count.entrySet().stream().sorted((x, y) -> y.getValue() - x.getValue()).limit(2).map(Map.Entry::getKey).toList();
            for (int target : targets) {
                if (String.valueOf(target).equals(System.getProperty("skip"))) continue; // e.g. your own body
                // 1) play at 1×: per tick the camera pose at T_k and the drawn head (vanilla) state after the tick
                PlayerMotion m = new PlayerMotion();
                ViewDelay delay = new ViewDelay(); // -Ddelay=true: the camera as 0.9.6 places it
                int sx = 0, sy = 0, sz = 0; boolean spawned = false, kf = false, played = false;
                double headYaw = 0, lastHeadYaw = 0, pitch = 0, lastPitch = 0, tPitch = 0; int steps = 0; boolean hasHead = false;
                List<long[]> times = new ArrayList<>(); List<double[]> cam = new ArrayList<>(), head = new ArrayList<>();
                List<Integer> swingTicks = new ArrayList<>();
                int next = 0; long timeUs = recs.get(0).t;
                for (; next < recs.size(); timeUs += 50_000) {
                    boolean swung = false;
                    while (next < recs.size() && recs.get(next).t <= timeUs) {
                        Rec r = recs.get(next++);
                        if (r.type == RecordType.KEYFRAME_BEGIN) { kf = true; continue; }
                        if (r.type == RecordType.KEYFRAME_END) { kf = false; continue; }
                        if (r.type != RecordType.MC_PACKET || kf && played || r.b.length < 2) continue;
                        if (!kf) played = true;
                        int id = r.b[0] & 0xFF; at = 1;
                        if (id == 0x0B) { int e = varInt(r.b); if (e == target && at < r.b.length && r.b[at] == 0) swung = true; continue; }
                        if (id < 0x0C || id > 0x19) continue;
                        int e = varInt(r.b);
                        if (e == target) {
                            ByteBuffer bb = ByteBuffer.wrap(r.b);
                            switch (id) {
                                case 0x0C -> { at += 16; sx = bb.getInt(at); sy = bb.getInt(at + 4); sz = bb.getInt(at + 8);
                                    headYaw = lastHeadYaw = ang(r.b[at + 12]); pitch = lastPitch = tPitch = ang(r.b[at + 13]); steps = 0; spawned = hasHead = true; }
                                case 0x15 -> { sx += r.b[at]; sy += r.b[at + 1]; sz += r.b[at + 2]; tPitch = pitch; steps = 3; }
                                case 0x16 -> { tPitch = ang(r.b[at + 1]); steps = 3; }
                                case 0x17 -> { sx += r.b[at]; sy += r.b[at + 1]; sz += r.b[at + 2]; tPitch = ang(r.b[at + 4]); steps = 3; }
                                case 0x18 -> { sx = bb.getInt(at); sy = bb.getInt(at + 4); sz = bb.getInt(at + 8); tPitch = ang(r.b[at + 13]); steps = 3; }
                                case 0x19 -> headYaw = lastHeadYaw + PlayerMotion.wrap((float) (ang(r.b[at]) - lastHeadYaw));
                                case 0x13 -> spawned = false;
                                default -> { }
                            }
                        }
                        m.noteApplied(id, r.b, r.t);
                    }
                    // the entity's tick: last = current, then the 3-step glide of the pitch (head yaw is set directly)
                    lastHeadYaw = headYaw; lastPitch = pitch;
                    if (steps > 0) { pitch += (tPitch - pitch) / steps; steps--; }
                    if (!spawned || !hasHead) { times.add(new long[]{timeUs, 0}); cam.add(null); head.add(null); continue; }
                    m.begin(target, sx, sy, sz);
                    for (int i = next; i < recs.size() && recs.get(i).t <= timeUs + PlayerMotion.LOOKAHEAD_US; i++) {
                        Rec r = recs.get(i);
                        if (!m.visit(r.type, r.t, ByteBuffer.wrap(r.b), 0, r.b.length)) break;
                    }
                    double[] out = new double[5];
                    m.pose(timeUs, (float) headYaw, (float) pitch, out);
                    if (Boolean.getBoolean("delay")) { delay.add(timeUs, out); delay.at(timeUs, out); }
                    times.add(new long[]{timeUs, 1}); cam.add(out); head.add(new double[]{lastHeadYaw, headYaw, lastPitch, pitch});
                    if (swung) swingTicks.add(cam.size() - 1);
                }
                // 2) frames: tick k's frames show the camera between its placements at k-1 and k, the head between its
                // values before and after tick k. Camera shifted by dt: placements at T+dt (interpolated between ticks)
                double[] sumYaw = new double[SHIFTS], sumPitch = new double[SHIFTS]; long n = 0, np = 0;
                for (int k = 2; k < cam.size() - 4; k++) {
                    if (cam.get(k) == null || cam.get(k - 1) == null || cam.get(k - 2) == null || cam.get(k + 3) == null) continue;
                    double[] h = head.get(k);
                    boolean yawTurns = Math.abs(h[1] - h[0]) > 0.5 || Math.abs(PlayerMotion.wrap((float) (cam.get(k)[3] - cam.get(k - 1)[3]))) > 0.5;
                    boolean pitchTurns = Math.abs(h[3] - h[2]) > 0.3 || Math.abs(cam.get(k)[4] - cam.get(k - 1)[4]) > 0.3;
                    if (!yawTurns && !pitchTurns) continue;
                    for (int f = 0; f < 8; f++) {
                        double p = (f + 0.5) / 8;
                        double hy = h[0] + (h[1] - h[0]) * p, hp = h[2] + (h[3] - h[2]) * p;
                        for (int s = 0; s < SHIFTS; s++) {
                            double dt = (s - 15) * 10_000.0; // µs
                            double[] c0 = camAt(cam, k - 1, dt), c1 = camAt(cam, k, dt);
                            if (c0 == null || c1 == null) continue;
                            double cy = c0[0] + PlayerMotion.wrap((float) (c1[0] - c0[0])) * p, cp = c0[1] + (c1[1] - c0[1]) * p;
                            if (yawTurns) sumYaw[s] += Math.abs(PlayerMotion.wrap((float) (cy - hy)));
                            if (pitchTurns) sumPitch[s] += Math.abs(cp - hp);
                        }
                        if (yawTurns) n++;
                        if (pitchTurns) np++;
                    }
                }
                System.out.printf("%s player %d: %d/%d frames; best shift yaw %+d ms, pitch %+d ms%n", Path.of(file).getFileName(), target, n, np,
                    (argmin(sumYaw) - 15) * 10, (argmin(sumPitch) - 15) * 10);
                for (int s = 0; s < SHIFTS; s++) { allYaw[s] += sumYaw[s]; allPitch[s] += sumPitch[s]; }
                allN += n; allNP += np;
            }
        }
        System.out.println("shift ms: mean |camera - drawn head| yaw / pitch (degrees)");
        for (int s = 0; s < SHIFTS; s += 1) System.out.printf("%+5d: %6.3f %6.3f%n", (s - 15) * 10, allYaw[s] / allN, allPitch[s] / allNP);
        System.out.printf("ALL: best shift yaw %+d ms, pitch %+d ms%n", (argmin(allYaw) - 15) * 10, (argmin(allPitch) - 15) * 10);
    }

    /** Camera placement for tick k shifted by dt µs: interpolated between the ticks' placements. */
    static double[] camAt(List<double[]> cam, int k, double dt) {
        double pos = k + dt / 50_000.0;
        int i = (int) Math.floor(pos);
        double f = pos - i;
        if (i < 0 || i + 1 >= cam.size() || cam.get(i) == null || cam.get(i + 1) == null) return null;
        double[] a = cam.get(i), b = cam.get(i + 1);
        return new double[]{a[3] + PlayerMotion.wrap((float) (b[3] - a[3])) * f, a[4] + (b[4] - a[4]) * f};
    }

    static int argmin(double[] v) { int b = 0; for (int i = 1; i < v.length; i++) if (v[i] < v[b]) b = i; return b; }
}

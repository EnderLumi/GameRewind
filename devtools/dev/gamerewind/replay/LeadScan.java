package dev.gamerewind.replay;

import dev.gamerewind.format.*;
import java.nio.file.Path;
import java.util.*;

/**
 * 0.9.5: does the camera of a player view turn before the player did? For every other player's head yaw (0x19) and
 * pitch (look packets): each step glided as in 0.9.3 ({@link PlayerMotion#glide}) and as now ({@link
 * PlayerMotion#glideSpan} with the steps around it). Counts the player's arm swings (placing, hitting) that fall into
 * the part of a glide that starts more than 100 ms before the step's packet – there the camera already turns while
 * the player still looks at the block – and the "stop and go" ticks of slow turns (the 0.9.3 problem).
 * Usage: dev.gamerewind.replay.LeadScan files…
 */
public class LeadScan {
    static int at;
    static int varInt(byte[] b) { int v = 0; for (int k = 0; k < 5 && at < b.length; k++) { int c = b[at++] & 0xFF; v |= (c & 0x7F) << (7 * k); if ((c & 0x80) == 0) break; } return v; }

    public static void main(String[] a) throws Exception {
        long[] tot = new long[8];
        for (String file : a) {
            Map<Integer, List<long[]>> heads = new HashMap<>(), pitches = new HashMap<>();
            Map<Integer, List<Long>> swings = new HashMap<>();
            Set<Integer> players = new HashSet<>();
            int kf = 0;
            try (GrwReader r = GrwReader.openLenient(Path.of(file))) {
                RecordCursor c = new RecordCursor();
                for (int i = 0; i < r.segments().size(); i++) {
                    c.reset(r.readPayload(i), r.segments().get(i).startUs());
                    while (c.next()) {
                        if (c.type() == RecordType.KEYFRAME_BEGIN) { kf = 1; continue; }
                        if (c.type() == RecordType.KEYFRAME_END) { kf = 0; continue; }
                        if (c.type() != RecordType.MC_PACKET || kf > 0) continue;
                        byte[] b = c.copyBytes(); int id = b[0] & 0xFF; at = 1;
                        long t = c.timeUs();
                        switch (id) {
                            case 0x0C -> { int e = varInt(b); players.add(e); heads.remove(e); pitches.remove(e);
                                if (at + 30 <= b.length) { heads.computeIfAbsent(e, k -> new ArrayList<>()).add(new long[]{t, b[at + 28]});
                                    pitches.computeIfAbsent(e, k -> new ArrayList<>()).add(new long[]{t, b[at + 29]}); } }
                            case 0x19 -> { int e = varInt(b); if (players.contains(e) && at < b.length) heads.computeIfAbsent(e, k -> new ArrayList<>()).add(new long[]{t, b[at]}); }
                            case 0x16 -> { int e = varInt(b); if (players.contains(e) && at + 1 < b.length) pitches.computeIfAbsent(e, k -> new ArrayList<>()).add(new long[]{t, b[at + 1]}); }
                            case 0x17 -> { int e = varInt(b); if (players.contains(e) && at + 4 < b.length) pitches.computeIfAbsent(e, k -> new ArrayList<>()).add(new long[]{t, b[at + 4]}); }
                            case 0x18 -> { int e = varInt(b); if (players.contains(e) && at + 13 < b.length) pitches.computeIfAbsent(e, k -> new ArrayList<>()).add(new long[]{t, b[at + 13]}); }
                            case 0x0B -> { int e = varInt(b); if (players.contains(e) && at < b.length && b[at] == 0) swings.computeIfAbsent(e, k -> new ArrayList<>()).add(t); }
                            default -> { }
                        }
                    }
                }
            }
            long[] sum = new long[8];
            for (int ch = 0; ch < 2; ch++) {
                for (var en : (ch == 0 ? heads : pitches).entrySet()) {
                    // pitch: every look packet is a sample (also with the same pitch – the yaw moved); head: changes only
                    List<long[]> s = ch == 0 ? dedupe(en.getValue()) : en.getValue();
                    List<Long> sw = swings.getOrDefault(en.getKey(), List.of());
                    for (int mode = 0; mode < 2; mode++) {
                        long early = 0, leadSum = 0;
                        for (int i = 1; i < s.size(); i++) {
                            long span = span(s, i, mode);
                            long start = s.get(i)[0] - span, lateStart = s.get(i)[0] - PlayerMotion.CHECK_US;
                            if (s.get(i)[1] == s.get(i - 1)[1]) continue; // no change: nothing glided
                            leadSum += Math.max(0, span - PlayerMotion.CHECK_US);
                            // only where this step begins a movement (not the same way as the step before): a turn
                            // going on while the player places a block is no turning ahead
                            boolean begins = i < 2 || Integer.signum((byte) (s.get(i - 1)[1] - s.get(i - 2)[1]))
                                != Integer.signum((byte) (s.get(i)[1] - s.get(i - 1)[1]));
                            if (begins) for (long w : sw) if (w > start && w < lateStart) early++;
                        }
                        sum[mode * 3] += early;
                        sum[mode * 3 + 1] += leadSum / 1000;
                        sum[mode * 3 + 2] += stops(s, mode);
                    }
                    sum[6] += s.size();
                }
            }
            System.out.printf("%s: %d steps; swings while the camera already began to turn: 0.9.3 %d, now %d; lead beyond 100 ms in sum: 0.9.3 %.1f s, now %.1f s; stop-and-go ticks: 0.9.3 %d, now %d%n",
                Path.of(file).getFileName(), sum[6], sum[0], sum[3], sum[1] / 1000.0, sum[4] / 1000.0, sum[2], sum[5]);
            for (int k = 0; k < 8; k++) tot[k] += sum[k];
        }
        System.out.printf("ALL: %d steps; swings while already turning: 0.9.3 %d, now %d; lead: 0.9.3 %.1f s, now %.1f s; stop-and-go: 0.9.3 %d, now %d%n",
            tot[6], tot[0], tot[3], tot[1] / 1000.0, tot[4] / 1000.0, tot[2], tot[5]);
    }

    /** Same value twice (a move packet repeating the look) is no step. */
    static List<long[]> dedupe(List<long[]> in) {
        List<long[]> out = new ArrayList<>();
        for (long[] x : in) if (out.isEmpty() || out.get(out.size() - 1)[1] != x[1]) out.add(x);
        return out;
    }

    static long span(List<long[]> s, int i, int mode) {
        long last = s.get(i - 1)[0], next = s.get(i)[0];
        int d = (byte) (s.get(i)[1] - s.get(i - 1)[1]);
        double units = Math.abs(d);
        if (mode == 0) return PlayerMotion.oldSpan(last, next, units);
        long prevGap = 0, nextGap = 0; double prevUnits = 0, nextUnits = 0;
        if (i >= 2) { // as PlayerMotion.turn
            int before = (byte) (s.get(i - 1)[1] - s.get(i - 2)[1]);
            if (before != 0 && Integer.signum(before) == Integer.signum(d)) { prevGap = last - s.get(i - 2)[0]; prevUnits = Math.abs(before); }
        }
        if (i + 1 < s.size() && s.get(i + 1)[0] - next <= PlayerMotion.NEXT2_MAX_US) {
            int e = (byte) (s.get(i + 1)[1] - s.get(i)[1]);
            nextGap = s.get(i + 1)[0] - next;
            nextUnits = e == 0 ? 0 : Integer.signum(e) == Integer.signum(d) ? Math.abs(e) : -1;
        }
        return PlayerMotion.glideSpan(last, next, units, prevGap, prevUnits, nextGap, nextUnits);
    }

    /** Ticks without turning between turning ticks in the same direction (20 per second, as Minecraft draws them). */
    static int stops(List<long[]> s, int mode) {
        if (s.size() < 3) return 0;
        long t0 = s.get(0)[0], t1 = s.get(s.size() - 1)[0];
        List<Double> v = new ArrayList<>();
        int j = 0;
        for (long t = t0; t <= t1; t += 50_000) {
            while (j + 1 < s.size() && s.get(j + 1)[0] <= t) j++;
            double y = PlayerMotion.angle((byte) s.get(j)[1]);
            if (j + 1 < s.size()) {
                long span = span(s, j + 1, mode);
                long next = s.get(j + 1)[0];
                double f = next - t >= span ? 0 : 1.0 - (double) (next - t) / span;
                y = PlayerMotion.lerpAngle((float) y, PlayerMotion.angle((byte) s.get(j + 1)[1]), f);
            }
            v.add(y);
        }
        for (int i = 1; i < v.size(); i++) v.set(i, v.get(i - 1) + PlayerMotion.wrap((float) (v.get(i) - v.get(i - 1))));
        int stops = 0;
        for (int i = 2; i < v.size() - 2; i++) {
            double before = v.get(i - 1) - v.get(i - 2), now = v.get(i) - v.get(i - 1), after = v.get(i + 2) - v.get(i + 1);
            if (Math.abs(now) < 0.05 && Math.abs(before) > 0.5 && Math.abs(after) > 0.5 && Math.signum(before) == Math.signum(after)) {
                stops++;
                if (mode == 1 && System.getenv("DBG") != null) {
                    long t = t0 + i * 50_000L;
                    StringBuilder sb = new StringBuilder("stop at " + (t - t0) / 1000 + " ms:");
                    for (int k = 1; k < s.size(); k++) if (Math.abs(s.get(k)[0] - t) < 800_000) sb.append(String.format(" [%+d ms, %d u, span %d]", (s.get(k)[0] - t) / 1000, (byte) (s.get(k)[1] - s.get(k - 1)[1]), span(s, k, 1) / 1000));
                    System.out.println(sb);
                }
            }
        }
        return stops;
    }
}

package dev.gamerewind.replay;

import dev.gamerewind.format.*;
import java.nio.file.Path;
import java.util.*;

/**
 * 0.9.6 (client: "das Zittern in Zeitlupe … sowohl bei anderen Spielern als auch bei mir"): the first-person swing of
 * a player view in slow motion, frame by frame (60 fps), as 0.9.5 drew it and as 0.9.6 does, against the world's own
 * swing (Minecraft's swing of that player drawn with the world's partial tick). The swing comes from the recording's
 * arm-swing packets of the player with most swings, counted like Minecraft (0, 1/6 … 5/6, a new swing in the second
 * half starts anew); the world ticks every 1/speed game ticks ({@link WorldClock}); per game tick the camera takes
 * the body's swing as {@code CameraViews.slowSwing} sets it, per frame it is drawn (0.9.5: with the world's partial
 * tick, 0.9.6: Minecraft's). Prints the frames that are off by more than 2 % of a swing and the backward jumps.
 * Usage: dev.gamerewind.replay.SwingSim [speed] files…
 */
public class SwingSim {
    static int at;
    static int varInt(byte[] b) { int v = 0; for (int k = 0; k < 5 && at < b.length; k++) { int c = b[at++] & 0xFF; v |= (c & 0x7F) << (7 * k); if ((c & 0x80) == 0) break; } return v; }
    record Rec(long t, byte type, byte[] b) {}

    /** Minecraft's swing counter of one body; its two values can be overwritten (slowSwing does). */
    static final class Body {
        boolean swinging; int ticks; float last, now;
        void swingArm() { if (!swinging || ticks >= 3 || ticks < 0) { ticks = -1; swinging = true; } }
        void tick() { last = now; if (swinging) { if (++ticks >= 6) { ticks = 0; swinging = false; } } else ticks = 0; now = ticks / 6f; }
    }

    static float vanilla(float last, float now, float p) { float f = now - last; if (f < 0) f += 1; return last + f * p; }
    static double off(double a, double b) { double d = Math.abs(a - b) % 1.0; return Math.min(d, 1 - d); } // 1 and 0 look the same

    public static void main(String[] a) throws Exception {
        double speed = 0.25; int first = 0;
        try { speed = Double.parseDouble(a[0]); first = 1; } catch (NumberFormatException ignored) { }
        long allFrames = 0, oldOff = 0, newOff = 0, oldBack = 0, newBack = 0, swingFrames = 0;
        for (int fi = first; fi < a.length; fi++) {
            List<Rec> recs = new ArrayList<>();
            try (GrwReader r = GrwReader.openLenient(Path.of(a[fi]))) {
                RecordCursor c = new RecordCursor();
                for (int i = 0; i < r.segments().size(); i++) {
                    c.reset(r.readPayload(i), r.segments().get(i).startUs());
                    while (c.next()) recs.add(new Rec(c.timeUs(), c.type(), c.copyBytes()));
                }
            }
            Map<Integer, Integer> swings = new HashMap<>();
            for (Rec r : recs) {
                if (r.type != RecordType.MC_PACKET || r.b.length < 3 || (r.b[0] & 0xFF) != 0x0B) continue;
                at = 1; int e = varInt(r.b); if (at < r.b.length && r.b[at] == 0) swings.merge(e, 1, Integer::sum);
            }
            if (swings.isEmpty()) continue;
            int target = swings.entrySet().stream().max(Map.Entry.comparingByValue()).get().getKey();
            Body truth = new Body(), old = new Body(), neu = new Body();
            float oWl = 0, oW = 0, nWl = 0, nW = 0; // captured world values (slowSwing)
            WorldClock clock = new WorldClock();
            long timeUs = recs.get(0).t; int next = 0;
            double prevOld = 0, prevNew = 0; boolean hasPrev = false;
            long frames = 0, fOld = 0, fNew = 0, bOld = 0, bNew = 0, sw = 0;
            double frameMs = 1000.0 / 60, nextFrame = 0, gameMs = 0;
            while (next < recs.size()) {
                long before = timeUs;
                timeUs = clock.tick(timeUs, true, false, speed, 50_000_000L);
                if (clock.worldTick()) {
                    while (next < recs.size() && recs.get(next).t <= timeUs) {
                        Rec r = recs.get(next++);
                        if (r.type != RecordType.MC_PACKET || r.b.length < 3 || (r.b[0] & 0xFF) != 0x0B) continue;
                        at = 1; if (varInt(r.b) == target && r.b[at] == 0) { truth.swingArm(); old.swingArm(); neu.swingArm(); }
                    }
                    truth.tick(); old.tick(); neu.tick();
                    oWl = old.last; oW = old.now; nWl = neu.last; nW = neu.now;
                }
                // slowSwing per game tick, 0.9.5 and 0.9.6
                float from = clock.worldPartial(0f, speed), to = clock.worldPartial(1f, speed);
                old.last = oWl + (oW - oWl) * from; old.now = oWl + (oW - oWl) * to;
                neu.last = SlowSwing.at(nWl, nW, from); neu.now = SlowSwing.at(nWl, nW, to);
                // the frames of this game tick
                for (; nextFrame < gameMs + 50; nextFrame += frameMs) {
                    float p = (float) ((nextFrame - gameMs) / 50.0);
                    double ref = vanilla(truth.last, truth.now, clock.worldPartial(p, speed));
                    double vOld = vanilla(old.last, old.now, clock.worldPartial(p, speed)); // drawn a second time with the world's partial
                    double vNew = vanilla(neu.last, neu.now, p);
                    frames++;
                    if (truth.swinging || truth.now > 0 || truth.last > 0) sw++;
                    if (off(vOld, ref) > 0.02) fOld++;
                    if (off(vNew, ref) > 0.02) fNew++;
                    if (hasPrev) {
                        double dOld = vOld - prevOld, dNew = vNew - prevNew;
                        if (dOld < -0.02 && off(vOld, prevOld) > 0.02 && !(prevOld > 0.8 && vOld < 0.2)) bOld++;
                        if (dNew < -0.02 && off(vNew, prevNew) > 0.02 && !(prevNew > 0.8 && vNew < 0.2)) bNew++;
                    }
                    prevOld = vOld; prevNew = vNew; hasPrev = true;
                }
                gameMs += 50;
            }
            System.out.printf("%s (player %d, %d swings): %d frames, %d while swinging | off by >2%%: 0.9.5 %d, 0.9.6 %d | back: 0.9.5 %d, 0.9.6 %d%n",
                Path.of(a[fi]).getFileName(), target, swings.get(target), frames, sw, fOld, fNew, bOld, bNew);
            allFrames += frames; swingFrames += sw; oldOff += fOld; newOff += fNew; oldBack += bOld; newBack += bNew;
        }
        System.out.printf("ALL at %.2fx: %d frames (%d while swinging); off by >2%%: 0.9.5 %d (%.1f %% of the swinging frames), 0.9.6 %d; jumps back: 0.9.5 %d, 0.9.6 %d%n",
            speed, allFrames, swingFrames, oldOff, 100.0 * oldOff / Math.max(1, swingFrames), newOff, oldBack, newBack);
    }
}

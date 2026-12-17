package dev.gamerewind.replay;

import java.util.Locale;

/** Small calculations of the viewer controls (timeline, speed steps, labels); Minecraft-independent. */
public final class ViewerMath {
    private ViewerMath() {}

    /** Replay speeds offered by the buttons and the {@code <}/{@code >} keys. */
    public static final double[] PLAYBACK_SPEEDS = {0.25, 0.5, 1, 2, 4};
    /** Camera speeds (multiples of Minecraft's normal spectator fly speed 0.05; vanilla allows up to 4×). */
    public static final double[] CAMERA_SPEEDS = {0.25, 0.5, 0.75, 1, 1.5, 2, 3, 4};
    public static final float NORMAL_FLY_SPEED = 0.05f;

    /** The next step up ({@code dir > 0}) or down from {@code current}; stays at the ends. */
    public static double step(double[] steps, double current, int dir) {
        int nearest = 0;
        for (int i = 1; i < steps.length; i++) {
            if (Math.abs(steps[i] - current) < Math.abs(steps[nearest] - current)) nearest = i;
        }
        // a value between two steps first snaps to the step in the requested direction
        if (dir > 0 && steps[nearest] > current + 1e-9 || dir < 0 && steps[nearest] < current - 1e-9) return steps[nearest];
        int i = Math.max(0, Math.min(steps.length - 1, nearest + Integer.signum(dir)));
        return steps[i];
    }

    /** Timeline position (µs from the start) for a mouse x on a bar from {@code left} to {@code right}. */
    public static long positionAt(int mouseX, int left, int right, long durationUs) {
        if (right <= left || durationUs <= 0) return 0;
        double f = (mouseX - left) / (double) (right - left);
        return Math.round(Math.max(0, Math.min(1, f)) * durationUs);
    }

    /** X of a timeline position on the bar. */
    public static int xFor(long positionUs, long durationUs, int left, int right) {
        if (durationUs <= 0) return left;
        double f = Math.max(0, Math.min(1, positionUs / (double) durationUs));
        return left + (int) Math.round(f * (right - left));
    }

    public static int percent(long positionUs, long durationUs) {
        if (durationUs <= 0) return 0;
        return (int) Math.max(0, Math.min(100, positionUs * 100 / durationUs));
    }

    /** {@code 1:05}, {@code 12:34}, {@code 1:02:03}. */
    public static String clock(long us) {
        long s = Math.max(0, us / 1_000_000);
        return s >= 3600 ? String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
            : String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60);
    }

    /**
     * The next point of the grid {@code originUs + n·tickUs} after ({@code direction} 1) or before (−1) {@code timeUs};
     * a time on the grid moves one step (0.9.1, tick steps without a recorded tick near).
     */
    public static long nextGridTick(long timeUs, long originUs, long tickUs, int direction) {
        long rel = timeUs - originUs;
        long below = Math.floorDiv(rel, tickUs) * tickUs;
        if (direction > 0) return originUs + below + tickUs;
        return originUs + (below == rel ? below - tickUs : below);
    }

    /** {@code 0.25×}, {@code 1×}, {@code 1.5×}. */
    public static String factor(double v) {
        String s = String.format(Locale.ROOT, "%.2f", v);
        while (s.contains(".") && (s.endsWith("0") || s.endsWith("."))) s = s.substring(0, s.length() - 1);
        return s + "×";
    }

    /** Long lines in the recordings overview (0.9.8): speed and the pause at each end. */
    public static final double MARQUEE_PX_PER_S = 20.0;
    public static final long MARQUEE_PAUSE_MS = 1500;

    /**
     * How far a line that is {@code overflow} GUI pixels too long is moved to the left after {@code elapsedMs}
     * (0.9.8, client: "dass der Name, wenn er zu lang ist, immer so nach links und wieder zurück nach rechts scrollt,
     * so mäßig ganz langsam hin und her bouncen"): it waits at its start, goes slowly to its end, waits there and goes
     * back – and again. 0 for a line that fits.
     */
    public static double marqueeOffset(int overflow, long elapsedMs) {
        if (overflow <= 0) return 0;
        long travel = Math.round(overflow * 1000.0 / MARQUEE_PX_PER_S);
        long cycle = 2 * (MARQUEE_PAUSE_MS + travel);
        long t = Math.floorMod(elapsedMs, cycle);
        if (t < MARQUEE_PAUSE_MS) return 0;                                   // waiting at the start
        t -= MARQUEE_PAUSE_MS;
        if (t < travel) return overflow * (double) t / travel;              // going to the end
        t -= travel;
        if (t < MARQUEE_PAUSE_MS) return overflow;                          // waiting at the end
        t -= MARQUEE_PAUSE_MS;
        return overflow * (1.0 - (double) t / travel);                      // coming back
    }
}

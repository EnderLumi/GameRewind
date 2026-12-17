package dev.gamerewind.export;

/**
 * Fixed time steps for the video export (spec 11, "offline rendering with a fixed time step"): video frame
 * {@code i} shows the replay at {@code i / fps} seconds after the start, no matter how long the frame took to draw.
 * Minecraft runs 20 ticks per replay second; between ticks it draws with a partial tick. Frame {@code i} therefore
 * comes after {@code floor(i · 20 / fps)} ticks and is drawn at the remainder as partial tick (60 fps: 0, ⅓, ⅔ …).
 * Exact in integers, so a long video never drifts. Minecraft-independent.
 */
public final class FrameClock {
    public static final int TICKS_PER_SECOND = 20;
    public static final long TICK_US = 1_000_000L / TICKS_PER_SECOND;

    private final long startUs;
    private final int fps;
    private final int frames;

    /** {@code startUs}/{@code endUs}: the replay range in µs; at least one frame. */
    public FrameClock(long startUs, long endUs, int fps) {
        if (fps <= 0) throw new IllegalArgumentException("fps " + fps);
        this.startUs = startUs;
        this.fps = fps;
        long span = Math.max(0, endUs - startUs);
        this.frames = (int) Math.max(1, Math.min(Integer.MAX_VALUE, span * fps / 1_000_000L));
    }

    public int frames() {
        return frames;
    }

    public int fps() {
        return fps;
    }

    /** Replay time frame {@code i} shows. */
    public long replayUs(int frame) {
        return startUs + frame * 1_000_000L / fps;
    }

    /** Ticks that have run when frame {@code i} is drawn. */
    public long ticksBefore(int frame) {
        return (long) frame * TICKS_PER_SECOND / fps;
    }

    /** Ticks to run right before drawing frame {@code i} (the first frame: none). */
    public int ticksThisFrame(int frame) {
        if (frame <= 0) return 0;
        return (int) (ticksBefore(frame) - ticksBefore(frame - 1));
    }

    /** Partial tick frame {@code i} is drawn at, 0 ≤ p < 1. */
    public float partialTick(int frame) {
        return (float) (((long) frame * TICKS_PER_SECOND) % fps) / fps;
    }

    /** Length of the video in µs. */
    public long videoUs() {
        return frames * 1_000_000L / fps;
    }
}

package dev.gamerewind.replay;

/**
 * The replay's clock per game tick (0.9.1). At 1× and faster the replay time advances with real time × speed (in the
 * video export by exactly one tick per game tick). In slow motion (below 1×) the replay's world gets a tick only every
 * 1/speed game ticks: {@code acc} grows by the speed each game tick, and when it reaches 1 the world ticks and the
 * replay time advances by 50 ms (one tick of the recording) – client: "Zeitlupe über Spieluhr".
 *
 * <p>Drawing in slow motion: the world with {@link #worldPartial} (how far it is between its last and next tick), the
 * camera with Minecraft's partial tick between its placements at {@link #cameraTimeUs} – both show the same moment
 * (tested). Minecraft-independent.
 */
final class WorldClock {
    static final long TICK_US = dev.gamerewind.export.FrameClock.TICK_US;

    private boolean slow;
    private boolean worldTick = true;
    private double acc;

    /**
     * One game tick. Returns the new replay time from {@code timeUs}: {@code playing}, {@code fixedStep} (export),
     * {@code speed}, {@code elapsedNanos} of real time since the last game tick.
     */
    long tick(long timeUs, boolean playing, boolean fixedStep, double speed, long elapsedNanos) {
        if (playing && !fixedStep && speed < 1.0) {
            if (!slow) acc = 0;
            slow = true;
            acc += speed;
            worldTick = acc >= 1.0 - 1e-9;
            if (worldTick) {
                acc = Math.max(0, acc - 1.0);
                return timeUs + TICK_US;
            }
            return timeUs;
        }
        slow = false;
        worldTick = true;
        if (!playing) return timeUs;
        return timeUs + (fixedStep ? TICK_US : (long) (elapsedNanos * speed / 1000.0));
    }

    boolean slow() {
        return slow;
    }

    /** The world ticks in this game tick (always outside slow motion). */
    boolean worldTick() {
        return worldTick;
    }

    float worldPartial(float gamePartial, double speed) {
        if (!slow) return gamePartial;
        return (float) Math.max(0.0, Math.min(1.0, acc + gamePartial * speed));
    }

    long cameraTimeUs(long timeUs, double speed) {
        if (!slow) return timeUs;
        return timeUs + Math.round((acc + speed - 1.0) * TICK_US);
    }
}

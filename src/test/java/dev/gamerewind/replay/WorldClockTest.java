package dev.gamerewind.replay;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class WorldClockTest {
    private static final long TICK = WorldClock.TICK_US;

    @Test
    void slowMotionTicksTheWorldEveryOneOverSpeedGameTicks() {
        for (double speed : new double[] {0.25, 0.5}) {
            WorldClock c = new WorldClock();
            long t = 0;
            int worldTicks = 0;
            int gameTicks = (int) Math.round(40 / speed);
            for (int k = 0; k < gameTicks; k++) {
                long before = t;
                t = c.tick(t, true, false, speed, 50_000_000L);
                assertTrue(c.slow());
                if (c.worldTick()) {
                    worldTicks++;
                    assertEquals(before + TICK, t);
                } else {
                    assertEquals(before, t);
                }
            }
            assertEquals(40, worldTicks, "speed " + speed);
            assertEquals(40 * TICK, t);
        }
    }

    /**
     * What is drawn must be one moment: the world at {@code T − 50 ms + w·50 ms} (Minecraft draws an entity between
     * its last two ticks), the camera between its last two placements with Minecraft's partial tick.
     */
    @Test
    void worldAndCameraShowTheSameMoment() {
        for (double speed : new double[] {0.25, 0.5}) {
            WorldClock c = new WorldClock();
            long t = 1_000_000;
            long prevCamera = Long.MIN_VALUE;
            double lastWorld = Double.NaN;
            for (int k = 0; k < 64; k++) {
                t = c.tick(t, true, false, speed, 50_000_000L);
                long camera = c.cameraTimeUs(t, speed);
                if (prevCamera != Long.MIN_VALUE) {
                    for (float p : new float[] {0f, 0.25f, 0.5f, 0.75f, 0.999f}) {
                        double world = t - TICK + c.worldPartial(p, speed) * TICK;
                        double cam = prevCamera + p * (camera - prevCamera);
                        assertEquals(world, cam, 2.0, "speed " + speed + " tick " + k + " p " + p);
                        if (!Double.isNaN(lastWorld)) assertTrue(world >= lastWorld - 1, "time never runs back");
                        lastWorld = world;
                    }
                }
                prevCamera = camera;
            }
        }
    }

    @Test
    void normalSpeedPauseAndExportAreUnchanged() {
        WorldClock c = new WorldClock();
        assertEquals(1_000 + 25_000, c.tick(1_000, true, false, 1.0, 25_000_000L)); // real time
        assertFalse(c.slow());
        assertTrue(c.worldTick());
        assertEquals(0.4f, c.worldPartial(0.4f, 1.0));
        assertEquals(1_000 + 100_000, c.tick(1_000, true, false, 4.0, 25_000_000L));
        assertEquals(1_000, c.tick(1_000, false, false, 0.25, 25_000_000L)); // paused: no slow motion, world ticks
        assertFalse(c.slow());
        assertTrue(c.worldTick());
        assertEquals(1_000 + TICK, c.tick(1_000, true, true, 0.25, 99_000_000L)); // export: one tick per game tick
        assertFalse(c.slow());
    }
}

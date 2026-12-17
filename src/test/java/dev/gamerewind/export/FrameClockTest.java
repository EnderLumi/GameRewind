package dev.gamerewind.export;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** M8: fixed time steps – every frame shows the right replay time, ticks and partial ticks add up exactly. */
class FrameClockTest {
    @Test
    void thirtyFramesPerSecond() {
        FrameClock c = new FrameClock(5_000_000, 15_000_000, 30); // 10 s
        assertEquals(300, c.frames());
        assertEquals(5_000_000, c.replayUs(0));
        assertEquals(5_033_333, c.replayUs(1));
        assertEquals(0, c.ticksThisFrame(0));
        // 20 ticks per 30 frames: 0,1,1,0,1,1,… (2 ticks every 3 frames)
        int[] expected = {0, 0, 1, 1, 0, 1, 1};
        for (int i = 1; i < expected.length; i++) assertEquals(expected[i], c.ticksThisFrame(i), "frame " + i);
        assertEquals(0f, c.partialTick(0));
        assertEquals(2f / 3f, c.partialTick(1), 1e-6);
        assertEquals(1f / 3f, c.partialTick(2), 1e-6);
        assertEquals(0f, c.partialTick(3), 1e-6);
    }

    @Test
    void sixtyFramesPerSecondAndNoDriftOverAnHour() {
        FrameClock c = new FrameClock(0, 3_600_000_000L, 60);
        assertEquals(216_000, c.frames());
        long ticks = 0;
        for (int i = 0; i < c.frames(); i++) {
            ticks += c.ticksThisFrame(i);
            assertEquals(c.ticksBefore(i), ticks);
            float p = c.partialTick(i);
            assertTrue(p >= 0 && p < 1);
            // the frame's time = ticks + partial tick, to the microsecond
            long shown = Math.round((ticks + (double) p) * FrameClock.TICK_US);
            assertTrue(Math.abs(shown - c.replayUs(i)) <= 1, "frame " + i);
        }
        assertEquals(71_999, ticks); // one hour = 72 000 ticks; the last frame is 1/60 s before the end
        assertEquals(3_600_000_000L, c.videoUs());
    }

    @Test
    void aVeryShortRangeStillGivesAFrame() {
        assertEquals(1, new FrameClock(100, 100, 30).frames());
        assertEquals(1, new FrameClock(100, 50, 60).frames());
        assertThrows(IllegalArgumentException.class, () -> new FrameClock(0, 1, 0));
    }
}

package dev.gamerewind.replay;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ViewerMathTest {
    @Test
    void speedStepsStopAtTheEnds() {
        double[] s = ViewerMath.PLAYBACK_SPEEDS;
        assertEquals(2.0, ViewerMath.step(s, 1, 1), 0);
        assertEquals(0.5, ViewerMath.step(s, 1, -1), 0);
        assertEquals(4.0, ViewerMath.step(s, 4, 1), 0);
        assertEquals(0.25, ViewerMath.step(s, 0.25, -1), 0);
        // the camera speed can also come from Minecraft's mouse wheel: in-between values snap in the right direction
        double[] c = ViewerMath.CAMERA_SPEEDS;
        assertEquals(1.5, ViewerMath.step(c, 1.1, 1), 0);
        assertEquals(1.0, ViewerMath.step(c, 1.1, -1), 0);
        assertEquals(1.0, ViewerMath.step(c, 1.4, -1), 0, "down from 1.4 is the next lower step");
    }

    @Test
    void timelineMapsBothWays() {
        long d = 120_000_000;
        assertEquals(0, ViewerMath.positionAt(0, 10, 110, d));
        assertEquals(d, ViewerMath.positionAt(500, 10, 110, d));
        assertEquals(d / 2, ViewerMath.positionAt(60, 10, 110, d));
        assertEquals(60, ViewerMath.xFor(d / 2, d, 10, 110));
        assertEquals(10, ViewerMath.xFor(-5, d, 10, 110));
        assertEquals(50, ViewerMath.percent(d / 2, d));
        assertEquals(0, ViewerMath.percent(5, 0));
    }

    @Test
    void labels() {
        assertEquals("0:00", ViewerMath.clock(0));
        assertEquals("1:05", ViewerMath.clock(65_000_000));
        assertEquals("1:02:03", ViewerMath.clock(3723_000_000L));
        assertEquals("1×", ViewerMath.factor(1));
        assertEquals("0.25×", ViewerMath.factor(0.25));
        assertEquals("1.5×", ViewerMath.factor(1.5));
    }

    @Test
    void tickStepsLandOnTheGrid() {
        long origin = 1_000_000;
        // off the grid: forward to the next point, back to the one below
        assertEquals(1_350_000, ViewerMath.nextGridTick(1_337_000, origin, 50_000, 1));
        assertEquals(1_300_000, ViewerMath.nextGridTick(1_337_000, origin, 50_000, -1));
        // on the grid: one whole tick
        assertEquals(1_400_000, ViewerMath.nextGridTick(1_350_000, origin, 50_000, 1));
        assertEquals(1_300_000, ViewerMath.nextGridTick(1_350_000, origin, 50_000, -1));
        // before the origin (negative offsets) still on the same grid
        assertEquals(950_000, ViewerMath.nextGridTick(980_000, origin, 50_000, -1));
    }

    /** A line 40 px too long: waits 1.5 s, 2 s to its end, waits 1.5 s, 2 s back, again (0.9.8). */
    @Test
    void longLinesGoSlowlyToTheirEndAndBack() {
        assertEquals(0, ViewerMath.marqueeOffset(0, 5_000), 1e-9, "a line that fits stays");
        assertEquals(0, ViewerMath.marqueeOffset(-10, 5_000), 1e-9);
        int over = 40; // 20 px/s → 2 s each way
        assertEquals(0, ViewerMath.marqueeOffset(over, 0), 1e-9);
        assertEquals(0, ViewerMath.marqueeOffset(over, 1_499), 1e-9);
        assertEquals(20, ViewerMath.marqueeOffset(over, 2_500), 1e-9);
        assertEquals(40, ViewerMath.marqueeOffset(over, 3_500), 1e-9);
        assertEquals(40, ViewerMath.marqueeOffset(over, 4_999), 1e-9);
        assertEquals(20, ViewerMath.marqueeOffset(over, 6_000), 1e-9);
        assertEquals(0, ViewerMath.marqueeOffset(over, 7_000), 1e-9);
        assertEquals(10, ViewerMath.marqueeOffset(over, 7_000 + 2_000), 1e-9, "and again");
        double last = 0; // no jumps
        for (long t = 0; t < 20_000; t += 16) {
            double now = ViewerMath.marqueeOffset(over, t);
            assertTrue(Math.abs(now - last) <= 0.5, "t " + t);
            assertTrue(now >= 0 && now <= over);
            last = now;
        }
    }
}

package dev.gamerewind.replay;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ViewDelayTest {
    private static double[] pose(double x, double yaw) {
        return new double[] {x, 64, -x, yaw, x / 10};
    }

    @Test
    void showsThePoseOfOneTickAgo() {
        for (long step : new long[] {50_000L, 25_000L, 12_500L, 200_000L}) { // 1×, 0.5×, 0.25×, 4×
            ViewDelay d = new ViewDelay();
            double[] out = new double[5];
            for (long t = 0; t <= 2_000_000L; t += step) {
                double x = t / 100_000.0; // 0.5 blocks per tick
                d.add(t, pose(x, x * 3));
                assertTrue(d.at(t, out));
                if (t >= ViewDelay.DELAY_US + step) {
                    double then = (t - ViewDelay.DELAY_US) / 100_000.0;
                    assertEquals(then, out[0], 1e-9, "step " + step + " t " + t);
                    assertEquals(-then, out[2], 1e-9);
                    assertEquals(then * 3, out[3], 1e-9);
                    assertEquals(then / 10, out[4], 1e-9);
                }
            }
        }
    }

    @Test
    void startsWhereItIsAndWaitsForTheHistory() {
        ViewDelay d = new ViewDelay();
        double[] out = new double[5];
        assertFalse(d.at(0, out));
        assertTrue(d.isEmpty());
        d.add(1_000_000L, pose(5, 0));
        assertFalse(d.isEmpty());
        assertTrue(d.at(1_000_000L, out));
        assertEquals(5, out[0], 1e-9);
        d.add(1_025_000L, pose(6, 0));
        d.at(1_025_000L, out);
        assertEquals(5, out[0], 1e-9, "nothing older than the first pose: it stays there");
        d.add(1_075_000L, pose(8, 0));
        d.at(1_075_000L, out);
        assertEquals(6, out[0], 1e-9);
    }

    @Test
    void turnsTheShortWayAcross180Degrees() {
        ViewDelay d = new ViewDelay();
        double[] out = new double[5];
        d.add(0, pose(0, 170));
        d.add(50_000L, pose(0, -170)); // 20° further, not 340° back
        d.add(100_000L, pose(0, -150));
        d.at(75_000L, out);
        assertEquals(180, out[3], 1e-6);
    }

    @Test
    void aTeleportIsNotGlided() {
        ViewDelay d = new ViewDelay();
        double[] out = new double[5];
        d.add(0, pose(0, 0));
        d.add(50_000L, pose(100, 0));
        d.add(100_000L, pose(100.5, 0));
        d.at(75_000L, out);
        assertEquals(0, out[0], 1e-9, "still before the teleport");
        d.at(100_000L, out);
        assertEquals(100, out[0], 1e-9);
    }

    @Test
    void timeGoingBackStartsAnewAndPausedReplacesTheLastPose() {
        ViewDelay d = new ViewDelay();
        double[] out = new double[5];
        d.add(1_000_000L, pose(1, 0));
        d.add(1_050_000L, pose(2, 0));
        d.add(1_050_000L, pose(3, 0)); // paused: the same time again
        d.add(1_100_000L, pose(4, 0));
        d.at(1_150_000L, out);
        assertEquals(4, out[0], 1e-9);
        d.at(1_125_000L, out);
        assertEquals(3.5, out[0], 1e-9);
        d.add(500_000L, pose(9, 0)); // a jump back
        d.at(500_000L, out);
        assertEquals(9, out[0], 1e-9);
        d.add(5_000_000L, pose(20, 0)); // a jump forward
        d.at(5_000_000L, out);
        assertEquals(20, out[0], 1e-9);
    }
}

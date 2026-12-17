package dev.gamerewind.replay;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PickMathTest {
    private static final double[] EYE = {0, 64, 0};

    @Test
    void centreOfTheScreenLooksStraightAhead() {
        // yaw 0 = +Z (south), yaw 90 = −X (west), pitch 90 = down
        assertArrayEquals(new double[] {0, 0, 1}, new PickMath(EYE, 0, 0, 70, 16 / 9.0).ray(0.5, 0.5), 1e-9);
        assertArrayEquals(new double[] {-1, 0, 0}, new PickMath(EYE, 90, 0, 70, 16 / 9.0).ray(0.5, 0.5), 1e-9);
        assertArrayEquals(new double[] {0, -1, 0}, new PickMath(EYE, 0, 90, 70, 16 / 9.0).ray(0.5, 0.5), 1e-6);
    }

    @Test
    void rightEdgeOfTheScreenIsToTheRight() {
        // looking south (+Z), "right" is west (−X); at the right edge the ray leans by half the horizontal FOV
        PickMath m = new PickMath(EYE, 0, 0, 90, 1.0);
        double[] r = m.ray(1.0, 0.5);
        assertEquals(-Math.sqrt(0.5), r[0], 1e-9);
        assertEquals(Math.sqrt(0.5), r[2], 1e-9);
        double[] top = m.ray(0.5, 0.0);
        assertTrue(top[1] > 0.7, "top of the screen points up");
    }

    @Test
    void projectIsTheInverseOfRay() {
        PickMath m = new PickMath(EYE, 37, -12, 70, 16 / 9.0);
        double[] d = m.ray(0.8, 0.3);
        double[] s = m.project(EYE[0] + d[0] * 20, EYE[1] + d[1] * 20, EYE[2] + d[2] * 20);
        assertArrayEquals(new double[] {0.8, 0.3}, s, 1e-9);
        assertNull(m.project(EYE[0] - d[0] * 5, EYE[1] - d[1] * 5, EYE[2] - d[2] * 5), "behind the camera");
    }

    @Test
    void hitsAPlayerInFrontAndMissesBesideIt() {
        PickMath m = new PickMath(EYE, 0, 0, 70, 16 / 9.0);
        double[] ahead = m.ray(0.5, 0.5);
        // player 10 blocks south, feet at y 63 (eyes of the camera at 64)
        double t = m.hit(ahead, -0.3, 63, 9.7, 0.3, 64.8, 10.3);
        assertEquals(9.7, t, 1e-9);
        assertEquals(-1, m.hit(ahead, 2, 63, 9.7, 2.6, 64.8, 10.3), 1e-9);
        assertEquals(-1, m.hit(ahead, -0.3, 63, -10.3, 0.3, 64.8, -9.7), 1e-9, "behind");
    }
}

package dev.gamerewind.replay;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SlowSwingTest {
    /** Minecraft's swing counter of one body (0, 1/6 … 5/6); slowSwing overwrites its two values between ticks. */
    private static final class Body {
        boolean swinging;
        int ticks;
        float last, now;

        void swingArm() {
            if (!swinging || ticks >= 3 || ticks < 0) {
                ticks = -1;
                swinging = true;
            }
        }

        void tick() {
            last = now;
            if (swinging) {
                if (++ticks >= 6) {
                    ticks = 0;
                    swinging = false;
                }
            } else {
                ticks = 0;
            }
            now = ticks / 6f;
        }
    }

    /** Minecraft's {@code getAttackAnimationProgress}. */
    private static float minecraft(float last, float now, float partial) {
        float step = now - last;
        if (step < 0) step += 1;
        return last + step * partial;
    }

    /** 1 and 0 are drawn the same. */
    private static double off(double a, double b) {
        double d = Math.abs(a - b) % 1.0;
        return Math.min(d, 1 - d);
    }

    @Test
    void goesOnPastTheEndOfASwingLikeMinecraft() {
        assertEquals(0.75f, SlowSwing.at(4 / 6f, 5 / 6f, 0.5f), 1e-6);
        assertEquals(11 / 12f, SlowSwing.at(5 / 6f, 0f, 0.5f), 1e-6, "5/6 → 0 is 5/6 → 1, not back");
        assertEquals(0f, SlowSwing.at(5 / 6f, 0f, 1f), 1e-6, "1 is kept as 0");
        assertEquals(0.75f, SlowSwing.at(0.5f, 0f, 0.5f), 1e-6, "a swing started anew in its second half");
    }

    /**
     * The client's "Zittern in Zeitlupe": per game tick the camera takes the viewed body's swing as slowSwing sets it
     * (from the world's partial tick at this game tick and the next), per frame Minecraft draws it with its own
     * partial tick. That must be the world's swing drawn with the world's partial tick, every frame. Until 0.9.5 the
     * hand drew these values with the world's partial tick a second time (and slowSwing went back at a swing's end).
     */
    @Test
    void theFirstPersonSwingRunsLikeTheWorldsInSlowMotion() {
        for (double speed : new double[] {0.25, 0.5}) {
            WorldClock clock = new WorldClock();
            Body truth = new Body(), body = new Body(), old = new Body();
            float worldLast = 0, world = 0, oldLast = 0, oldNow = 0;
            long t = 0;
            double worst = 0, oldWorst = 0;
            int backwards = 0, oldBackwards = 0;
            double prev = 0, oldPrev = 0;
            boolean hasPrev = false;
            for (int k = 0; k < 400; k++) {
                t = clock.tick(t, true, false, speed, 50_000_000L);
                if (clock.worldTick()) {
                    int worldTick = (int) (t / WorldClock.TICK_US);
                    // swings now and then, some started anew in their second half
                    if (worldTick % 9 == 0 || worldTick % 23 == 4) {
                        truth.swingArm();
                        body.swingArm();
                        old.swingArm();
                    }
                    truth.tick();
                    body.tick();
                    old.tick();
                    worldLast = body.last;
                    world = body.now;
                    oldLast = old.last;
                    oldNow = old.now;
                }
                float from = clock.worldPartial(0f, speed), to = clock.worldPartial(1f, speed);
                body.last = SlowSwing.at(worldLast, world, from); // CameraViews.slowSwing, the camera copies these
                body.now = SlowSwing.at(worldLast, world, to);
                old.last = oldLast + (oldNow - oldLast) * from; // 0.9.5
                old.now = oldLast + (oldNow - oldLast) * to;
                for (float p = 0f; p < 1f; p += 0.125f) {
                    double want = minecraft(truth.last, truth.now, clock.worldPartial(p, speed));
                    double drawn = minecraft(body.last, body.now, p);
                    double oldDrawn = minecraft(old.last, old.now, clock.worldPartial(p, speed));
                    worst = Math.max(worst, off(drawn, want));
                    oldWorst = Math.max(oldWorst, off(oldDrawn, want));
                    if (hasPrev && drawn < prev - 1e-4 && !(prev > 0.8 && drawn < 0.2)) backwards++;
                    if (hasPrev && oldDrawn < oldPrev - 1e-4 && !(oldPrev > 0.8 && oldDrawn < 0.2)) oldBackwards++;
                    prev = drawn;
                    oldPrev = oldDrawn;
                    hasPrev = true;
                }
            }
            assertTrue(worst < 1e-5, "speed " + speed + ": off by " + worst);
            assertEquals(0, backwards, "speed " + speed);
            assertTrue(oldWorst > 0.1 && oldBackwards > 10, "0.9.5 jumped: " + oldWorst + ", " + oldBackwards);
        }
    }
}

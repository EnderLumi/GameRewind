package dev.gamerewind.replay;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BodyAnimationTest {
    /** Walking north (−z in Minecraft = yaw 180) at sprint speed, head facing the way. */
    @Test
    void walkingSwingsTheLegsAndTurnsTheBodyThatWay() {
        BodyAnimation b = new BodyAnimation();
        b.step(0, 0, 90f, 0f, false, 1); // start, body faces 90
        for (int i = 1; i <= 40; i++) b.step(0, -0.28 * i, 180f, 0f, false, 1);
        assertTrue(b.limbSpeed > 0.95f, "legs swing fully: " + b.limbSpeed);
        assertTrue(b.limbProgress > 30f);
        assertEquals(180f, b.bodyYaw, 1f, "body turned to the walking direction");
    }

    @Test
    void standingStillTheLegsCalmDownAndTheBodyStaysWithin75DegreesOfTheHead() {
        BodyAnimation b = new BodyAnimation();
        b.step(0, 0, 0f, 0f, false, 1);
        for (int i = 1; i <= 10; i++) b.step(0, 0.25 * i, 0f, 0f, false, 1);
        double x = 0, z = 2.5;
        for (int i = 0; i < 40; i++) b.step(x, z, 120f, 10f, false, 1); // stands and turns the head far round
        assertTrue(b.limbSpeed < 0.01f);
        assertTrue(Math.abs(BodyAnimation.wrap(120f - b.bodyYaw)) <= 75f + 1e-3, "body " + b.bodyYaw);
        assertEquals(10f, b.pitch, 1e-6);
    }

    @Test
    void swingingTurnsTheBodyToTheHead() {
        BodyAnimation b = new BodyAnimation();
        b.step(0, 0, 0f, 0f, false, 1);
        for (int i = 0; i < 5; i++) b.step(0, 0, 60f, 0f, false, 1);
        float before = Math.abs(BodyAnimation.wrap(60f - b.bodyYaw));
        for (int i = 0; i < 10; i++) b.step(0, 0, 60f, 0f, true, 1);
        assertTrue(Math.abs(BodyAnimation.wrap(60f - b.bodyYaw)) < before);
        assertTrue(Math.abs(BodyAnimation.wrap(60f - b.bodyYaw)) < 3f);
    }

    @Test
    void slowMotionStepsAddUpToAboutOneTick() {
        BodyAnimation whole = new BodyAnimation(), quarters = new BodyAnimation();
        whole.step(0, 0, 0f, 0f, false, 1);
        quarters.step(0, 0, 0f, 0f, false, 1);
        for (int t = 1; t <= 20; t++) {
            whole.step(0, 0.2 * t, 0f, 0f, false, 1);
            for (int q = 1; q <= 4; q++) quarters.step(0, 0.2 * (t - 1) + 0.05 * q, 0f, 0f, false, 0.25);
        }
        assertEquals(whole.limbSpeed, quarters.limbSpeed, 0.02f);
        assertEquals(whole.limbProgress, quarters.limbProgress, 0.3f);
    }

    @Test
    void pausedHoldsEverything() {
        BodyAnimation b = new BodyAnimation();
        b.step(0, 0, 0f, 0f, false, 1);
        b.step(0, 0.2, 30f, 5f, false, 1);
        b.hold();
        assertEquals(b.bodyYaw, b.lastBodyYaw);
        assertEquals(b.headYaw, b.lastHeadYaw);
        assertEquals(b.limbSpeed, b.lastLimbSpeed);
    }
}

package dev.gamerewind.replay;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CameraFollowTest {
    private static final double R = CameraFollow.DEFAULT_RANGE;

    private static double[] v(double x, double y, double z) {
        return new double[] {x, y, z};
    }

    // ------------------------------------------------------------------ teleports during playback

    @Test
    void respawnInsideTheRangeLeavesTheCamera() {
        // died at the edge of the map, respawned 60 blocks away at the base
        assertNull(CameraFollow.onTeleport(v(5, 70, 0), v(0, 40, 0), v(60, 64, 10), R));
    }

    @Test
    void measuredRespawnsOnMinemenStayWithTheDefault() {
        // the two farthest respawns in the recordings of 2026-12-08/09 (139.1 and 134.6 blocks)
        assertNull(CameraFollow.onTeleport(v(411897, 95, 411873), v(411897.1, 91.1, 411873.5), v(411890.5, 89, 412012.5), R));
        assertNull(CameraFollow.onTeleport(v(326802, 95, 326910), v(326802.8, 90.5, 326910.1), v(326804.5, 91, 326775.5), R));
    }

    @Test
    void teleportIntoAMatchTakesTheCameraAlong() {
        double[] cam = CameraFollow.onTeleport(v(5, 70, -3), v(0, 64, 0), v(1000, 80, 500), R);
        assertArrayEquals(v(1005, 86, 497), cam, 1e-9); // keeps its distance to the player
    }

    @Test
    void farAwayCameraIsPutOntoThePlayer() {
        double[] cam = CameraFollow.onTeleport(v(200, 70, 0), v(0, 64, 0), v(1000, 80, 500), R);
        assertArrayEquals(v(1000, 80, 500), cam, 1e-9);
    }

    @Test
    void theRangeIsTheSetting() {
        assertNull(CameraFollow.onTeleport(v(0, 64, 0), v(0, 64, 0), v(300, 64, 0), 512));
        assertNotNull(CameraFollow.onTeleport(v(0, 64, 0), v(0, 64, 0), v(300, 64, 0), 256));
    }

    @Test
    void unknownPositionsNeverMoveTheCamera() {
        assertNull(CameraFollow.onTeleport(v(0, 64, 0), null, v(5000, 64, 0), R));
        assertNull(CameraFollow.onTeleport(null, v(0, 64, 0), v(5000, 64, 0), R));
    }

    // ------------------------------------------------------------------ jumps in time

    @Test
    void oneTickBackKeepsTheCameraWhereItIs() {
        assertNull(CameraFollow.afterJump(v(10, 80, 10), v(0, 64, 0), v(0.2, 64, 0.1), R));
    }

    @Test
    void jumpBackSecondsKeepsTheCameraWhileThePlayerIsInRange() {
        // the player walked 60 blocks in those seconds: the camera does not jump after him
        assertNull(CameraFollow.afterJump(v(10, 80, 10), v(0, 64, 0), v(60, 64, 0), R));
    }

    @Test
    void jumpThatLeavesTheCameraFarAwayBringsItBack() {
        double[] cam = CameraFollow.afterJump(v(3, 66, 4), v(0, 64, 0), v(-2000, 70, 300), R);
        assertArrayEquals(v(-1997, 72, 304), cam, 1e-9);
    }

    @Test
    void cameraThatWasFarAwayOnPurposeStays() {
        assertNull(CameraFollow.afterJump(v(500, 90, 0), v(0, 64, 0), v(1, 64, 0), R));
    }

    @Test
    void withoutKnownStartTheCameraGoesOntoThePlayer() {
        assertArrayEquals(v(900, 64, 0), CameraFollow.afterJump(v(0, 64, 0), null, v(900, 64, 0), R), 1e-9);
    }

    @Test
    void relativeFlagsAddToThePlayerPosition() {
        double[] t = CameraFollow.target(v(10, 64, 20), 5, 70, -5, 0b101);
        assertArrayEquals(v(15, 70, 15), t, 1e-9);
        assertArrayEquals(v(5, 70, -5), CameraFollow.target(v(10, 64, 20), 5, 70, -5, 0), 1e-9);
    }
}

package dev.gamerewind.replay;

import dev.gamerewind.format.RecordType;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;

import static org.junit.jupiter.api.Assertions.*;

class PlayerMotionTest {
    static final int ID = 42;

    static byte[] addPlayer(int id, int x, int y, int z, int yaw, int pitch) {
        ByteBuffer b = ByteBuffer.allocate(1 + 1 + 16 + 12 + 2 + 2 + 1);
        b.put((byte) 0x0C).put((byte) id).putLong(1).putLong(2).putInt(x).putInt(y).putInt(z);
        b.put((byte) yaw).put((byte) pitch).putShort((short) 0).put((byte) 0x7F);
        return b.array();
    }

    static byte[] moveLook(int id, int dx, int dy, int dz, int yaw, int pitch) {
        return new byte[] {0x17, (byte) id, (byte) dx, (byte) dy, (byte) dz, (byte) yaw, (byte) pitch, 1};
    }

    static byte[] move(int id, int dx, int dy, int dz) {
        return new byte[] {0x15, (byte) id, (byte) dx, (byte) dy, (byte) dz, 1};
    }

    static byte[] head(int id, int yaw) {
        return new byte[] {0x19, (byte) id, (byte) yaw};
    }

    static byte[] teleport(int id, int x, int y, int z) {
        ByteBuffer b = ByteBuffer.allocate(1 + 1 + 12 + 3);
        b.put((byte) 0x18).put((byte) id).putInt(x).putInt(y).putInt(z).put((byte) 0).put((byte) 0).put((byte) 1);
        return b.array();
    }

    static void feed(PlayerMotion m, long t, byte[] p) {
        m.visit(RecordType.MC_PACKET, t, ByteBuffer.wrap(p), 0, p.length);
    }

    @Test
    void glidesTowardsTheNextPositionInTheSpanBeforeIt() {
        PlayerMotion m = new PlayerMotion();
        m.noteApplied(0x0C, addPlayer(ID, 320, 64 * 32, 0, 0, 0), 1_000_000);
        m.begin(ID, 320, 64 * 32, 0);
        feed(m, 1_100_000, moveLook(ID, 16, 0, 0, 0, 32)); // half a block, pitch 45°, 100 ms later
        double[] out = new double[5];
        m.pose(1_050_000, 0, 0, out); // half way
        assertEquals(10.25, out[0], 1e-9);
        assertEquals(64.0, out[1], 1e-9);
        assertEquals(22.5, out[4], 1e-4);
        m.pose(1_000_000, 0, 0, out); // the last sample itself
        assertEquals(10.0, out[0], 1e-9);
        m.pose(1_100_000, 0, 0, out); // the next sample's moment
        assertEquals(10.5, out[0], 1e-9);
        assertEquals(45.0, out[4], 1e-4);
    }

    @Test
    void afterStandingStillTheMovementStartsShortlyBeforeTheNextPacket() {
        PlayerMotion m = new PlayerMotion();
        m.noteApplied(0x0C, addPlayer(ID, 0, 0, 0, 0, 0), 0);
        m.begin(ID, 0, 0, 0);
        feed(m, 5_000_000, move(ID, 32, 0, 0)); // last packet 5 s ago, next in 150 ms
        double[] out = new double[5];
        m.pose(4_850_000, 0, 0, out);
        assertEquals(0.0, out[0], 1e-9); // not yet moving (span at most 100 ms)
        m.pose(4_950_000, 0, 0, out);
        assertEquals(0.5, out[0], 1e-9);
    }

    @Test
    void noNextPacketMeansStandingStillAndTeleportsAreNotGlided() {
        PlayerMotion m = new PlayerMotion();
        m.noteApplied(0x0C, addPlayer(ID, 0, 0, 0, 0, 0), 0);
        m.begin(ID, 0, 0, 0);
        double[] out = new double[5];
        m.pose(50_000, 7, 3, out);
        assertEquals(0.0, out[0], 1e-9);
        m.begin(ID, 0, 0, 0);
        feed(m, 100_000, teleport(ID, 100 * 32, 0, 0));
        m.pose(90_000, 0, 0, out);
        assertEquals(0.0, out[0], 1e-9); // 100 blocks: no gliding
        // a short teleport is a movement (Minemen moves players with them): glided
        m.begin(ID, 0, 0, 0);
        feed(m, 100_000, teleport(ID, 16, 0, 0));
        m.pose(75_000, 0, 0, out);
        assertEquals(0.375, out[0], 1e-9); // 3/4 of half a block, packets 100 ms apart
    }

    /**
     * 0.9.5, slow motion: the world applied a packet ahead of the camera's time – the camera stays on that step until
     * its time (it used to jump there and wait). Movement by teleport packets, as on Minemen.
     */
    @Test
    void behindTheLastAppliedPacketTheCameraIsStillOnItsWay() {
        PlayerMotion m = new PlayerMotion();
        m.noteApplied(0x0C, addPlayer(ID, 0, 0, 0, 0, 0), 0);
        m.noteApplied(0x18, teleport(ID, 8, 0, 0), 50_000);
        m.noteApplied(0x18, teleport(ID, 16, 0, 0), 100_000); // applied with the world's tick at 100 ms
        m.begin(ID, 16, 0, 0);
        feed(m, 150_000, teleport(ID, 24, 0, 0));
        double[] out = new double[5];
        m.pose(87_500, 0, 0, out); // the camera's time: 12.5 ms behind
        assertEquals(14.0 / 32, out[0], 1e-9); // 3/4 of the way from 8 to 16 (packets 50 ms apart)
        m.pose(100_000, 0, 0, out);
        assertEquals(16.0 / 32, out[0], 1e-9);
        m.pose(125_000, 0, 0, out);
        assertEquals(20.0 / 32, out[0], 1e-9); // and on towards the next one
    }

    @Test
    void headYawTurnsTheShortWayRound() {
        PlayerMotion m = new PlayerMotion();
        m.noteApplied(0x0C, addPlayer(ID, 0, 0, 0, 120, 0), 0); // 120/256*360 = 168.75°
        m.begin(ID, 0, 0, 0);
        feed(m, 100_000, head(ID, -120)); // -168.75°: 22.5° further, across ±180
        double[] out = new double[5];
        m.pose(50_000, 0, 0, out);
        assertEquals(180.0, Math.abs(out[3]), 1e-3);
    }

    @Test
    void otherEntitiesAndKeyframesAreIgnoredDestroyStops() {
        PlayerMotion m = new PlayerMotion();
        m.noteApplied(0x0C, addPlayer(ID, 0, 0, 0, 0, 0), 0);
        m.begin(ID, 0, 0, 0);
        feed(m, 50_000, move(7, 32, 0, 0)); // someone else
        m.visit(RecordType.KEYFRAME_BEGIN, 60_000, ByteBuffer.allocate(1), 0, 1);
        feed(m, 60_000, move(ID, 32, 0, 0)); // inside a keyframe: skipped in playback
        m.visit(RecordType.KEYFRAME_END, 60_000, ByteBuffer.allocate(0), 0, 0);
        assertTrue(m.visit(RecordType.MC_PACKET, 70_000, ByteBuffer.wrap(new byte[] {0x13, 1, 9}), 0, 3));
        assertFalse(m.visit(RecordType.MC_PACKET, 80_000, ByteBuffer.wrap(new byte[] {0x13, 2, 9, ID}), 0, 4));
        double[] out = new double[5];
        m.pose(100_000, 0, 0, out);
        assertEquals(0.0, out[0], 1e-9);
    }

    @Test
    void fractionAndAngles() {
        assertEquals(1.0, PlayerMotion.fraction(200, 0, 100));
        assertEquals(0.5, PlayerMotion.fraction(75, 50, 100), 1e-9); // packets 50 ms apart
        assertEquals(-168.75f, PlayerMotion.angle((byte) -120), 1e-4);
        assertEquals(-170f, PlayerMotion.wrap(190f), 1e-4);
        assertEquals(175f, PlayerMotion.lerpAngle(170f, -180f, 0.5), 1e-4);
    }

    @Test
    void slowTurnsAreSpreadOverTheGapQuickOnesStayQuick() {
        // packets 100 ms apart: as before
        assertEquals(0.5, PlayerMotion.glide(150_000, 100_000, 200_000, 30), 1e-9);
        // a 4-unit step (5.6°) after 400 ms: a slow turn under the server's threshold – spread over the 400 ms
        assertEquals(0.5, PlayerMotion.glide(300_000, 100_000, 500_000, 4), 1e-9);
        assertTrue(PlayerMotion.glide(150_000, 100_000, 500_000, 4) > 0);
        // a 20-unit flick after 400 ms of standing still: only in the last 100 ms
        assertEquals(0.0, PlayerMotion.glide(300_000, 100_000, 500_000, 20), 1e-9);
        assertEquals(0.5, PlayerMotion.glide(450_000, 100_000, 500_000, 20), 1e-9);
        // a very long gap: at most 600 ms of gliding
        assertEquals(0.0, PlayerMotion.glide(1_000_000, 0, 2_000_000, 4), 1e-9);
        assertEquals(0.5, PlayerMotion.glide(1_700_000, 0, 2_000_000, 4), 1e-9);
        assertEquals(1.0, PlayerMotion.glide(2_000_000, 0, 2_000_000, 4), 1e-9);
    }

    /**
     * 0.9.5, the client's case: a player looks down at a block (still for half a second), places it, then looks up –
     * the camera must not start turning up while they still look at the block (0.9.3 spread the first small step
     * over the whole half second).
     */
    @Test
    void aTurnAfterStandingStillBeginsShortlyBeforeItsPacket() {
        PlayerMotion m = new PlayerMotion();
        m.noteApplied(0x0C, addPlayer(ID, 0, 0, 0, 0, 60), 0);
        m.noteApplied(0x16, new byte[] {0x16, ID, 0, 64, 1}, 100_000); // looking down at the block (pitch 90°)
        m.begin(ID, 0, 0, 0);
        // looks up: 4 units after 500 ms, then on at full speed every 100 ms
        feed(m, 600_000, new byte[] {0x16, ID, 0, 60, 1});
        feed(m, 700_000, new byte[] {0x16, ID, 0, 40, 1});
        double[] out = new double[5];
        m.pose(450_000, 0, 0, out);
        assertEquals(90.0, out[4], 1e-4); // 0.9.3: already turning (spread over 500 ms)
        m.pose(550_000, 0, 0, out);
        assertEquals(87.1875, out[4], 1e-4); // half of the 4 units (5.625°) in the last 100 ms
    }

    /** A slow turn – 4 units every 400 ms, the same way – is spread over each gap (no stop and go). */
    @Test
    void aSlowTurnIsSpreadOverEachGap() {
        PlayerMotion m = new PlayerMotion();
        m.noteApplied(0x0C, addPlayer(ID, 0, 0, 0, 0, 0), 0);
        m.noteApplied(0x19, head(ID, 4), 400_000);
        m.begin(ID, 0, 0, 0);
        feed(m, 800_000, head(ID, 8));
        feed(m, 1_200_000, head(ID, 12));
        double[] out = new double[5];
        m.pose(600_000, 0, 0, out);
        assertEquals(PlayerMotion.angle((byte) 6), out[3], 1e-4); // half way after half the gap
    }

    @Test
    void theStepsAroundAStepDecideItsSpan() {
        long c = PlayerMotion.CHECK_US;
        // every 100 ms: as before
        assertEquals(c, PlayerMotion.glideSpan(0, 100_000, 30, 0, 0, 0, 0));
        // after 500 ms still, going on at full speed: it just began
        assertEquals(c, PlayerMotion.glideSpan(0, 500_000, 4, 0, 0, 100_000, 20));
        // after 500 ms still, nothing after it: it happened in the last check
        assertEquals(c, PlayerMotion.glideSpan(0, 500_000, 4, 0, 0, 0, 0));
        // after 500 ms still, then 4 more units 400 ms later: a slow turn at 1 unit per 100 ms
        assertEquals(400_000, PlayerMotion.glideSpan(0, 500_000, 4, 0, 0, 400_000, 4));
        // turning this way at the last packet, a check left out: spread over the 200 ms
        assertEquals(200_000, PlayerMotion.glideSpan(0, 200_000, 4, 100_000, 7, 100_000, 7));
        // then it turns back: no help from after, the turn before decides
        assertEquals(200_000, PlayerMotion.glideSpan(0, 200_000, 4, 100_000, 7, 100_000, -1));
        // at most 600 ms
        assertEquals(PlayerMotion.MAX_SLOW_US, PlayerMotion.glideSpan(0, 2_000_000, 4, 0, 0, 400_000, 1));
    }
}

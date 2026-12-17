package dev.gamerewind.record;

import dev.gamerewind.format.GrwFormat;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;

import static org.junit.jupiter.api.Assertions.*;

class SegmentRingTest {
    private static final long S = 1_000_000;

    /** 5 s segments; every 6th one (= every 30 s) carries a keyframe. */
    private static SealedSegment seg(int i, int bytes) {
        int flags = i % 6 == 0 ? GrwFormat.FLAG_KEYFRAME : 0;
        return new SealedSegment(i, i * 5 * S, (i + 1) * 5 * S, flags, 0, bytes, 0, 1, ByteBuffer.allocateDirect(bytes));
    }

    @Test
    void keepsEnoughForTheClipAndNoMore() {
        SegmentRing ring = new SegmentRing(1L << 30, 30 * S);
        for (int i = 0; i < 100; i++) {
            ring.add(seg(i, 1000));
            long newestEnd = (i + 1) * 5 * S;
            SegmentRing.Selection sel = ring.selectFrom(newestEnd - 30 * S);
            if (newestEnd >= 30 * S) {
                assertFalse(sel.shortened(), "clip must be complete after " + newestEnd);
                assertTrue(sel.segments().getFirst().startUs <= newestEnd - 30 * S);
            }
            // never more than clip length + one keyframe interval (+ the current segment)
            assertTrue(ring.coveredUs() <= 30 * S + 30 * S + 5 * S, "covered " + ring.coveredUs());
        }
    }

    @Test
    void memoryLimitWinsAndShortensClips() {
        SegmentRing ring = new SegmentRing(10 * (1000 + 96), 300 * S);
        for (int i = 0; i < 50; i++) ring.add(seg(i, 1000));
        assertTrue(ring.size() <= 10);
        assertTrue(ring.memoryTrims() > 0);
        SegmentRing.Selection sel = ring.selectFrom(0);
        assertTrue(sel.shortened());
        assertTrue(sel.isEmpty() || sel.segments().getFirst().hasFlag(GrwFormat.FLAG_KEYFRAME));
    }

    @Test
    void recordingStartsAtLastKeyframe() {
        SegmentRing ring = new SegmentRing(1L << 30, 30 * S);
        for (int i = 0; i < 9; i++) ring.add(seg(i, 10));
        assertEquals(6, ring.fromLastKeyframe().getFirst().index);
        assertEquals(3, ring.fromLastKeyframe().size());
    }

    @Test
    void emptyRingGivesEmptySelection() {
        SegmentRing ring = new SegmentRing(1000, 30 * S);
        assertTrue(ring.selectFrom(0).isEmpty());
        assertTrue(ring.fromLastKeyframe().isEmpty());
    }
}

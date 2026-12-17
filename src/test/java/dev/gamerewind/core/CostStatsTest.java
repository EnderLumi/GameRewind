package dev.gamerewind.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CostStatsTest {
    @Test
    void bucketsCoverEveryValue() {
        for (long n : new long[] {0, 1, 3, 4, 5, 7, 8, 100, 1_000, 25_000, 1_000_000, 2_000_000, 123_456_789L}) {
            int b = CostStats.bucket(n);
            assertTrue(CostStats.upperEdge(b) >= n, "upper edge of " + n);
            if (b > 0) assertTrue(CostStats.upperEdge(b - 1) < n, "previous edge of " + n);
            assertTrue(CostStats.upperEdge(b) <= Math.max(3, n * 1.25 + 1), "at most 25 % above " + n);
        }
    }

    @Test
    void meanQuantileAndMax() {
        CostStats s = new CostStats();
        assertEquals(0, s.quantileNanos(0.99));
        for (int i = 0; i < 990; i++) s.add(20_000);      // 20 µs per tick
        for (int i = 0; i < 9; i++) s.add(400_000);       // a few 0.4 ms ticks
        s.add(3_000_000);                                 // one 3 ms spike
        assertEquals(1000, s.count());
        assertEquals((990 * 20_000.0 + 9 * 400_000.0 + 3_000_000.0) / 1000, s.meanNanos(), 1e-6);
        long p99 = s.quantileNanos(0.99);
        assertTrue(p99 >= 20_000 && p99 <= 25_000, "p99 " + p99);
        long p999 = s.quantileNanos(0.999);
        assertTrue(p999 >= 400_000 && p999 <= 500_000, "p99.9 " + p999);
        assertEquals(3_000_000, s.maxNanos());
        assertEquals(3_000_000, s.quantileNanos(1.0));
        s.reset();
        assertEquals(0, s.count());
        assertEquals(0, s.maxNanos());
    }
}

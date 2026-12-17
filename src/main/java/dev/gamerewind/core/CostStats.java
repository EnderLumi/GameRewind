package dev.gamerewind.core;

/**
 * How long a piece of work took, many times (M9 performance report, spec 10.3 "Main-Thread-Zeit pro Tick
 * (Mittel/p99/Max)"): count, mean, maximum and an approximate 99th percentile from a histogram with 4 buckets per
 * doubling (each bucket's upper edge is reported – at most 25 % above the true value). No allocation; one thread
 * at a time (the client thread). Tested.
 */
public final class CostStats {
    private static final int PER_DOUBLING = 4;
    private static final int BUCKETS = PER_DOUBLING * 40; // up to ~18 minutes, far more than any tick
    private final long[] histogram = new long[BUCKETS];
    private long count, sum, max;

    public void add(long nanos) {
        if (nanos < 0) nanos = 0;
        histogram[bucket(nanos)]++;
        count++;
        sum += nanos;
        if (nanos > max) max = nanos;
    }

    public long count() {
        return count;
    }

    public double meanNanos() {
        return count == 0 ? 0 : (double) sum / count;
    }

    public long maxNanos() {
        return max;
    }

    /** The upper edge of the bucket that holds the {@code fraction} (e.g. 0.99) quantile; never above the max. */
    public long quantileNanos(double fraction) {
        if (count == 0) return 0;
        long rank = (long) Math.ceil(fraction * count);
        long seen = 0;
        for (int b = 0; b < BUCKETS; b++) {
            seen += histogram[b];
            if (seen >= rank) return Math.min(upperEdge(b), max);
        }
        return max;
    }

    public void reset() {
        java.util.Arrays.fill(histogram, 0);
        count = sum = max = 0;
    }

    static int bucket(long nanos) {
        if (nanos < PER_DOUBLING) return (int) nanos;
        int exp = 63 - Long.numberOfLeadingZeros(nanos); // 2^exp ≤ nanos < 2^(exp+1)
        int frac = (int) ((nanos >>> (exp - 2)) & 3);   // which quarter of the doubling
        return Math.min(BUCKETS - 1, exp * PER_DOUBLING + frac);
    }

    static long upperEdge(int bucket) {
        if (bucket < PER_DOUBLING) return bucket;
        int exp = bucket / PER_DOUBLING, frac = bucket % PER_DOUBLING;
        return ((long) (PER_DOUBLING + frac + 1) << (exp - 2)) - 1;
    }
}

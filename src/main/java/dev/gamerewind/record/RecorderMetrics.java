package dev.gamerewind.record;

/**
 * Counters written by the recorder thread and read by the performance overlay (racy reads are fine).
 * Contains only mod-internal numbers, never game information (spec 10.3).
 */
public final class RecorderMetrics {
    public volatile long records;
    public volatile long networkRecords;
    public volatile long rawBytes;
    public volatile long compressedBytes;
    public volatile long segments;
    public volatile long droppedRecords;
    public volatile long clampedRecords;
    public volatile long lastSealMicros;
    public volatile long maxSealMicros;
    /** Recorder thread CPU usage of the last second, in percent of one core. */
    public volatile double cpuPercent;
    /**
     * CPU time the recorder thread used since it started (ns, sampled every second). Windows counts thread time in
     * steps of 15.6 ms, so one second shows only 0 or 1.56 % (seen in the client's logs) – averages over minutes
     * are taken from this total (M9).
     */
    public volatile long cpuNanosTotal;
    public volatile long ringBytes;
    /** Keyframes written so far, size (uncompressed) and time of the last one. */
    public volatile long keyframes;
    public volatile long lastKeyframeBytes;
    public volatile int lastKeyframePackets;
    public volatile long lastKeyframeMicros;
    /** Size of the keyframe state at the last keyframe: chunks, entities, cached chunk bytes (heap). */
    public volatile int keyframeChunks;
    public volatile int keyframeEntities;
    public volatile long keyframeCacheBytes;
    /** Packets the keyframe state could not read (they are still recorded normally). */
    public volatile long stateParseErrors;

    public double compressionRatio() {
        long c = compressedBytes;
        return c == 0 ? 0 : (double) rawBytes / c;
    }
}

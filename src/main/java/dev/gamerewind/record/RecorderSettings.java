package dev.gamerewind.record;

/** Tunables of the recorder thread. Defaults are starting points; fix them with measurements (spec 10). */
public record RecorderSettings(
    long segmentDurationUs,
    int segmentMaxBytes,
    long orderingLagNanos,
    long idleParkNanos,
    int maxRecordsPerDrain,
    /** Keyframe every this many µs (spec 5.3, setting 10–60 s); 0 = no keyframes. */
    long keyframeIntervalUs
) {
    public static final long DEFAULT_KEYFRAME_INTERVAL_US = 30_000_000L;

    public static RecorderSettings defaults() {
        return new RecorderSettings(
            5_000_000L,          // 5 s per segment
            8 * 1024 * 1024,     // or 8 MiB uncompressed, whatever comes first
            50_000_000L,         // wait 50 ms before merging by time, so late records from the other ring fit in
            3_000_000L,          // park 3 ms when idle
            4096,
            DEFAULT_KEYFRAME_INTERVAL_US
        );
    }

    public RecorderSettings withKeyframeInterval(long us) {
        return new RecorderSettings(segmentDurationUs, segmentMaxBytes, orderingLagNanos, idleParkNanos,
            maxRecordsPerDrain, us);
    }
}

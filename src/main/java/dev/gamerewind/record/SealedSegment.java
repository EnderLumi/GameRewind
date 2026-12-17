package dev.gamerewind.record;

import java.nio.ByteBuffer;

/**
 * An immutable, compressed segment (spec 5.2), kept off-heap. Shared by the RAM ring (clips) and the
 * disk spool (recordings) without copying; readers use {@link #data()} which returns a fresh view.
 * Times are microseconds on the recorder session clock.
 */
public final class SealedSegment {
    public final int index;
    public final long startUs;
    public final long endUs;
    public final int flags;
    public final int codecId;
    public final int uncompressedLen;
    public final int payloadCrc;
    public final int recordCount;
    private final ByteBuffer data;

    public SealedSegment(int index, long startUs, long endUs, int flags, int codecId, int uncompressedLen,
                         int payloadCrc, int recordCount, ByteBuffer data) {
        this.index = index;
        this.startUs = startUs;
        this.endUs = endUs;
        this.flags = flags;
        this.codecId = codecId;
        this.uncompressedLen = uncompressedLen;
        this.payloadCrc = payloadCrc;
        this.recordCount = recordCount;
        this.data = data.asReadOnlyBuffer();
    }

    public int compressedLen() {
        return data.capacity();
    }

    /** A new read-only view (position 0, limit = compressed length). */
    public ByteBuffer data() {
        return data.duplicate().clear();
    }

    public boolean hasFlag(int flag) {
        return (flags & flag) != 0;
    }

    /** Approximate off-heap + object footprint. */
    public long memoryBytes() {
        return compressedLen() + 96L;
    }

    @Override
    public String toString() {
        return "Segment#" + index + "[" + startUs + ".." + endUs + "us, " + compressedLen() + "/" + uncompressedLen
            + " B, flags=" + flags + "]";
    }
}

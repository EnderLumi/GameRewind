package dev.gamerewind.record;

import dev.gamerewind.format.Codec;
import dev.gamerewind.format.GrwFormat;
import dev.gamerewind.format.VarInts;

import java.nio.ByteBuffer;

/**
 * Accumulates records ({@code [type:u8][timeDelta:varlong][len:varint][bytes]}) for the current segment and
 * compresses them as one unit when sealed. Owned by the recorder thread; buffers are reused, so steady-state
 * recording allocates only the exact-size off-heap buffer of each sealed segment.
 */
public final class SegmentBuilder {
    private static final int INITIAL_CAPACITY = 1 << 20;

    private final Codec codec;
    private ByteBuffer raw = ByteBuffer.allocateDirect(INITIAL_CAPACITY);
    private ByteBuffer scratch = ByteBuffer.allocateDirect(INITIAL_CAPACITY);
    private int nextIndex;
    private boolean empty = true;
    private long startUs;
    private long endUs;
    private int flags;
    private int records;
    private long clampedRecords;
    /** Last record time, kept across segments so the whole stream stays monotonic. */
    private long lastTimeUs = Long.MIN_VALUE;

    public SegmentBuilder(Codec codec) {
        this.codec = codec;
    }

    public boolean isEmpty() {
        return empty;
    }

    /** Session time of the first record (only meaningful when not {@link #isEmpty()}; may be negative). */
    public long startUs() {
        return startUs;
    }

    public long endUs() {
        return endUs;
    }

    /** Uncompressed bytes so far. */
    public int sizeBytes() {
        return raw.position();
    }

    public int recordCount() {
        return records;
    }

    public void addFlags(int f) {
        flags |= f;
    }

    /** Records whose time went backwards and was clamped to keep the stream monotonic. */
    public long clampedRecords() {
        return clampedRecords;
    }

    private long prepare(long timeUs, int len) {
        if (timeUs < lastTimeUs) {
            timeUs = lastTimeUs;
            clampedRecords++;
        }
        if (empty) {
            startUs = timeUs;
            empty = false;
        }
        int needed = 1 + 10 + 5 + len;
        if (raw.remaining() < needed) grow(needed);
        endUs = timeUs;
        lastTimeUs = timeUs;
        return timeUs - startUs;
    }

    /** Appends a record, copying {@code len} bytes from {@code src} at absolute {@code srcIndex}. */
    public void append(byte type, long timeUs, ByteBuffer src, int srcIndex, int len) {
        long delta = prepare(timeUs, len);
        raw.put(type);
        VarInts.writeVarLong(raw, delta);
        VarInts.writeVarInt(raw, len);
        raw.put(raw.position(), src, srcIndex, len);
        raw.position(raw.position() + len);
        records++;
    }

    public void append(byte type, long timeUs, byte[] src, int off, int len) {
        long delta = prepare(timeUs, len);
        raw.put(type);
        VarInts.writeVarLong(raw, delta);
        VarInts.writeVarInt(raw, len);
        raw.put(src, off, len);
        records++;
    }

    private void grow(int needed) {
        long want = Math.max((long) raw.capacity() * 2, (long) raw.position() + needed);
        if (want > GrwFormat.MAX_SEGMENT_BYTES) {
            if ((long) raw.position() + needed > GrwFormat.MAX_SEGMENT_BYTES) {
                throw new IllegalStateException("segment too large; seal before appending");
            }
            want = GrwFormat.MAX_SEGMENT_BYTES;
        }
        ByteBuffer bigger = ByteBuffer.allocateDirect((int) want);
        raw.flip();
        bigger.put(raw);
        raw = bigger;
    }

    /** Compresses the current content into an immutable segment and resets the builder. Must not be empty. */
    public SealedSegment seal() {
        if (isEmpty()) throw new IllegalStateException("empty segment");
        raw.flip();
        int uncompressed = raw.remaining();
        int bound = codec.maxCompressedLength(uncompressed);
        if (scratch.capacity() < bound) scratch = ByteBuffer.allocateDirect(Math.max(bound, scratch.capacity() * 2));
        scratch.clear();
        codec.compress(raw, scratch);
        scratch.flip();
        ByteBuffer data = ByteBuffer.allocateDirect(scratch.remaining());
        data.put(scratch).flip();
        int crc = GrwFormat.crcRemaining(data);
        SealedSegment s = new SealedSegment(nextIndex++, startUs, endUs, flags, codec.id(), uncompressed, crc,
            records, data);
        raw.clear();
        empty = true;
        startUs = 0;
        endUs = 0;
        flags = 0;
        records = 0;
        // give memory back after an unusually large segment (e.g. the join burst)
        if (raw.capacity() > 8 * INITIAL_CAPACITY) raw = ByteBuffer.allocateDirect(INITIAL_CAPACITY);
        if (scratch.capacity() > 8 * INITIAL_CAPACITY) scratch = ByteBuffer.allocateDirect(INITIAL_CAPACITY);
        return s;
    }
}

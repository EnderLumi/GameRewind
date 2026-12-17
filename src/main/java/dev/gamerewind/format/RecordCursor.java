package dev.gamerewind.format;

import java.nio.ByteBuffer;

/**
 * Iterates the records of one decompressed segment payload without allocating.
 * Usage: {@code while (cursor.next()) { cursor.type(); cursor.timeUs(); cursor.payloadIndex(); ... }}
 */
public final class RecordCursor {
    private ByteBuffer buf;
    private long segmentStartUs;
    private byte type;
    private long timeUs;
    private int payloadIndex;
    private int length;

    /** {@code payload} is read from its position to its limit. */
    public RecordCursor reset(ByteBuffer payload, long segmentStartUs) {
        this.buf = payload;
        this.segmentStartUs = segmentStartUs;
        return this;
    }

    public boolean next() throws GrwFormatException {
        if (!buf.hasRemaining()) return false;
        try {
            type = buf.get();
            timeUs = segmentStartUs + VarInts.readVarLong(buf);
            length = VarInts.readVarInt(buf);
        } catch (RuntimeException e) {
            throw new GrwFormatException("Truncated record header");
        }
        if (length < 0 || length > buf.remaining()) throw new GrwFormatException("Record length out of range");
        payloadIndex = buf.position();
        buf.position(payloadIndex + length);
        return true;
    }

    public byte type() {
        return type;
    }

    public long timeUs() {
        return timeUs;
    }

    /** Absolute index of the record bytes in {@link #buffer()}. */
    public int payloadIndex() {
        return payloadIndex;
    }

    public int length() {
        return length;
    }

    public ByteBuffer buffer() {
        return buf;
    }

    /** Start time of the segment the records belong to (record times are relative to it). */
    public long segmentStartUs() {
        return segmentStartUs;
    }

    /** Copies the current record bytes into a new array (convenience for tests and tools). */
    public byte[] copyBytes() {
        byte[] out = new byte[length];
        buf.get(payloadIndex, out);
        return out;
    }
}

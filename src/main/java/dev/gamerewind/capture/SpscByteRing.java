package dev.gamerewind.capture;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Lock-free single-producer / single-consumer ring of variable-length records in ONE off-heap buffer.
 *
 * <p>This replaces the "slab allocator + SPSC queue of slots" from the specification (section 4.2) with a
 * single structure: the producer reserves space, copies the packet bytes in (one memcpy) and publishes;
 * the consumer reads in place and frees by advancing. No objects are allocated per record, nothing
 * blocks: when the ring is full the record is dropped and counted ({@link #droppedRecords()}), so the
 * live connection is never slowed down.
 *
 * <p>Record layout (8-byte aligned): {@code [len:i32][type:u8][flags:u8][reserved:u16][value:i64][payload]}.
 * {@code len == -1} marks padding up to the end of the buffer (a record never wraps).
 * {@code value} is a {@code System.nanoTime()} timestamp; {@code flags} are free for the producer's use.
 *
 * <p>Threading: exactly one producer thread calls {@code claim/commit/tryWrite}, exactly one consumer
 * thread calls {@code peek/advance/copy*}. Positions are published with release/acquire semantics.
 */
public final class SpscByteRing {
    public static final int HEADER_SIZE = 16;
    public static final int ALIGNMENT = 8;
    private static final int PADDING = -1;
    private static final VarHandle HEAD;
    private static final VarHandle TAIL;
    private static final VarHandle DROPPED;

    static {
        try {
            MethodHandles.Lookup l = MethodHandles.lookup();
            HEAD = l.findVarHandle(SpscByteRing.class, "head", long.class);
            TAIL = l.findVarHandle(SpscByteRing.class, "tail", long.class);
            DROPPED = l.findVarHandle(SpscByteRing.class, "droppedRecords", long.class);
        } catch (ReflectiveOperationException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private final ByteBuffer buffer;
    private final int capacity;
    private final long mask;
    private final String name;

    // ---- producer-owned (padded away from consumer fields to avoid false sharing)
    private long p0, p1, p2, p3, p4, p5, p6;
    private long tail;            // published with release
    private long cachedHead;
    private long claimedTail;
    private long droppedRecords;  // written by producer, read opaque by others
    private long droppedBytes;
    private final ByteBuffer producerView;
    // ---- consumer-owned
    private long c0, c1, c2, c3, c4, c5, c6;
    private long head;            // published with release
    private long cachedTail;
    private long nextHead;
    private int curLen;
    private byte curType;
    private byte curFlags;
    private long curValue;
    private int curPayloadIndex;
    private final ByteBuffer consumerView;
    private long q0, q1, q2, q3, q4, q5, q6;

    /** @param capacityBytes power of two, at least 4 KiB */
    public SpscByteRing(String name, int capacityBytes) {
        if (Integer.bitCount(capacityBytes) != 1 || capacityBytes < 4096) {
            throw new IllegalArgumentException("capacity must be a power of two >= 4096: " + capacityBytes);
        }
        this.name = name;
        this.capacity = capacityBytes;
        this.mask = capacityBytes - 1L;
        this.buffer = ByteBuffer.allocateDirect(capacityBytes).order(ByteOrder.nativeOrder());
        this.producerView = buffer.duplicate().order(ByteOrder.nativeOrder());
        this.consumerView = buffer.duplicate().order(ByteOrder.nativeOrder());
    }

    public String name() {
        return name;
    }

    public int capacity() {
        return capacity;
    }

    /** Largest payload that can ever be stored. Larger records are always dropped. */
    public int maxPayload() {
        return capacity / 2 - HEADER_SIZE;
    }

    private static int align(int n) {
        return (n + (ALIGNMENT - 1)) & -ALIGNMENT;
    }

    // ------------------------------------------------------------------ producer side

    /**
     * Reserves space for a record. On success returns the absolute index in {@link #producerBuffer()} where
     * exactly {@code payloadLen} bytes must be written, followed by {@link #commit()}. Returns -1 (and counts
     * the drop) when the ring is full. Calling claim again without commit discards the previous claim.
     */
    public int claim(int payloadLen, byte type, byte flags, long value) {
        if (payloadLen < 0 || payloadLen > maxPayload()) {
            drop(payloadLen);
            return -1;
        }
        int recordLen = align(HEADER_SIZE + payloadLen);
        long t = tail;
        int index = (int) (t & mask);
        int toEnd = capacity - index;
        long needed = recordLen > toEnd ? (long) toEnd + recordLen : recordLen;
        if (t + needed - cachedHead > capacity) {
            cachedHead = (long) HEAD.getAcquire(this);
            if (t + needed - cachedHead > capacity) {
                drop(payloadLen);
                return -1;
            }
        }
        if (recordLen > toEnd) {
            buffer.putInt(index, PADDING);
            t += toEnd;
            index = 0;
        }
        buffer.putInt(index, payloadLen);
        buffer.put(index + 4, type);
        buffer.put(index + 5, flags);
        buffer.putShort(index + 6, (short) 0);
        buffer.putLong(index + 8, value);
        claimedTail = t + recordLen;
        return index + HEADER_SIZE;
    }

    /** Publishes the record reserved by the last successful {@link #claim}. */
    public void commit() {
        TAIL.setRelease(this, claimedTail);
    }

    /**
     * The producer's private view of the ring memory (no allocation per call). Callers set position/limit
     * themselves, e.g. {@code view.limit(i + len).position(i)} before a bulk copy into it.
     */
    public ByteBuffer producerBuffer() {
        return producerView;
    }

    /** Copies {@code len} bytes from {@code src} at absolute {@code srcIndex}. Returns false if dropped. */
    public boolean tryWrite(byte type, byte flags, long value, ByteBuffer src, int srcIndex, int len) {
        int i = claim(len, type, flags, value);
        if (i < 0) return false;
        buffer.put(i, src, srcIndex, len);
        commit();
        return true;
    }

    public boolean tryWrite(byte type, byte flags, long value, byte[] src, int off, int len) {
        int i = claim(len, type, flags, value);
        if (i < 0) return false;
        buffer.put(i, src, off, len);
        commit();
        return true;
    }

    private void drop(int bytes) {
        DROPPED.setOpaque(this, droppedRecords + 1);
        droppedBytes += Math.max(bytes, 0);
    }

    /** Number of records dropped because the ring was full (readable from any thread). */
    public long droppedRecords() {
        return (long) DROPPED.getOpaque(this);
    }

    // ------------------------------------------------------------------ consumer side

    /**
     * Makes the oldest unread record current. Returns false if the ring is empty. Repeated calls without
     * {@link #advance()} return the same record.
     */
    public boolean peek() {
        long h = head;
        if (h == cachedTail) {
            cachedTail = (long) TAIL.getAcquire(this);
            if (h == cachedTail) return false;
        }
        int index = (int) (h & mask);
        int len = buffer.getInt(index);
        if (len == PADDING) {
            h += capacity - index;
            index = 0;
            len = buffer.getInt(0);
        }
        curLen = len;
        curType = buffer.get(index + 4);
        curFlags = buffer.get(index + 5);
        curValue = buffer.getLong(index + 8);
        curPayloadIndex = index + HEADER_SIZE;
        nextHead = h + align(HEADER_SIZE + len);
        return true;
    }

    public int length() {
        return curLen;
    }

    public byte type() {
        return curType;
    }

    public byte flags() {
        return curFlags;
    }

    public long value() {
        return curValue;
    }

    /** Absolute index of the current payload in {@link #consumerBuffer()}. */
    public int payloadIndex() {
        return curPayloadIndex;
    }

    /** The consumer's private view of the ring memory. Only bytes of the current record may be read. */
    public ByteBuffer consumerBuffer() {
        return consumerView;
    }

    /** Frees the current record. */
    public void advance() {
        HEAD.setRelease(this, nextHead);
    }

    /** Bytes currently used (approximate when read concurrently). */
    public long usedBytes() {
        return (long) TAIL.getAcquire(this) - (long) HEAD.getAcquire(this);
    }

    /** Payload bytes dropped because the ring was full (racy read, for statistics only). */
    public long droppedBytes() {
        return droppedBytes;
    }

    @SuppressWarnings("unused")
    private long padding() {
        return p0 + p1 + p2 + p3 + p4 + p5 + p6 + c0 + c1 + c2 + c3 + c4 + c5 + c6 + q0 + q1 + q2 + q3 + q4 + q5 + q6;
    }
}

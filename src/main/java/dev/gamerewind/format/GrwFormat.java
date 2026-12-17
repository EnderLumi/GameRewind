package dev.gamerewind.format;

import java.nio.ByteBuffer;
import java.util.zip.CRC32;

/**
 * Constants and fixed-size structures of the {@code .grw} file format (big-endian).
 *
 * <pre>
 * [FileHeader 32]  magic "GRW1", formatVersion u16, protocolVersion u16, createdAtMs i64,
 *                  headerSize u16, flags u16, reserved 12
 * [Segment]*       SegmentHeader 48 + compressed payload
 * [Index]          magic "GRWI", count i32, count * IndexEntry 32, crc32 i32
 * [Metadata]       UTF-8 JSON (length is stored in the footer)
 * [Footer 32]      indexOffset i64, metadataOffset i64, metadataLen i32, crc32 i32, reserved i32, magic "GRWE"
 * </pre>
 *
 * Segment header (48 bytes): magic "GRWS", formatVersion u16, flags u16, segmentIndex i32, codecId u8,
 * reserved 3, startUs i64, endUs i64, uncompressedLen i32, compressedLen i32, payloadCrc32 i32,
 * headerCrc32 i32 (over the first 44 bytes). The header CRC lets recovery tell real headers from garbage.
 *
 * Times are microseconds on the recorder's session clock. Inside a payload every record stores its
 * time as a delta to the segment's {@code startUs} (3 bytes for a 5 s segment instead of 5+).
 */
public final class GrwFormat {
    private GrwFormat() {}

    public static final int FILE_MAGIC = 0x47525731;    // "GRW1"
    public static final int SEGMENT_MAGIC = 0x47525753; // "GRWS"
    public static final int INDEX_MAGIC = 0x47525749;   // "GRWI"
    public static final int FOOTER_MAGIC = 0x47525745;  // "GRWE"

    public static final short FORMAT_VERSION = 1;
    public static final short PROTOCOL_VERSION = 47; // Minecraft 1.8.x

    public static final int FILE_HEADER_SIZE = 32;
    public static final int SEGMENT_HEADER_SIZE = 48;
    public static final int INDEX_ENTRY_SIZE = 32;
    public static final int FOOTER_SIZE = 32;

    /** Segment flag: the segment starts with a keyframe (or is the first segment of a session). */
    public static final int FLAG_KEYFRAME = 1;
    /** Segment flag: packets were dropped while this segment was recorded (recorder overloaded). */
    public static final int FLAG_DAMAGED = 1 << 1;

    /** Hard upper bound for a single segment payload; protects readers from corrupt lengths. */
    public static final int MAX_SEGMENT_BYTES = 256 * 1024 * 1024;

    public static void writeFileHeader(ByteBuffer dst, long createdAtMs) {
        int start = dst.position();
        dst.putInt(FILE_MAGIC);
        dst.putShort(FORMAT_VERSION);
        dst.putShort(PROTOCOL_VERSION);
        dst.putLong(createdAtMs);
        dst.putShort((short) FILE_HEADER_SIZE);
        dst.putShort((short) 0);
        while (dst.position() - start < FILE_HEADER_SIZE) dst.put((byte) 0);
    }

    /** Parsed file header. */
    public record FileHeader(int formatVersion, int protocolVersion, long createdAtMs) {}

    public static FileHeader readFileHeader(ByteBuffer src) throws GrwFormatException {
        int start = src.position();
        if (src.getInt() != FILE_MAGIC) throw new GrwFormatException("Not a GameRewind file (bad magic)");
        int version = src.getShort() & 0xFFFF;
        int protocol = src.getShort() & 0xFFFF;
        long created = src.getLong();
        int headerSize = src.getShort() & 0xFFFF;
        if (version > FORMAT_VERSION) {
            throw new GrwFormatException("File was written by a newer GameRewind (format " + version + ")");
        }
        if (headerSize < FILE_HEADER_SIZE) throw new GrwFormatException("Bad file header size " + headerSize);
        src.position(start + headerSize);
        return new FileHeader(version, protocol, created);
    }

    public static void writeSegmentHeader(ByteBuffer dst, int flags, int segmentIndex, int codecId,
                                          long startUs, long endUs, int uncompressedLen, int compressedLen,
                                          int payloadCrc) {
        int start = dst.position();
        dst.putInt(SEGMENT_MAGIC);
        dst.putShort(FORMAT_VERSION);
        dst.putShort((short) flags);
        dst.putInt(segmentIndex);
        dst.put((byte) codecId);
        dst.put((byte) 0).put((byte) 0).put((byte) 0);
        dst.putLong(startUs);
        dst.putLong(endUs);
        dst.putInt(uncompressedLen);
        dst.putInt(compressedLen);
        dst.putInt(payloadCrc);
        dst.putInt(crc(dst, start, SEGMENT_HEADER_SIZE - 4));
    }

    /** Parsed segment header. */
    public record SegmentHeader(int flags, int segmentIndex, int codecId, long startUs, long endUs,
                                int uncompressedLen, int compressedLen, int payloadCrc) {
        public boolean hasKeyframe() {
            return (flags & FLAG_KEYFRAME) != 0;
        }
    }

    /** Reads and validates a segment header (magic, header CRC, sane lengths). Returns null if invalid. */
    public static SegmentHeader tryReadSegmentHeader(ByteBuffer src) {
        int start = src.position();
        if (src.remaining() < SEGMENT_HEADER_SIZE) return null;
        if (src.getInt(start) != SEGMENT_MAGIC) return null;
        int storedCrc = src.getInt(start + SEGMENT_HEADER_SIZE - 4);
        if (crc(src, start, SEGMENT_HEADER_SIZE - 4) != storedCrc) return null;
        src.getInt(); // magic
        int version = src.getShort() & 0xFFFF;
        int flags = src.getShort() & 0xFFFF;
        int index = src.getInt();
        int codec = src.get() & 0xFF;
        src.position(src.position() + 3);
        long startUs = src.getLong();
        long endUs = src.getLong();
        int uLen = src.getInt();
        int cLen = src.getInt();
        int payloadCrc = src.getInt();
        src.getInt(); // header crc
        if (version > FORMAT_VERSION) return null;
        if (uLen < 0 || cLen < 0 || uLen > MAX_SEGMENT_BYTES || cLen > MAX_SEGMENT_BYTES) return null;
        if (endUs < startUs) return null;
        return new SegmentHeader(flags, index, codec, startUs, endUs, uLen, cLen, payloadCrc);
    }

    public static void writeFooter(ByteBuffer dst, long indexOffset, long metadataOffset, int metadataLen) {
        int start = dst.position();
        dst.putLong(indexOffset);
        dst.putLong(metadataOffset);
        dst.putInt(metadataLen);
        dst.putInt(crc(dst, start, 20));
        dst.putInt(0);
        dst.putInt(FOOTER_MAGIC);
    }

    /** Parsed footer. */
    public record Footer(long indexOffset, long metadataOffset, int metadataLen) {}

    /** Returns null if the footer is missing or corrupt. */
    public static Footer tryReadFooter(ByteBuffer src) {
        int start = src.position();
        if (src.remaining() < FOOTER_SIZE) return null;
        if (src.getInt(start + 28) != FOOTER_MAGIC) return null;
        if (src.getInt(start + 20) != crc(src, start, 20)) return null;
        long indexOffset = src.getLong(start);
        long metadataOffset = src.getLong(start + 8);
        int metadataLen = src.getInt(start + 16);
        src.position(start + FOOTER_SIZE);
        if (indexOffset < FILE_HEADER_SIZE || metadataOffset < indexOffset || metadataLen < 0) return null;
        return new Footer(indexOffset, metadataOffset, metadataLen);
    }

    /** CRC32 of {@code len} bytes at absolute {@code offset}; does not move the buffer position. */
    public static int crc(ByteBuffer buf, int offset, int len) {
        CRC32 crc = new CRC32();
        crc.update(buf.duplicate().limit(offset + len).position(offset));
        return (int) crc.getValue();
    }

    /** CRC32 of the remaining bytes; does not move the buffer position. */
    public static int crcRemaining(ByteBuffer buf) {
        CRC32 crc = new CRC32();
        crc.update(buf.duplicate());
        return (int) crc.getValue();
    }
}

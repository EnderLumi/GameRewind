package dev.gamerewind.format;

import java.io.EOFException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Shared low-level helpers for writer, reader and recovery. */
final class GrwIo {
    private GrwIo() {}

    static void writeFully(FileChannel ch, ByteBuffer src, long position) throws IOException {
        while (src.hasRemaining()) {
            position += ch.write(src, position);
        }
    }

    static void readFully(FileChannel ch, ByteBuffer dst, long position) throws IOException {
        while (dst.hasRemaining()) {
            int n = ch.read(dst, position);
            if (n < 0) throw new EOFException("Unexpected end of file at " + position);
            position += n;
        }
    }

    /** Writes index + metadata + footer starting at {@code position}. Returns the new end of file. */
    static long writeTrailer(FileChannel ch, long position, List<IndexEntry> entries, byte[] metadata)
        throws IOException {
        long indexOffset = position;
        ByteBuffer index = ByteBuffer.allocate(8 + entries.size() * GrwFormat.INDEX_ENTRY_SIZE + 4);
        index.putInt(GrwFormat.INDEX_MAGIC);
        index.putInt(entries.size());
        int entriesStart = index.position();
        for (IndexEntry e : entries) {
            index.putLong(e.fileOffset());
            index.putLong(e.startUs());
            index.putLong(e.endUs());
            index.putInt(e.flags());
            index.putInt(e.segmentIndex());
        }
        index.putInt(GrwFormat.crc(index, entriesStart, index.position() - entriesStart));
        index.flip();
        writeFully(ch, index, position);
        position += index.capacity();

        long metadataOffset = position;
        writeFully(ch, ByteBuffer.wrap(metadata), position);
        position += metadata.length;

        ByteBuffer footer = ByteBuffer.allocate(GrwFormat.FOOTER_SIZE);
        GrwFormat.writeFooter(footer, indexOffset, metadataOffset, metadata.length);
        footer.flip();
        writeFully(ch, footer, position);
        position += GrwFormat.FOOTER_SIZE;
        ch.truncate(position);
        return position;
    }

    /** Reads the trailer. Returns null when footer or index are missing/corrupt. */
    static Trailer tryReadTrailer(FileChannel ch, long fileSize) throws IOException {
        if (fileSize < GrwFormat.FILE_HEADER_SIZE + 8 + 4 + GrwFormat.FOOTER_SIZE) return null;
        ByteBuffer fb = ByteBuffer.allocate(GrwFormat.FOOTER_SIZE);
        readFully(ch, fb, fileSize - GrwFormat.FOOTER_SIZE);
        fb.flip();
        GrwFormat.Footer footer = GrwFormat.tryReadFooter(fb);
        if (footer == null) return null;
        long trailerEnd = fileSize - GrwFormat.FOOTER_SIZE;
        if (footer.metadataOffset() + footer.metadataLen() != trailerEnd) return null;
        long indexLen = footer.metadataOffset() - footer.indexOffset();
        if (indexLen < 12 || indexLen > Integer.MAX_VALUE) return null;
        ByteBuffer ib = ByteBuffer.allocate((int) indexLen);
        readFully(ch, ib, footer.indexOffset());
        ib.flip();
        if (ib.getInt() != GrwFormat.INDEX_MAGIC) return null;
        int count = ib.getInt();
        if (count < 0 || 8L + (long) count * GrwFormat.INDEX_ENTRY_SIZE + 4 != indexLen) return null;
        int entriesStart = ib.position();
        int crc = GrwFormat.crc(ib, entriesStart, count * GrwFormat.INDEX_ENTRY_SIZE);
        List<IndexEntry> entries = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            entries.add(new IndexEntry(ib.getLong(), ib.getLong(), ib.getLong(), ib.getInt(), ib.getInt()));
        }
        if (ib.getInt() != crc) return null;
        ByteBuffer mb = ByteBuffer.allocate(footer.metadataLen());
        readFully(ch, mb, footer.metadataOffset());
        return new Trailer(entries, mb.array(), footer.indexOffset());
    }

    record Trailer(List<IndexEntry> entries, byte[] metadata, long indexOffset) {
        String metadataString() {
            return new String(metadata, StandardCharsets.UTF_8);
        }
    }

    /** Result of scanning segments sequentially from the file header on. */
    record ScanResult(List<IndexEntry> entries, long validEnd, boolean stoppedEarly) {}

    /**
     * Walks segments from the start, validating header CRC, bounds and payload CRC.
     * Stops at the first invalid segment (or at {@code stopAt}, e.g. the index offset).
     */
    static ScanResult scan(FileChannel ch, long stopAt) throws IOException {
        List<IndexEntry> entries = new ArrayList<>();
        long pos = GrwFormat.FILE_HEADER_SIZE;
        ByteBuffer hb = ByteBuffer.allocate(GrwFormat.SEGMENT_HEADER_SIZE);
        ByteBuffer payload = ByteBuffer.allocate(64 * 1024);
        boolean early = false;
        while (pos + GrwFormat.SEGMENT_HEADER_SIZE <= stopAt) {
            hb.clear();
            readFully(ch, hb, pos);
            hb.flip();
            GrwFormat.SegmentHeader h = GrwFormat.tryReadSegmentHeader(hb);
            if (h == null) {
                early = true;
                break;
            }
            long end = pos + GrwFormat.SEGMENT_HEADER_SIZE + h.compressedLen();
            if (end > stopAt) {
                early = true;
                break;
            }
            if (payload.capacity() < h.compressedLen()) payload = ByteBuffer.allocate(h.compressedLen());
            payload.clear().limit(h.compressedLen());
            readFully(ch, payload, pos + GrwFormat.SEGMENT_HEADER_SIZE);
            payload.flip();
            if (GrwFormat.crcRemaining(payload) != h.payloadCrc()) {
                early = true;
                break;
            }
            entries.add(new IndexEntry(pos, h.startUs(), h.endUs(), h.flags(), h.segmentIndex()));
            pos = end;
        }
        if (!early && pos != stopAt) early = true;
        return new ScanResult(entries, pos, early);
    }
}

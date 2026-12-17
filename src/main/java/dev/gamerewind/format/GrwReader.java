package dev.gamerewind.format;

import java.io.Closeable;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;

/**
 * Random access to the segments of a {@code .grw} file. Not thread-safe (one reader per thread; the replay
 * prefetch thread opens its own). Segment payloads are decompressed into a reused direct buffer.
 */
public final class GrwReader implements Closeable {
    private final Path path;
    private final FileChannel channel;
    private final GrwFormat.FileHeader header;
    private final List<IndexEntry> segments;
    private final byte[] metadata;
    private final boolean scanned;
    private final ByteBuffer headerBuf = ByteBuffer.allocate(GrwFormat.SEGMENT_HEADER_SIZE);
    private ByteBuffer compressed = ByteBuffer.allocateDirect(256 * 1024);
    private ByteBuffer payload = ByteBuffer.allocateDirect(1024 * 1024);
    private Codec codec;

    private GrwReader(Path path, FileChannel channel, GrwFormat.FileHeader header, List<IndexEntry> segments,
                      byte[] metadata, boolean scanned) {
        this.path = path;
        this.channel = channel;
        this.header = header;
        this.segments = List.copyOf(segments);
        this.metadata = metadata;
        this.scanned = scanned;
    }

    /** Opens a finished file. Throws {@link GrwFormatException} if footer or index are damaged. */
    public static GrwReader open(Path path) throws IOException {
        return open(path, false);
    }

    /**
     * Opens a file; if footer/index are missing (unfinished {@code .part} file) the segments are found by
     * scanning instead. The file is never modified (use {@link GrwRecovery} for that).
     */
    public static GrwReader openLenient(Path path) throws IOException {
        return open(path, true);
    }

    private static GrwReader open(Path path, boolean lenient) throws IOException {
        FileChannel ch = FileChannel.open(path, StandardOpenOption.READ);
        try {
            long size = ch.size();
            if (size < GrwFormat.FILE_HEADER_SIZE) throw new GrwFormatException("File too small: " + path);
            ByteBuffer fh = ByteBuffer.allocate(GrwFormat.FILE_HEADER_SIZE);
            GrwIo.readFully(ch, fh, 0);
            fh.flip();
            GrwFormat.FileHeader header = GrwFormat.readFileHeader(fh);
            GrwIo.Trailer trailer = GrwIo.tryReadTrailer(ch, size);
            if (trailer != null) {
                return new GrwReader(path, ch, header, trailer.entries(), trailer.metadata(), false);
            }
            if (!lenient) throw new GrwFormatException("File is incomplete or damaged (no valid index): " + path);
            GrwIo.ScanResult scan = GrwIo.scan(ch, size);
            return new GrwReader(path, ch, header, scan.entries(), new byte[0], true);
        } catch (IOException | RuntimeException e) {
            ch.close();
            throw e;
        }
    }

    public Path path() {
        return path;
    }

    public GrwFormat.FileHeader fileHeader() {
        return header;
    }

    /** All segments in file order. */
    public List<IndexEntry> segments() {
        return segments;
    }

    /** UTF-8 JSON metadata ("" when the file was opened by scanning). */
    public String metadataJson() {
        return new String(metadata, StandardCharsets.UTF_8);
    }

    /** True if the index was rebuilt by scanning (file was not finished properly). */
    public boolean wasScanned() {
        return scanned;
    }

    public long firstStartUs() {
        return segments.isEmpty() ? 0 : segments.getFirst().startUs();
    }

    public long lastEndUs() {
        return segments.isEmpty() ? 0 : segments.getLast().endUs();
    }

    /** Index of the last segment with a keyframe whose start is at or before {@code timeUs}, or -1. */
    public int keyframeSegmentAtOrBefore(long timeUs) {
        int found = -1;
        for (int i = 0; i < segments.size(); i++) {
            IndexEntry e = segments.get(i);
            if (e.startUs() > timeUs) break;
            if (e.hasKeyframe()) found = i;
        }
        return found;
    }

    public GrwFormat.SegmentHeader readSegmentHeader(int i) throws IOException {
        IndexEntry e = segments.get(i);
        headerBuf.clear();
        GrwIo.readFully(channel, headerBuf, e.fileOffset());
        headerBuf.flip();
        GrwFormat.SegmentHeader h = GrwFormat.tryReadSegmentHeader(headerBuf);
        if (h == null) throw new GrwFormatException("Damaged segment header #" + i + " in " + path);
        return h;
    }

    /** A segment as stored: its header and the compressed payload (checksum verified). */
    public record RawSegment(GrwFormat.SegmentHeader header, ByteBuffer compressed) {}

    /**
     * Reads segment {@code i} without decompressing it (for copying it into another file). The returned buffer is
     * a fresh heap buffer.
     */
    public RawSegment readRaw(int i) throws IOException {
        GrwFormat.SegmentHeader h = readSegmentHeader(i);
        IndexEntry e = segments.get(i);
        ByteBuffer data = ByteBuffer.allocate(h.compressedLen());
        GrwIo.readFully(channel, data, e.fileOffset() + GrwFormat.SEGMENT_HEADER_SIZE);
        data.flip();
        if (GrwFormat.crcRemaining(data) != h.payloadCrc()) {
            throw new GrwFormatException("Checksum mismatch in segment #" + i + " of " + path);
        }
        return new RawSegment(h, data);
    }

    /**
     * Reads, verifies and decompresses segment {@code i}. The returned buffer (position 0, limit = payload
     * length) is reused by the next call.
     */
    public ByteBuffer readPayload(int i) throws IOException {
        GrwFormat.SegmentHeader h = readSegmentHeader(i);
        IndexEntry e = segments.get(i);
        if (compressed.capacity() < h.compressedLen()) compressed = ByteBuffer.allocateDirect(h.compressedLen());
        compressed.clear().limit(h.compressedLen());
        GrwIo.readFully(channel, compressed, e.fileOffset() + GrwFormat.SEGMENT_HEADER_SIZE);
        compressed.flip();
        if (GrwFormat.crcRemaining(compressed) != h.payloadCrc()) {
            throw new GrwFormatException("Checksum mismatch in segment #" + i + " of " + path);
        }
        if (codec == null || codec.id() != h.codecId()) {
            if (codec != null) codec.close();
            codec = Codecs.create(h.codecId());
        }
        if (payload.capacity() < h.uncompressedLen()) payload = ByteBuffer.allocateDirect(h.uncompressedLen());
        payload.clear();
        codec.decompress(compressed, payload, h.uncompressedLen());
        payload.flip();
        return payload;
    }

    @Override
    public void close() throws IOException {
        if (codec != null) codec.close();
        channel.close();
    }
}

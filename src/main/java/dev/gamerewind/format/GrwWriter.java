package dev.gamerewind.format;

import java.io.Closeable;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;

/**
 * Appends already-compressed segments to a {@code .grw} file, then writes index, metadata and footer.
 * Sequential writes only, no fsync per segment (spec 5.5). Not thread-safe: use from one IO thread.
 * Until {@link #finish} the file has no footer; {@link GrwRecovery} can repair it after a crash.
 */
public final class GrwWriter implements Closeable {
    private final Path path;
    private final FileChannel channel;
    private final ByteBuffer headerBuf = ByteBuffer.allocate(GrwFormat.SEGMENT_HEADER_SIZE);
    private final List<IndexEntry> entries = new ArrayList<>();
    private long position;
    private boolean closed;

    private GrwWriter(Path path, FileChannel channel) {
        this.path = path;
        this.channel = channel;
    }

    /** Creates (or truncates) the file and writes the file header. */
    public static GrwWriter create(Path path, long createdAtMs) throws IOException {
        Path parent = path.toAbsolutePath().getParent();
        if (parent != null) Files.createDirectories(parent);
        FileChannel ch = FileChannel.open(path, StandardOpenOption.CREATE, StandardOpenOption.WRITE,
            StandardOpenOption.TRUNCATE_EXISTING);
        GrwWriter w = new GrwWriter(path, ch);
        ByteBuffer fh = ByteBuffer.allocate(GrwFormat.FILE_HEADER_SIZE);
        GrwFormat.writeFileHeader(fh, createdAtMs);
        fh.flip();
        try {
            GrwIo.writeFully(ch, fh, 0);
        } catch (IOException e) {
            ch.close();
            throw e;
        }
        w.position = GrwFormat.FILE_HEADER_SIZE;
        return w;
    }

    public Path path() {
        return path;
    }

    /**
     * Appends a compressed segment. {@code compressed} is read from position to limit and is not modified
     * (a duplicate is used). The segment gets the next file-local index.
     */
    public void appendSegment(int flags, int codecId, long startUs, long endUs, int uncompressedLen,
                              int payloadCrc, ByteBuffer compressed) throws IOException {
        ensureOpen();
        ByteBuffer data = compressed.duplicate();
        int fileIndex = entries.size();
        headerBuf.clear();
        GrwFormat.writeSegmentHeader(headerBuf, flags, fileIndex, codecId, startUs, endUs, uncompressedLen,
            data.remaining(), payloadCrc);
        headerBuf.flip();
        long offset = position;
        GrwIo.writeFully(channel, headerBuf, position);
        position += GrwFormat.SEGMENT_HEADER_SIZE;
        int len = data.remaining();
        GrwIo.writeFully(channel, data, position);
        position += len;
        entries.add(new IndexEntry(offset, startUs, endUs, flags, fileIndex));
    }

    public int segmentCount() {
        return entries.size();
    }

    public long bytesWritten() {
        return position;
    }

    /** Session time of the first segment, or -1 if none. */
    public long firstStartUs() {
        return entries.isEmpty() ? -1 : entries.getFirst().startUs();
    }

    public long lastEndUs() {
        return entries.isEmpty() ? -1 : entries.getLast().endUs();
    }

    /** Writes index, metadata (UTF-8 JSON) and footer, flushes to disk and closes the file. */
    public void finish(byte[] metadataJson) throws IOException {
        ensureOpen();
        try {
            position = GrwIo.writeTrailer(channel, position, entries, metadataJson);
            channel.force(true);
        } finally {
            closed = true;
            channel.close();
        }
    }

    /** Closes without a trailer (the file stays recoverable). */
    @Override
    public void close() throws IOException {
        if (closed) return;
        closed = true;
        channel.close();
    }

    private void ensureOpen() throws IOException {
        if (closed) throw new IOException("writer closed: " + path);
    }

    /** Renames {@code from} to {@code to}, atomically where the file system supports it. */
    public static void moveIntoPlace(Path from, Path to) throws IOException {
        try {
            Files.move(from, to, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(from, to, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}

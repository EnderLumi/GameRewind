package dev.gamerewind.replay;

import dev.gamerewind.core.Log;
import dev.gamerewind.format.GrwFormatException;
import dev.gamerewind.format.GrwReader;
import dev.gamerewind.format.IndexEntry;
import dev.gamerewind.format.RecordCursor;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Sequential access to the records of a recording for playback. Segments are read and decompressed on a
 * background thread ({@code GameRewind-ReplayLoader}) one segment ahead, so the client thread only iterates
 * records that are already in memory (spec 8.2). {@link #seekToSegment} jumps to another segment (keyframes).
 * Not thread-safe: use from the client thread only.
 */
public final class ReplayStream implements AutoCloseable {
    private record Loaded(int index, long startUs, ByteBuffer payload) {}

    private final ExecutorService loader;
    private final GrwReader reader;      // used on the loader thread only (after open)
    private final List<IndexEntry> segments;
    private final String metadata;
    private CompletableFuture<Loaded> next;
    private int nextIndex;
    private final RecordCursor cursor = new RecordCursor();
    private final RecordCursor lookCursor = new RecordCursor();

    /** Sees records ahead of the playback ({@link #lookAhead}). Returns false to stop. */
    public interface RecordVisitor {
        boolean visit(byte type, long timeUs, ByteBuffer buf, int index, int length);
    }
    private boolean hasCurrent;
    private boolean finished;

    private ReplayStream(ExecutorService loader, GrwReader reader) {
        this.loader = loader;
        this.reader = reader;
        this.segments = reader.segments();
        this.metadata = reader.metadataJson();
        this.cursor.reset(ByteBuffer.allocate(0), 0);
        prefetch();
    }

    public static ReplayStream open(Path file) throws IOException {
        ExecutorService loader = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "GameRewind-ReplayLoader");
            t.setDaemon(true);
            return t;
        });
        try {
            GrwReader reader = loader.submit(() -> GrwReader.openLenient(file)).get();
            return new ReplayStream(loader, reader);
        } catch (Exception e) {
            loader.shutdownNow();
            Throwable cause = e.getCause() != null ? e.getCause() : e;
            if (cause instanceof IOException io) throw io;
            throw new IOException(cause);
        }
    }

    public String metadataJson() {
        return metadata;
    }

    public long firstUs() {
        return segments.isEmpty() ? 0 : segments.getFirst().startUs();
    }

    public long lastUs() {
        return segments.isEmpty() ? 0 : segments.getLast().endUs();
    }

    public int segmentCount() {
        return segments.size();
    }

    public long segmentStartUs(int i) {
        return segments.get(i).startUs();
    }

    /** Index of the last segment that starts with a keyframe at or before {@code timeUs}, or -1. */
    public int keyframeSegmentAtOrBefore(long timeUs) {
        int found = -1;
        for (int i = 0; i < segments.size(); i++) {
            IndexEntry e = segments.get(i);
            if (e.startUs() > timeUs) break;
            if (e.hasKeyframe()) found = i;
        }
        return found;
    }

    /**
     * Continues reading at the start of segment {@code i}. A segment that is still being loaded in the
     * background is simply not used.
     */
    public void seekToSegment(int i) {
        if (i < 0 || i >= segments.size()) throw new IndexOutOfBoundsException("segment " + i);
        if (next != null) next.cancel(false);
        nextIndex = i;
        hasCurrent = false;
        finished = false;
        cursor.reset(ByteBuffer.allocate(0), 0);
        prefetch();
    }

    private void prefetch() {
        if (nextIndex >= segments.size()) {
            next = null;
            return;
        }
        int i = nextIndex++;
        next = CompletableFuture.supplyAsync(() -> {
            try {
                ByteBuffer p = reader.readPayload(i);
                ByteBuffer copy = ByteBuffer.allocate(p.remaining());
                copy.put(p).flip();
                return new Loaded(i, segments.get(i).startUs(), copy);
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        }, loader);
    }

    /** Makes the next record current. Returns false at the end of the recording. May wait for the loader. */
    public boolean peek() {
        if (hasCurrent) return true;
        if (finished) return false;
        while (true) {
            try {
                if (cursor.next()) {
                    hasCurrent = true;
                    return true;
                }
            } catch (GrwFormatException e) {
                Log.warn("Damaged record in replay, skipping rest of segment: " + e.getMessage());
            }
            if (next == null) {
                finished = true;
                return false;
            }
            try {
                Loaded l = next.join();
                prefetch();
                cursor.reset(l.payload(), l.startUs());
            } catch (RuntimeException e) {
                Log.warn("Could not read a replay segment, skipping it", e);
                prefetch();
            }
        }
    }

    public byte type() {
        return cursor.type();
    }

    public long timeUs() {
        return cursor.timeUs();
    }

    public ByteBuffer buffer() {
        return cursor.buffer();
    }

    public int index() {
        return cursor.payloadIndex();
    }

    public int length() {
        return cursor.length();
    }

    public void advance() {
        hasCurrent = false;
    }

    /**
     * Shows the records that come next (not applied yet) up to {@code untilUs} without moving the stream: the rest
     * of the current segment and the next segment if the loader already has it (never waits). Used to know where a
     * player will be shortly (the replay can look into the future, a live game cannot).
     */
    public void lookAhead(long untilUs, RecordVisitor visitor) {
        lookAhead(untilUs, visitor, false);
    }

    /**
     * {@code waitForNext}: also wait for the next segment if the loader is still reading it (only where a short
     * wait is fine, e.g. while a replay starts).
     */
    public void lookAhead(long untilUs, RecordVisitor visitor, boolean waitForNext) {
        if (finished || !hasCurrent) return;
        if (cursor.timeUs() > untilUs) return;
        if (!visitor.visit(cursor.type(), cursor.timeUs(), cursor.buffer(), cursor.payloadIndex(), cursor.length())) return;
        if (!scan(cursor.buffer().duplicate(), cursor.segmentStartUs(), untilUs, visitor)) return;
        CompletableFuture<Loaded> n = next;
        if (n == null || n.isCompletedExceptionally() || !waitForNext && !n.isDone()) return;
        Loaded l;
        try {
            l = n.join();
        } catch (RuntimeException e) {
            return;
        }
        if (l != null) scan(l.payload().duplicate(), l.startUs(), untilUs, visitor);
    }

    private boolean scan(ByteBuffer payload, long startUs, long untilUs, RecordVisitor visitor) {
        lookCursor.reset(payload, startUs);
        try {
            while (lookCursor.next()) {
                if (lookCursor.timeUs() > untilUs) return false;
                if (!visitor.visit(lookCursor.type(), lookCursor.timeUs(), lookCursor.buffer(), lookCursor.payloadIndex(),
                    lookCursor.length())) return false;
            }
        } catch (GrwFormatException e) {
            return false;
        }
        return true;
    }

    @Override
    public void close() {
        loader.shutdownNow();
        try {
            loader.awaitTermination(2, java.util.concurrent.TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        try {
            reader.close();
        } catch (IOException e) {
            Log.warn("Could not close replay file", e);
        }
    }
}

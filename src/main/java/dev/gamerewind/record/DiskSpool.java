package dev.gamerewind.record;

import dev.gamerewind.core.Log;
import dev.gamerewind.format.GrwWriter;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Streams the segments of an active recording (manual or automatic game recording) to disk (spec 5.5).
 * Control methods are called on the recorder thread; all file work runs on the {@link IoWorker}.
 */
public final class DiskSpool {
    /** What was written, handed to the metadata function before the trailer is written. */
    public record Stats(int segments, long firstStartUs, long lastEndUs, long bytes) {
        public long durationMs() {
            return segments == 0 ? 0 : (lastEndUs - firstStartUs) / 1000;
        }
    }

    /** Outcome of a finished recording, delivered on the IO thread. */
    public record Result(Path file, boolean ok, int segments, long firstStartUs, long lastEndUs, long bytes,
                         IOException error) {}

    private final IoWorker io;
    private boolean active;          // recorder thread
    private GrwWriter writer;        // IO thread
    private IOException failure;     // IO thread

    public DiskSpool(IoWorker io) {
        this.io = io;
    }

    public boolean isActive() {
        return active;
    }

    /**
     * Starts a recording into {@code target}.part, beginning with {@code backlog} (segments from the last
     * keyframe, so the recording gets a few seconds of lead-in and a valid starting state).
     */
    public void start(Path target, long createdAtMs, List<SealedSegment> backlog) {
        if (active) throw new IllegalStateException("already recording");
        active = true;
        Path part = partOf(target);
        io.execute(() -> {
            failure = null;
            try {
                writer = GrwWriter.create(part, createdAtMs);
                for (SealedSegment s : backlog) SegmentFiles.append(writer, s);
            } catch (IOException e) {
                fail(e);
            }
        });
    }

    /** Appends a newly sealed segment if a recording is active. */
    public void onSegment(SealedSegment s) {
        if (!active) return;
        io.execute(() -> {
            if (writer == null || failure != null) return;
            try {
                SegmentFiles.append(writer, s);
            } catch (IOException e) {
                fail(e);
            }
        });
    }

    /**
     * Finishes the recording: writes index + metadata, renames {@code .part} to {@code target}.
     * {@code metadata} is evaluated on the IO thread after the last segment was written.
     */
    public void finish(Path target, Function<Stats, byte[]> metadata, Consumer<Result> done) {
        if (!active) return;
        active = false;
        io.execute(() -> {
            GrwWriter w = writer;
            writer = null;
            if (w == null) {
                done.accept(new Result(target, false, 0, 0, 0, 0, failure));
                return;
            }
            int count = w.segmentCount();
            long first = w.firstStartUs();
            long last = w.lastEndUs();
            try {
                if (failure != null) throw failure;
                w.finish(metadata.apply(new Stats(count, first, last, w.bytesWritten())));
                long bytes = w.bytesWritten();
                GrwWriter.moveIntoPlace(w.path(), target);
                done.accept(new Result(target, true, count, first, last, bytes, null));
            } catch (IOException e) {
                Log.error("Could not finish recording " + target, e);
                closeQuietly(w);
                done.accept(new Result(target, false, count, first, last, 0, e));
            }
        });
    }

    /** Stops without finishing; the {@code .part} file is deleted. */
    public void abort(Path target) {
        if (!active) return;
        active = false;
        io.execute(() -> {
            GrwWriter w = writer;
            writer = null;
            if (w != null) closeQuietly(w);
            try {
                Files.deleteIfExists(partOf(target));
            } catch (IOException e) {
                Log.warn("Could not delete " + partOf(target), e);
            }
        });
    }

    private void fail(IOException e) {
        if (failure == null) Log.error("Recording write failed", e);
        failure = e;
    }

    private static void closeQuietly(GrwWriter w) {
        try {
            w.close();
        } catch (IOException ignored) {
            // nothing more to do
        }
    }

    public static Path partOf(Path target) {
        return target.resolveSibling(target.getFileName() + ".part");
    }
}

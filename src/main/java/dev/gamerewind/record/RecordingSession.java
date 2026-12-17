package dev.gamerewind.record;

import dev.gamerewind.capture.SpscByteRing;
import dev.gamerewind.core.Log;
import dev.gamerewind.format.Codec;

import java.nio.file.Path;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Everything that belongs to one server connection: the two capture rings, the recorder thread, the RAM
 * segment ring (clips / lead-in for recordings) and the disk spool. Minecraft-independent.
 *
 * <p>Threads: {@link #networkRing()} is written only by the Netty thread, {@link #mainRing()} only by the
 * client thread. Control methods may be called from the client thread (start/stop) or the Netty thread
 * ({@link #close}); the work itself always runs on the recorder thread, file IO on the {@link IoWorker}.
 */
public final class RecordingSession {
    /** Tunables chosen from the config when the connection starts. */
    public record Settings(int networkRingBytes, int mainRingBytes, long bufferMaxBytes, long clipLengthUs,
                           RecorderSettings recorder) {
        public static Settings defaults() {
            return new Settings(8 << 20, 4 << 20, 256L << 20, 30_000_000L, RecorderSettings.defaults());
        }
    }

    private final SpscByteRing network;
    private final SpscByteRing main;
    private final Recorder recorder;
    private final SegmentRing ring;
    private final DiskSpool spool;
    private final Codec codec;
    private final long startWallMs = System.currentTimeMillis();
    private final long startNanos = System.nanoTime();

    private volatile Path recordingTarget;
    private volatile long recordingStartWallMs;
    private volatile long recordingStartUs;
    private volatile boolean closed;

    public RecordingSession(Settings settings, Codec codec, IoWorker io) {
        this.network = new SpscByteRing("network", settings.networkRingBytes());
        this.main = new SpscByteRing("main", settings.mainRingBytes());
        this.ring = new SegmentRing(settings.bufferMaxBytes(), settings.clipLengthUs());
        this.spool = new DiskSpool(io);
        this.codec = codec;
        this.recorder = new Recorder(network, main, codec, settings.recorder(), startNanos, s -> {
            ring.add(s);
            spool.onSegment(s);
        });
        recorder.start();
    }

    public SpscByteRing networkRing() {
        return network;
    }

    public SpscByteRing mainRing() {
        return main;
    }

    public Recorder recorder() {
        return recorder;
    }

    public RecorderMetrics metrics() {
        return recorder.metrics();
    }

    public long startWallMs() {
        return startWallMs;
    }

    public boolean isClosed() {
        return closed;
    }

    public boolean isRecording() {
        return recordingTarget != null;
    }

    public long recordingStartWallMs() {
        return recordingStartWallMs;
    }

    /** Session time (µs) when the active/last recording was started: where the viewer begins playing. */
    public long recordingStartUs() {
        return recordingStartUs;
    }

    /** Bytes held by the RAM ring (racy read, statistics only). */
    public long bufferBytes() {
        return ring.bytes();
    }

    /**
     * Starts writing to {@code target} (plus {@code .part} while running). The file begins at the newest
     * keyframe in RAM, so it contains a valid start state and a few seconds of lead-in.
     */
    public boolean startRecording(Path target) {
        if (closed || recordingTarget != null) return false;
        recordingTarget = target;
        recordingStartWallMs = System.currentTimeMillis();
        recordingStartUs = recorder.nowUs();
        long created = recordingStartWallMs;
        recorder.submit(() -> {
            recorder.sealNow();
            var backlog = ring.fromLastKeyframe();
            if (backlog.isEmpty() && ring.size() > 0) {
                Log.warn("No keyframe in memory; recording starts without a start state");
            }
            spool.start(target, created, backlog);
        });
        return true;
    }

    /** Stops the active recording; {@code done} runs on the IO thread once the file is complete. */
    public boolean stopRecording(Function<DiskSpool.Stats, byte[]> metadata, Consumer<DiskSpool.Result> done) {
        Path target = recordingTarget;
        if (target == null) return false;
        recordingTarget = null;
        recorder.submit(() -> {
            recorder.sealNow();
            spool.finish(target, metadata, done);
        });
        return true;
    }

    /** Stops the active recording and throws it away (a match that never began, M7): the {@code .part} file is deleted. */
    public boolean cancelRecording() {
        Path target = recordingTarget;
        if (target == null || closed) return false;
        recordingTarget = null;
        recorder.submit(() -> spool.abort(target));
        return true;
    }

    /** Result of a clip request; delivered on the IO thread. */
    public record ClipResult(Path file, boolean ok, boolean shortened, long viewStartUs, long endUs, long bytes,
                             String error) {}

    /**
     * Saves the last {@code lengthUs} as a finished file (spec 12): the current segment is sealed, the segments
     * from the newest keyframe at or before {@code now - length} are taken from RAM and written by the IO
     * thread. Only already-compressed bytes are copied. {@code metadata} receives the view start (session µs).
     */
    public void saveClip(long lengthUs, Path target, java.util.function.LongFunction<byte[]> metadata,
                         Consumer<ClipResult> done, IoWorker io) {
        if (closed) return;
        long created = System.currentTimeMillis();
        recorder.submit(() -> {
            recorder.sealNow();
            long now = recorder.nowUs();
            SegmentRing.Selection sel = ring.selectFrom(now - lengthUs);
            if (sel.isEmpty()) {
                io.execute(() -> done.accept(new ClipResult(target, false, true, 0, 0, 0, "empty buffer")));
                return;
            }
            long viewStart = sel.viewStartUs();
            long end = sel.segments().getLast().endUs;
            io.execute(() -> {
                try {
                    SegmentFiles.writeFile(target, sel.segments(), created, metadata.apply(viewStart));
                    done.accept(new ClipResult(target, true, sel.shortened(), viewStart, end,
                        java.nio.file.Files.size(target), null));
                } catch (java.io.IOException e) {
                    Log.error("Could not save clip " + target, e);
                    done.accept(new ClipResult(target, false, sel.shortened(), viewStart, end, 0, e.getMessage()));
                }
            });
        });
    }

    /**
     * Ends the session (connection closed). Non-blocking. If a recording is active it is finished with
     * {@code metadata} after the very last packet, and {@code done} is called on the IO thread.
     */
    public void close(Function<DiskSpool.Stats, byte[]> metadata, Consumer<DiskSpool.Result> done) {
        if (closed) return;
        closed = true;
        Path target = recordingTarget;
        recordingTarget = null;
        recorder.shutdown(() -> {
            if (target != null) spool.finish(target, metadata, done);
            ring.clear();
            codec.close(); // last use was the final seal, on this same thread
        });
    }
}

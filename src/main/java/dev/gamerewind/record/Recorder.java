package dev.gamerewind.record;

import dev.gamerewind.capture.SpscByteRing;
import dev.gamerewind.core.Log;
import dev.gamerewind.format.Codec;
import dev.gamerewind.format.GrwFormat;
import dev.gamerewind.format.RecordType;
import dev.gamerewind.keyframe.KeyframeSink;
import dev.gamerewind.keyframe.WorldState;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.locks.LockSupport;

/**
 * The single recorder thread (spec 5.1): drains the network ring (Netty thread) and the main ring (client
 * thread: own-player packets, camera, keyframe snapshots), merges them into one ordered stream, builds
 * segments and hands every sealed segment to the {@link Listener} (RAM ring and, while recording, the disk
 * spool). It never does file IO itself.
 *
 * <p>Ordering: records are merged by timestamp, but only once they are {@code orderingLagNanos} old, so a
 * record that was timestamped earlier but committed a bit later still lands in order.
 *
 * <p>Keyframes (spec 5.3): every record that goes into a segment also updates a {@link WorldState}, which
 * knows the full client state at exactly that point of the stream. Every {@code keyframeIntervalUs}
 * (and 2 s after a world change) the state is written as a keyframe right there: the current segment is
 * sealed and the new one, flagged {@link GrwFormat#FLAG_KEYFRAME}, starts with {@code KEYFRAME_BEGIN}.
 * No work on the client thread is needed for this (see ARCHITECTURE.md "Keyframes").
 */
public final class Recorder implements Runnable {
    /** Receives sealed segments, on the recorder thread. Must return quickly. */
    public interface Listener {
        void onSegment(SealedSegment segment);
    }

    private final SpscByteRing network;
    private final SpscByteRing main;
    private final SegmentBuilder builder;
    private final RecorderSettings settings;
    private final Listener listener;
    private final RecorderMetrics metrics = new RecorderMetrics();
    private final ConcurrentLinkedQueue<Runnable> commands = new ConcurrentLinkedQueue<>();
    private final long sessionStartNanos;
    /** Client state for keyframes; null when keyframes are switched off. */
    private final WorldState world;
    private final KeyframeSink keyframeSink = this::appendKeyframeRecord;

    private volatile boolean running;
    private volatile Runnable afterShutdown;
    private Thread thread;

    private boolean firstSegment = true;
    private boolean keyframesArmed;
    private long nextKeyframeUs = Long.MAX_VALUE;
    private long keyframeTimeUs;
    private long lastDropped;
    private long cpuSampleNanos;
    private long cpuSampleThreadNanos;

    public Recorder(SpscByteRing network, SpscByteRing main, Codec codec, RecorderSettings settings,
                    long sessionStartNanos, Listener listener) {
        this.network = network;
        this.main = main;
        this.builder = new SegmentBuilder(codec);
        this.settings = settings;
        this.listener = listener;
        this.sessionStartNanos = sessionStartNanos;
        this.world = settings.keyframeIntervalUs() > 0 ? new WorldState() : null;
    }

    /** Delay of the keyframe after a world change, so the new position and the first chunks are in it. */
    static final long WORLD_CHANGE_KEYFRAME_DELAY_US = 2_000_000L;

    public RecorderMetrics metrics() {
        return metrics;
    }

    /** Session clock in microseconds (same clock as segment times). */
    public long nowUs() {
        return toSessionUs(System.nanoTime());
    }

    public long toSessionUs(long nanoTime) {
        return (nanoTime - sessionStartNanos) / 1000L;
    }

    public synchronized void start() {
        if (thread != null) return;
        running = true;
        thread = new Thread(this, "GameRewind-Recorder");
        thread.setDaemon(true);
        thread.setPriority(Thread.NORM_PRIORITY - 1);
        thread.start();
    }

    /** Stops the thread after draining everything and sealing the last segment, and waits for it (tests). */
    public void stopAndFlush() throws InterruptedException {
        Thread t;
        synchronized (this) {
            t = thread;
            running = false;
        }
        if (t == null) return;
        LockSupport.unpark(t);
        t.join(10_000);
    }

    public boolean isRunning() {
        return running;
    }

    /**
     * Non-blocking stop (safe to call from the Netty thread): the recorder drains everything, seals the last
     * segment (delivered to the listener as usual) and then runs {@code after} on its own thread.
     */
    public void shutdown(Runnable after) {
        afterShutdown = after;
        Thread t;
        synchronized (this) {
            t = thread;
            running = false;
        }
        if (t != null) {
            LockSupport.unpark(t);
        } else if (after != null) {
            after.run();
        }
    }

    /** Runs {@code command} on the recorder thread (e.g. "seal now and save a clip"). */
    public void submit(Runnable command) {
        commands.add(command);
        Thread t = thread;
        if (t != null) LockSupport.unpark(t);
    }

    /**
     * Takes in everything that has arrived so far (ignoring the ordering lag) and seals the current segment
     * immediately. Recorder thread only, i.e. inside a submitted command (start/stop/clip).
     */
    public void sealNow() {
        drain(true);
        if (!builder.isEmpty()) seal();
    }

    @Override
    public void run() {
        ThreadMXBean mx = ManagementFactory.getThreadMXBean();
        boolean cpuTime = mx.isCurrentThreadCpuTimeSupported();
        try {
            while (running) {
                int n = drain(false);
                n += runCommands();
                checkSegmentAge();
                if (cpuTime) sampleCpu(mx);
                if (n == 0) LockSupport.parkNanos(settings.idleParkNanos());
            }
            drain(true);
            runCommands();
            sealNow();
        } catch (Throwable t) {
            Log.error("Recorder thread crashed; recording stopped", t);
        }
        Runnable after = afterShutdown;
        if (after != null) {
            try {
                after.run();
            } catch (Throwable t) {
                Log.error("Recorder shutdown hook failed", t);
            }
        }
    }

    private int runCommands() {
        int n = 0;
        Runnable r;
        while ((r = commands.poll()) != null) {
            try {
                r.run();
            } catch (Throwable t) {
                Log.error("Recorder command failed", t);
            }
            n++;
        }
        return n;
    }

    /** One drain pass. {@code ignoreLag}: take records regardless of the ordering lag (start/stop/clip, shutdown). */
    int drain(boolean ignoreLag) {
        int processed = 0;
        long lagLimit = System.nanoTime() - settings.orderingLagNanos();
        int max = ignoreLag ? Integer.MAX_VALUE : settings.maxRecordsPerDrain();
        while (processed < max) {
            boolean hasNet = network.peek();
            boolean hasMain = main.peek();
            if (!hasNet && !hasMain) break;
            long tNet = hasNet ? network.value() : Long.MAX_VALUE;
            long tMain = hasMain ? main.value() : Long.MAX_VALUE;
            boolean takeNet = !hasMain || hasNet && tNet - tMain <= 0;
            long t = takeNet ? tNet : tMain;
            if (!ignoreLag && t - lagLimit > 0) break;
            emit(takeNet ? network : main);
            if (takeNet) metrics.networkRecords++;
            processed++;
        }
        if (processed > 0) updateDropped();
        return processed;
    }

    private long lastTimeUs;

    private void emit(SpscByteRing ring) {
        long timeUs = toSessionUs(ring.value());
        int len = ring.length();
        byte type = ring.type();
        if (timeUs >= nextKeyframeUs) writeKeyframe(Math.max(timeUs, lastTimeUs));
        beforeAppend(timeUs, len, false);
        builder.append(type, timeUs, ring.consumerBuffer(), ring.payloadIndex(), len);
        long t = builder.endUs(); // the time actually stored (kept monotonic by the builder)
        lastTimeUs = t;
        if (world != null) {
            world.accept(type, t, ring.consumerBuffer(), ring.payloadIndex(), len);
            scheduleKeyframes(t);
        }
        ring.advance();
        afterAppend(len);
    }

    private void scheduleKeyframes(long timeUs) {
        if (!keyframesArmed) {
            if (!world.canWriteKeyframe()) return;
            // the connection start (Join Game) is the first keyframe; the next one follows after the interval
            keyframesArmed = true;
            world.takeWorldChange();
            nextKeyframeUs = timeUs + settings.keyframeIntervalUs();
        } else if (world.takeWorldChange()) {
            nextKeyframeUs = timeUs + WORLD_CHANGE_KEYFRAME_DELAY_US;
        }
    }

    /** Seals the current segment and writes the whole state as the start of a new keyframe segment. */
    private void writeKeyframe(long timeUs) {
        long t0 = System.nanoTime();
        beforeAppend(timeUs, 0, true);
        keyframeTimeUs = timeUs;
        WorldState.KeyframeStats st = world.writeKeyframe(timeUs, keyframeSink);
        nextKeyframeUs = timeUs + settings.keyframeIntervalUs();
        metrics.keyframes++;
        metrics.lastKeyframeBytes = st.bytes();
        metrics.lastKeyframePackets = st.packets();
        metrics.lastKeyframeMicros = (System.nanoTime() - t0) / 1000;
        metrics.keyframeChunks = world.chunkCount();
        metrics.keyframeEntities = world.entityCount();
        metrics.keyframeCacheBytes = world.chunkBytes();
        metrics.stateParseErrors = world.parseErrors();
    }

    private void appendKeyframeRecord(byte type, byte[] data, int off, int len) {
        beforeAppend(keyframeTimeUs, len, false);
        builder.append(type, keyframeTimeUs, data, off, len);
        afterAppend(len);
    }

    private void beforeAppend(long timeUs, int len, boolean keyframeBegins) {
        if (!builder.isEmpty()) {
            boolean tooOld = timeUs - builder.startUs() >= settings.segmentDurationUs();
            boolean tooBig = builder.sizeBytes() + len + 16 > settings.segmentMaxBytes();
            if (tooOld || tooBig || keyframeBegins) seal();
        }
        if (builder.isEmpty()) {
            if (firstSegment || keyframeBegins) builder.addFlags(GrwFormat.FLAG_KEYFRAME);
            firstSegment = false;
        }
    }

    private void afterAppend(int len) {
        metrics.records++;
        metrics.rawBytes += len;
    }

    private void checkSegmentAge() {
        if (!builder.isEmpty() && nowUs() - builder.startUs() >= settings.segmentDurationUs()) seal();
    }

    private void updateDropped() {
        long dropped = network.droppedRecords() + main.droppedRecords();
        if (dropped != lastDropped) {
            builder.addFlags(GrwFormat.FLAG_DAMAGED);
            lastDropped = dropped;
            metrics.droppedRecords = dropped;
        }
    }

    private void seal() {
        long t0 = System.nanoTime();
        SealedSegment s = builder.seal();
        long micros = (System.nanoTime() - t0) / 1000;
        metrics.segments++;
        metrics.compressedBytes += s.compressedLen();
        metrics.lastSealMicros = micros;
        if (micros > metrics.maxSealMicros) metrics.maxSealMicros = micros;
        metrics.clampedRecords = builder.clampedRecords();
        try {
            listener.onSegment(s);
        } catch (Throwable t) {
            Log.error("Segment listener failed", t);
        }
    }

    private void sampleCpu(ThreadMXBean mx) {
        long now = System.nanoTime();
        if (now - cpuSampleNanos < 1_000_000_000L) return;
        long cpu = mx.getCurrentThreadCpuTime();
        metrics.cpuNanosTotal = cpu;
        if (cpuSampleNanos != 0) {
            metrics.cpuPercent = 100.0 * (cpu - cpuSampleThreadNanos) / (now - cpuSampleNanos);
        }
        cpuSampleNanos = now;
        cpuSampleThreadNanos = cpu;
        metrics.ringBytes = network.usedBytes() + main.usedBytes();
    }
}

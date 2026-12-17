package dev.gamerewind.export;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * One FFmpeg process that turns raw frames into a video (spec 11): the render thread takes a free frame buffer,
 * fills it (OpenGL readback) and submits it; a writer thread pipes it to FFmpeg's stdin and hands the buffer back.
 * Only {@code buffers} frames exist, so rendering waits when the encoder falls behind instead of filling the
 * memory (bounded buffering, spec 11). Minecraft-independent.
 */
public final class VideoEncoder {
    /** Outcome of a finished or failed export. */
    public record Result(boolean ok, long frames, long fileBytes, String error, long writeNanos) {}

    private static final ByteBuffer END = ByteBuffer.allocate(0);

    private final Process process;
    private final Path output;
    private final int frameBytes;
    private final BlockingQueue<ByteBuffer> free;
    private final BlockingQueue<ByteBuffer> full;
    private final Thread writer;
    private final Thread errors;
    private final ArrayDeque<String> errorLines = new ArrayDeque<>();
    private volatile String failure;
    private volatile boolean cancelled;
    private volatile long framesWritten;
    private volatile long writeNanos;

    private VideoEncoder(Process process, Path output, int frameBytes, int buffers) {
        this.process = process;
        this.output = output;
        this.frameBytes = frameBytes;
        this.free = new ArrayBlockingQueue<>(buffers);
        this.full = new ArrayBlockingQueue<>(buffers + 1);
        for (int i = 0; i < buffers; i++) free.add(ByteBuffer.allocateDirect(frameBytes));
        this.writer = new Thread(this::writeLoop, "GameRewind-Encoder");
        this.errors = new Thread(this::errorLoop, "GameRewind-Encoder-log");
        writer.setDaemon(true);
        errors.setDaemon(true);
    }

    /** Starts FFmpeg with {@code command} (see {@link Ffmpeg#command}); frames are {@code width × height × 4} bytes. */
    public static VideoEncoder start(List<String> command, Path output, int width, int height, int buffers) throws IOException {
        Files.createDirectories(output.toAbsolutePath().getParent());
        Process p = new ProcessBuilder(command).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        VideoEncoder e = new VideoEncoder(p, output, Math.multiplyExact(Math.multiplyExact(width, height), 4),
            Math.max(2, buffers));
        e.writer.start();
        e.errors.start();
        return e;
    }

    public int frameBytes() {
        return frameBytes;
    }

    /**
     * A buffer for the next frame (position 0, limit = frame size). Waits while all are with the encoder; throws
     * if FFmpeg failed meanwhile.
     */
    public ByteBuffer takeBuffer() throws IOException, InterruptedException {
        while (true) {
            checkFailed();
            ByteBuffer b = free.poll(100, TimeUnit.MILLISECONDS);
            if (b != null) {
                b.clear().limit(frameBytes);
                return b;
            }
        }
    }

    /** A filled frame (position 0, limit = frame size) to encode next. */
    public void submit(ByteBuffer frame) throws IOException, InterruptedException {
        checkFailed();
        if (frame.remaining() != frameBytes) throw new IllegalArgumentException("frame has " + frame.remaining() + " bytes, not " + frameBytes);
        full.put(frame);
    }

    /** Gives a buffer back without encoding it (e.g. a frame that was not needed). */
    public void release(ByteBuffer buffer) {
        free.offer(buffer);
    }

    public long framesWritten() {
        return framesWritten;
    }

    /** Frames waiting for the encoder. */
    public int queued() {
        return full.size();
    }

    /** FFmpeg's error if it stopped early, otherwise null. */
    public String failure() {
        return failure;
    }

    private void checkFailed() throws IOException {
        String f = failure;
        if (f != null) throw new IOException(f);
        if (cancelled) throw new IOException("cancelled");
    }

    /** Waits until every submitted frame is written, ends the input and waits for FFmpeg to finish the file. */
    public Result finish(long timeoutMs) {
        try {
            full.put(END);
            writer.join(timeoutMs);
            if (!process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) {
                process.destroyForcibly();
                failure = failure != null ? failure : "FFmpeg did not finish in time";
            }
            errors.join(2000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            process.destroyForcibly();
            failure = "interrupted";
        }
        if (failure == null && process.exitValue() != 0) failure = errorText("FFmpeg ended with code " + process.exitValue());
        long size = 0;
        try {
            size = Files.size(output);
        } catch (IOException ignored) {
            // no file
        }
        if (failure == null && size == 0) failure = errorText("FFmpeg wrote no video");
        if (failure != null) deleteQuietly();
        return new Result(failure == null, framesWritten, size, failure, writeNanos);
    }

    /** Stops FFmpeg and deletes the half-written file. */
    public void cancel() {
        cancelled = true;
        process.destroyForcibly();
        writer.interrupt();
        try {
            process.waitFor(5, TimeUnit.SECONDS);
            writer.join(2000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        deleteQuietly();
    }

    private void deleteQuietly() {
        try {
            Files.deleteIfExists(output);
        } catch (IOException ignored) {
            // FFmpeg may still hold it on Windows for a moment; a broken file then stays
        }
    }

    private void writeLoop() {
        byte[] chunk = new byte[Math.min(frameBytes, 1 << 20)];
        try (OutputStream out = process.getOutputStream()) {
            while (true) {
                ByteBuffer b = full.take();
                if (b == END) break;
                long t0 = System.nanoTime();
                while (b.hasRemaining()) {
                    int n = Math.min(chunk.length, b.remaining());
                    b.get(chunk, 0, n);
                    out.write(chunk, 0, n);
                }
                writeNanos += System.nanoTime() - t0;
                framesWritten++;
                free.offer(b);
            }
        } catch (IOException e) {
            if (!cancelled) {
                try {
                    process.waitFor(3, TimeUnit.SECONDS); // let FFmpeg print why it stopped reading
                    errors.join(1000);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
                failure = errorText("FFmpeg stopped (" + e.getMessage() + ")");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            if (!cancelled) failure = "interrupted";
        }
    }

    private void errorLoop() {
        try (InputStream in = process.getErrorStream()) {
            StringBuilder line = new StringBuilder();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) >= 0) {
                String s = new String(buf, 0, n, StandardCharsets.UTF_8);
                for (char c : s.toCharArray()) {
                    if (c == '\n' || c == '\r') {
                        addLine(line.toString());
                        line.setLength(0);
                    } else {
                        line.append(c);
                    }
                }
            }
            addLine(line.toString());
        } catch (IOException ignored) {
            // process ended
        }
    }

    private void addLine(String line) {
        if (line.isBlank()) return;
        synchronized (errorLines) {
            errorLines.addLast(line.trim());
            while (errorLines.size() > 30) errorLines.removeFirst();
        }
    }

    /** FFmpeg's own last words, or {@code fallback} if it said nothing. */
    private String errorText(String fallback) {
        String all;
        synchronized (errorLines) {
            all = String.join("\n", errorLines);
        }
        return all.isBlank() ? fallback : Ffmpeg.cause(all, fallback);
    }

    /** Everything FFmpeg printed (for the log). */
    public String log() {
        synchronized (errorLines) {
            return String.join("\n", errorLines);
        }
    }
}

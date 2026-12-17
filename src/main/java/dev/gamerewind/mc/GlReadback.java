package dev.gamerewind.mc;

import dev.gamerewind.core.Log;

import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayDeque;

/**
 * Reads the rendered frames back from the graphics card for the video export (spec 11).
 *
 * <p><b>Asynchronous</b> (preferred): a ring of 3 pixel buffer objects. The read of frame N only queues a copy on
 * the graphics card ({@code glReadPixels} into a PBO, plus a fence); the frame is taken out two frames later, when
 * the copy is long done – the game does not wait for the graphics card. <b>Synchronous</b> (fallback):
 * {@code glReadPixels} straight into memory, which waits until the frame is finished – slower, but it is the same
 * kind of read Minecraft's screenshot key does, so it always works.
 *
 * <p>LWJGL is not on our compile class path (it comes with the game; on OneClient LWJGL 3 behind Pylon's LWJGL 2
 * layer), so every function is looked up once by reflection, accepting the LWJGL 2 and the LWJGL 3 signature. If
 * anything for the PBO path is missing or fails, or the self-test finds a difference, the synchronous path is used.
 * Pixels: BGRA, rows bottom-up (FFmpeg flips them, see {@code Ffmpeg.command}). Client (render) thread only.
 */
public abstract class GlReadback {
    static final int GL_BGRA = 0x80E1;
    static final int GL_UNSIGNED_INT_8_8_8_8_REV = 0x8367;
    static final int GL_PACK_ALIGNMENT = 0x0D05;
    static final int GL_PIXEL_PACK_BUFFER = 0x88EB;
    static final int GL_STREAM_READ = 0x88E1;
    static final int GL_READ_ONLY = 0x88B8;
    static final int GL_SYNC_GPU_COMMANDS_COMPLETE = 0x9117;
    static final int GL_SYNC_FLUSH_COMMANDS_BIT = 0x1;
    static final int GL_WAIT_FAILED = 0x911D;

    /** Where frames go: the video encoder's buffers. */
    public interface Sink {
        ByteBuffer take() throws Exception;

        void submit(ByteBuffer frame) throws Exception;
    }

    protected final int width, height;

    protected GlReadback(int width, int height) {
        this.width = width;
        this.height = height;
    }

    /** Reads the frame in the bound framebuffer; may hand an earlier frame to the sink (asynchronous). */
    public abstract void capture(Sink sink) throws Exception;

    /** Hands all frames still on the graphics card to the sink, in order. */
    public abstract void flush(Sink sink) throws Exception;

    public abstract void close();

    public abstract String name();

    // ------------------------------------------------------------------ choosing

    /**
     * The asynchronous readback if this OpenGL has everything for it and the self-test on the current frame gives
     * the same pixels as the synchronous read; otherwise the synchronous one. Call with the frame bound for reading.
     */
    public static GlReadback create(int width, int height) {
        Sync sync = new Sync(width, height);
        Pbo pbo = null;
        try {
            pbo = new Pbo(width, height);
            String problem = pbo.selfTest(sync);
            if (problem == null) {
                Log.info("Video export: frames are read asynchronously (3 pixel buffers" + (pbo.fences ? ", fences" : "") + ")");
                return pbo;
            }
            Log.warn("Video export: asynchronous readback not used (" + problem + "); reading each frame directly");
            pbo.close();
        } catch (Throwable t) {
            Log.warn("Video export: asynchronous readback not available (" + t + "); reading each frame directly");
            if (pbo != null) pbo.close();
        }
        return sync;
    }

    // ------------------------------------------------------------------ LWJGL by reflection

    private static Class<?> gl(String name) throws ClassNotFoundException {
        return Class.forName("org.lwjgl.opengl." + name);
    }

    private static Method find(Class<?> c, String name, Class<?>... params) {
        try {
            return c.getMethod(name, params);
        } catch (NoSuchMethodException e) {
            return null;
        }
    }

    private static Method need(Class<?> c, String name, Class<?>... params) throws NoSuchMethodException {
        Method m = find(c, name, params);
        if (m == null) throw new NoSuchMethodException(c.getSimpleName() + "." + name);
        return m;
    }

    private static Object call(Method m, Object... args) {
        try {
            return m.invoke(null, args);
        } catch (ReflectiveOperationException e) {
            Throwable cause = e.getCause() != null ? e.getCause() : e;
            throw new IllegalStateException(m.getName() + " failed: " + cause, cause);
        }
    }

    // ------------------------------------------------------------------ synchronous

    /** {@code glReadPixels} into the frame buffer; waits for the graphics card. */
    static final class Sync extends GlReadback {
        private final Method readBytes; // glReadPixels(…, ByteBuffer)
        private final Method readInts;  // glReadPixels(…, IntBuffer) – the one Minecraft's screenshot uses
        private final Method pixelStore;

        Sync(int width, int height) {
            super(width, height);
            Method b = null, i = null, s = null;
            try {
                Class<?> gl11 = gl("GL11");
                b = find(gl11, "glReadPixels", int.class, int.class, int.class, int.class, int.class, int.class, ByteBuffer.class);
                i = find(gl11, "glReadPixels", int.class, int.class, int.class, int.class, int.class, int.class, java.nio.IntBuffer.class);
                s = find(gl11, "glPixelStorei", int.class, int.class);
            } catch (ClassNotFoundException e) {
                Log.error("Video export: LWJGL's GL11 not found", e);
            }
            readBytes = b;
            readInts = i;
            pixelStore = s;
        }

        void read(ByteBuffer dst) {
            if (pixelStore != null) call(pixelStore, GL_PACK_ALIGNMENT, 4);
            dst.clear().limit(width * height * 4);
            if (readBytes != null) {
                call(readBytes, 0, 0, width, height, GL_BGRA, GL_UNSIGNED_INT_8_8_8_8_REV, dst);
            } else if (readInts != null) {
                call(readInts, 0, 0, width, height, GL_BGRA, GL_UNSIGNED_INT_8_8_8_8_REV,
                    dst.duplicate().order(ByteOrder.nativeOrder()).asIntBuffer());
            } else {
                throw new IllegalStateException("glReadPixels not found");
            }
            dst.position(0).limit(width * height * 4);
        }

        @Override
        public void capture(Sink sink) throws Exception {
            ByteBuffer b = sink.take();
            read(b);
            sink.submit(b);
        }

        @Override
        public void flush(Sink sink) {
            // nothing waits
        }

        @Override
        public void close() {
        }

        @Override
        public String name() {
            return "direct";
        }
    }

    // ------------------------------------------------------------------ asynchronous

    /** Ring of 3 pixel buffer objects; a frame is taken out 2 frames after it was read. */
    static final class Pbo extends GlReadback {
        private static final int RING = 3;
        private final Method genBuffers, bindBuffer, bufferData, mapBuffer, unmapBuffer, deleteBuffers, readOffset;
        private final boolean mapTakesOld; // LWJGL 2: glMapBuffer(target, access, ByteBuffer old)
        private final Method fenceSync, clientWaitSync, deleteSync;
        final boolean fences;
        private final int[] ids = new int[RING];
        private final Object[] syncs = new Object[RING];
        private final ArrayDeque<Integer> pending = new ArrayDeque<>();
        private long issued;

        Pbo(int width, int height) throws Exception {
            super(width, height);
            Class<?> gl11 = gl("GL11"), gl15 = gl("GL15");
            genBuffers = need(gl15, "glGenBuffers");
            bindBuffer = need(gl15, "glBindBuffer", int.class, int.class);
            bufferData = need(gl15, "glBufferData", int.class, long.class, int.class);
            Method old = find(gl15, "glMapBuffer", int.class, int.class, ByteBuffer.class);
            mapTakesOld = old != null;
            mapBuffer = old != null ? old : need(gl15, "glMapBuffer", int.class, int.class);
            unmapBuffer = need(gl15, "glUnmapBuffer", int.class);
            deleteBuffers = need(gl15, "glDeleteBuffers", int.class);
            readOffset = need(gl11, "glReadPixels", int.class, int.class, int.class, int.class, int.class, int.class, long.class);
            Method fence = null, wait = null, delete = null;
            try {
                Class<?> gl32 = gl("GL32");
                fence = find(gl32, "glFenceSync", int.class, int.class);
                if (fence != null) {
                    Class<?> syncType = fence.getReturnType(); // long (LWJGL 3) or GLSync (LWJGL 2)
                    wait = find(gl32, "glClientWaitSync", syncType, int.class, long.class);
                    delete = find(gl32, "glDeleteSync", syncType);
                }
            } catch (ClassNotFoundException ignored) {
                // no GL32 class: no fences, mapping waits by itself
            }
            fences = fence != null && wait != null && delete != null;
            fenceSync = fences ? fence : null;
            clientWaitSync = fences ? wait : null;
            deleteSync = fences ? delete : null;
            long size = (long) width * height * 4;
            for (int i = 0; i < RING; i++) {
                ids[i] = (Integer) call(genBuffers);
                call(bindBuffer, GL_PIXEL_PACK_BUFFER, ids[i]);
                call(bufferData, GL_PIXEL_PACK_BUFFER, size, GL_STREAM_READ);
            }
            call(bindBuffer, GL_PIXEL_PACK_BUFFER, 0);
        }

        private void issue(int slot) {
            call(bindBuffer, GL_PIXEL_PACK_BUFFER, ids[slot]);
            try {
                call(readOffset, 0, 0, width, height, GL_BGRA, GL_UNSIGNED_INT_8_8_8_8_REV, 0L);
            } finally {
                call(bindBuffer, GL_PIXEL_PACK_BUFFER, 0);
            }
            if (fences) syncs[slot] = call(fenceSync, GL_SYNC_GPU_COMMANDS_COMPLETE, 0);
        }

        /** Copies the finished frame of {@code slot} into {@code dst}. */
        private void take(int slot, ByteBuffer dst) {
            if (fences && syncs[slot] != null) {
                int r = (Integer) call(clientWaitSync, syncs[slot], GL_SYNC_FLUSH_COMMANDS_BIT, 2_000_000_000L);
                call(deleteSync, syncs[slot]);
                syncs[slot] = null;
                if (r == GL_WAIT_FAILED) throw new IllegalStateException("glClientWaitSync failed");
            }
            call(bindBuffer, GL_PIXEL_PACK_BUFFER, ids[slot]);
            try {
                ByteBuffer mapped = (ByteBuffer) (mapTakesOld ? call(mapBuffer, GL_PIXEL_PACK_BUFFER, GL_READ_ONLY, null)
                    : call(mapBuffer, GL_PIXEL_PACK_BUFFER, GL_READ_ONLY));
                if (mapped == null) throw new IllegalStateException("glMapBuffer gave nothing");
                int bytes = width * height * 4;
                ByteBuffer src = mapped.duplicate();
                src.position(0).limit(bytes);
                dst.clear().limit(bytes);
                dst.put(src);
                dst.flip();
            } finally {
                call(unmapBuffer, GL_PIXEL_PACK_BUFFER);
                call(bindBuffer, GL_PIXEL_PACK_BUFFER, 0);
            }
        }

        private void deliverOldest(Sink sink) throws Exception {
            int slot = pending.removeFirst();
            ByteBuffer b = sink.take();
            take(slot, b);
            sink.submit(b);
        }

        @Override
        public void capture(Sink sink) throws Exception {
            int slot = (int) (issued % RING);
            if (pending.size() == RING) deliverOldest(sink); // that slot is needed again now
            issue(slot);
            pending.addLast(slot);
            issued++;
            while (pending.size() > RING - 1) deliverOldest(sink); // two frames stay on the graphics card
        }

        @Override
        public void flush(Sink sink) throws Exception {
            while (!pending.isEmpty()) deliverOldest(sink);
        }

        /** The current frame through both paths: null if both give the same pixels, otherwise what differed. */
        String selfTest(Sync sync) {
            int bytes = width * height * 4;
            ByteBuffer direct = ByteBuffer.allocateDirect(bytes);
            ByteBuffer viaPbo = ByteBuffer.allocateDirect(bytes);
            sync.read(direct);
            issue(0);
            take(0, viaPbo);
            if (!direct.equals(viaPbo)) {
                int at = direct.mismatch(viaPbo);
                return "self-test: pixels differ at byte " + at;
            }
            return null;
        }

        @Override
        public void close() {
            pending.clear();
            for (int i = 0; i < RING; i++) {
                try {
                    if (fences && syncs[i] != null) call(deleteSync, syncs[i]);
                    syncs[i] = null;
                    if (ids[i] != 0) call(deleteBuffers, ids[i]);
                    ids[i] = 0;
                } catch (RuntimeException e) {
                    Log.warn("Video export: could not free pixel buffer " + i, e);
                }
            }
        }

        @Override
        public String name() {
            return fences ? "asynchronous (PBO + fences)" : "asynchronous (PBO)";
        }
    }
}

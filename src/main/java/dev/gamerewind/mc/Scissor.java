package dev.gamerewind.mc;

import dev.gamerewind.core.Log;

import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;

/**
 * Drawing only inside a rectangle (OpenGL's scissor test), for the lines of the recordings overview that move (0.9.8).
 * LWJGL is not on our compile class path (see {@link GlReadback}); {@code GL11.glEnable/glDisable/glIsEnabled/
 * glScissor} have the same signature in LWJGL 2 and 3, the read of the current rectangle is looked up in both forms.
 * Without them {@link #available} is false and the lines stay as they were (cut off). Client thread only.
 * <p>
 * 0.9.8 fix (client, with a screenshot: with "Long lines in the overview move" on, the rows of the list are drawn
 * above and below the list box): another mod in his game already cuts the list off with the scissor test (instead of
 * Minecraft's dirt bars above and below it). {@link #end} switched the test off – the rows after the first moving line
 * were no longer cut off. Now {@link #begin} keeps what was there: its rectangle is intersected with the one already
 * set, and {@link #end} puts that one back (or switches the test off only if it was off). If the rectangle that is
 * set cannot be read, a line does not move while another clip is on.
 */
public final class Scissor {
    private Scissor() {}

    private static final int GL_SCISSOR_TEST = 0x0C11;
    private static final int GL_SCISSOR_BOX = 0x0C10;
    private static final Method ENABLE, DISABLE, IS_ENABLED, SCISSOR;
    /** glGetIntegerv(int, int[]) (LWJGL 3), glGetInteger(int, IntBuffer) (LWJGL 2), glGetIntegerv(int, IntBuffer) (LWJGL 3). */
    private static final Method GET_ARRAY, GET_BUFFER;
    private static final IntBuffer BOX_BUFFER = ByteBuffer.allocateDirect(16 * 4).order(ByteOrder.nativeOrder()).asIntBuffer();

    static {
        Method enable = null, disable = null, isEnabled = null, scissor = null, getArray = null, getBuffer = null;
        try {
            Class<?> gl = Class.forName("org.lwjgl.opengl.GL11");
            enable = gl.getMethod("glEnable", int.class);
            disable = gl.getMethod("glDisable", int.class);
            isEnabled = gl.getMethod("glIsEnabled", int.class);
            scissor = gl.getMethod("glScissor", int.class, int.class, int.class, int.class);
            getArray = find(gl, "glGetIntegerv", int.class, int[].class);
            getBuffer = find(gl, "glGetInteger", int.class, IntBuffer.class);
            if (getBuffer == null) getBuffer = find(gl, "glGetIntegerv", int.class, IntBuffer.class);
        } catch (Throwable t) {
            Log.warn("OpenGL scissor not found; long lines in the recordings overview do not move", t);
            enable = disable = isEnabled = scissor = null;
        }
        ENABLE = enable;
        DISABLE = disable;
        IS_ENABLED = isEnabled;
        SCISSOR = scissor;
        GET_ARRAY = getArray;
        GET_BUFFER = getBuffer;
    }

    private static Method find(Class<?> c, String name, Class<?>... params) {
        try {
            return c.getMethod(name, params);
        } catch (NoSuchMethodException e) {
            return null;
        }
    }

    // what was set before begin()
    private static boolean wasEnabled, active;
    private static final int[] before = new int[4];

    public static boolean available() {
        return SCISSOR != null;
    }

    /**
     * From now on only this rectangle is drawn into (inside the one that may be set already): GUI coordinates
     * ({@code x, y} top left) of a screen that is {@code guiWidth × guiHeight}, the framebuffer being
     * {@code fbWidth × fbHeight}. False: nothing changed, draw without moving.
     */
    public static boolean begin(int x, int y, int w, int h, int guiWidth, int guiHeight, int fbWidth, int fbHeight) {
        if (!available() || active || guiWidth <= 0 || guiHeight <= 0) return false;
        double sx = fbWidth / (double) guiWidth, sy = fbHeight / (double) guiHeight;
        int px = (int) Math.floor(x * sx), pw = (int) Math.ceil(w * sx);
        int py = (int) Math.floor(fbHeight - (y + h) * sy), ph = (int) Math.ceil(h * sy);
        try {
            wasEnabled = (Boolean) IS_ENABLED.invoke(null, GL_SCISSOR_TEST);
            if (wasEnabled) {
                if (!readBox(before)) return false; // another clip we could not keep: no moving line
                int x0 = Math.max(px, before[0]), y0 = Math.max(py, before[1]);
                int x1 = Math.min(px + pw, before[0] + before[2]), y1 = Math.min(py + ph, before[1] + before[3]);
                px = x0;
                py = y0;
                pw = x1 - x0;
                ph = y1 - y0;
            }
            SCISSOR.invoke(null, px, py, Math.max(0, pw), Math.max(0, ph));
            if (!wasEnabled) ENABLE.invoke(null, GL_SCISSOR_TEST);
            active = true;
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Back to what was set before {@link #begin}. */
    public static void end() {
        if (!active) return;
        active = false;
        try {
            if (wasEnabled) SCISSOR.invoke(null, before[0], before[1], before[2], before[3]);
            else DISABLE.invoke(null, GL_SCISSOR_TEST);
        } catch (Throwable ignored) {
            // nothing more to undo
        }
    }

    private static boolean readBox(int[] out) {
        try {
            if (GET_ARRAY != null) {
                int[] box = new int[4];
                GET_ARRAY.invoke(null, GL_SCISSOR_BOX, box);
                System.arraycopy(box, 0, out, 0, 4);
                return true;
            }
            if (GET_BUFFER != null) {
                BOX_BUFFER.clear();
                GET_BUFFER.invoke(null, GL_SCISSOR_BOX, BOX_BUFFER);
                for (int i = 0; i < 4; i++) out[i] = BOX_BUFFER.get(i);
                return true;
            }
        } catch (Throwable ignored) {
            // fall through
        }
        return false;
    }
}

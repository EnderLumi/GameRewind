package dev.gamerewind.mc;

import dev.gamerewind.core.Log;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * The LWJGL 2 input functions the viewer needs that Minecraft has no wrapper for (buttons held, cursor position,
 * keys held, mouse wheel inside a screen, window focus). LWJGL 2 is provided at runtime (on OneClient by Pylon)
 * but is not on our compile classpath, so the methods are looked up once. If that fails the features are off.
 */
public final class Lwjgl {
    private Lwjgl() {}

    private static final MethodHandle IS_BUTTON_DOWN;
    private static final MethodHandle EVENT_DWHEEL;
    private static final MethodHandle DISPLAY_ACTIVE;
    private static final MethodHandle MOUSE_X;
    private static final MethodHandle MOUSE_Y;
    private static final MethodHandle KEY_DOWN;

    static {
        MethodHandle down = null;
        MethodHandle wheel = null;
        try {
            Class<?> mouse = Class.forName("org.lwjgl.input.Mouse");
            MethodHandles.Lookup l = MethodHandles.publicLookup();
            down = l.findStatic(mouse, "isButtonDown", MethodType.methodType(boolean.class, int.class));
            wheel = l.findStatic(mouse, "getEventDWheel", MethodType.methodType(int.class));
        } catch (Throwable t) {
            Log.warn("LWJGL mouse functions not found; right-click look and wheel in the viewer are limited", t);
        }
        IS_BUTTON_DOWN = down;
        EVENT_DWHEEL = wheel;
        MethodHandle active = null;
        try {
            Class<?> display = Class.forName("org.lwjgl.opengl.Display");
            active = MethodHandles.publicLookup().findStatic(display, "isActive", MethodType.methodType(boolean.class));
        } catch (Throwable ignored) {
            // only used for measurements; unknown = active
        }
        DISPLAY_ACTIVE = active;
        MethodHandle x = null;
        MethodHandle y = null;
        MethodHandle key = null;
        try {
            MethodHandles.Lookup l = MethodHandles.publicLookup();
            Class<?> mouse = Class.forName("org.lwjgl.input.Mouse");
            x = l.findStatic(mouse, "getX", MethodType.methodType(int.class));
            y = l.findStatic(mouse, "getY", MethodType.methodType(int.class));
            Class<?> keyboard = Class.forName("org.lwjgl.input.Keyboard");
            key = l.findStatic(keyboard, "isKeyDown", MethodType.methodType(boolean.class, int.class));
        } catch (Throwable t) {
            Log.warn("LWJGL cursor/keyboard functions not found; the replay controls cannot be clicked", t);
        }
        MOUSE_X = x;
        MOUSE_Y = y;
        KEY_DOWN = key;
    }

    /** Cursor position in window pixels, origin bottom left. 0 if unknown. */
    public static int mouseX() {
        if (MOUSE_X == null) return 0;
        try {
            return (int) MOUSE_X.invokeExact();
        } catch (Throwable t) {
            return 0;
        }
    }

    public static int mouseY() {
        if (MOUSE_Y == null) return 0;
        try {
            return (int) MOUSE_Y.invokeExact();
        } catch (Throwable t) {
            return 0;
        }
    }

    /** Is the key with LWJGL key code {@code key} held right now? False if unknown. */
    public static boolean keyDown(int key) {
        if (KEY_DOWN == null || key <= 0) return false;
        try {
            return (boolean) KEY_DOWN.invokeExact(key);
        } catch (Throwable t) {
            return false;
        }
    }

    /** Does the game window have the focus? True if unknown. */
    public static boolean windowActive() {
        if (DISPLAY_ACTIVE == null) return true;
        try {
            return (boolean) DISPLAY_ACTIVE.invokeExact();
        } catch (Throwable t) {
            return true;
        }
    }

    /** Is mouse button {@code b} (0 left, 1 right) held right now? False if unknown. */
    public static boolean mouseDown(int b) {
        if (IS_BUTTON_DOWN == null) return false;
        try {
            return (boolean) IS_BUTTON_DOWN.invokeExact(b);
        } catch (Throwable t) {
            return false;
        }
    }

    /** Wheel movement of the mouse event being handled (inside {@code Screen.handleMouse}), 0 if none. */
    public static int eventWheel() {
        if (EVENT_DWHEEL == null) return 0;
        try {
            return (int) EVENT_DWHEEL.invokeExact();
        } catch (Throwable t) {
            return 0;
        }
    }

    // ------------------------------------------------------------------ OpenGL strings (0.9.1)

    private static final MethodHandle GL_GET_STRING;

    static {
        MethodHandle h = null;
        try {
            h = MethodHandles.publicLookup().findStatic(Class.forName("org.lwjgl.opengl.GL11"), "glGetString",
                MethodType.methodType(String.class, int.class));
        } catch (Throwable ignored) {
            // the graphics card hint of the export is then left out
        }
        GL_GET_STRING = h;
    }

    /** {@code glGetString(name)} (GL_VENDOR 0x1F00, GL_RENDERER 0x1F01), or null. Render thread only. */
    public static String glString(int name) {
        if (GL_GET_STRING == null) return null;
        try {
            return (String) GL_GET_STRING.invokeExact(name);
        } catch (Throwable t) {
            return null;
        }
    }

    // ------------------------------------------------------------------ window (video export, M8)

    private static java.lang.reflect.Method displayMethod(String name, Class<?>... params) {
        try {
            return Class.forName("org.lwjgl.opengl.Display").getMethod(name, params);
        } catch (Throwable t) {
            return null;
        }
    }

    private static final java.lang.reflect.Method DISPLAY_WIDTH = displayMethod("getWidth");
    private static final java.lang.reflect.Method DISPLAY_HEIGHT = displayMethod("getHeight");
    private static final java.lang.reflect.Method SET_VSYNC = displayMethod("setVSyncEnabled", boolean.class);

    /** Size of the game window now, or null if unknown. */
    public static int[] windowSize() {
        if (DISPLAY_WIDTH == null || DISPLAY_HEIGHT == null) return null;
        try {
            int w = (Integer) DISPLAY_WIDTH.invoke(null), h = (Integer) DISPLAY_HEIGHT.invoke(null);
            return w > 0 && h > 0 ? new int[] {w, h} : null;
        } catch (Throwable t) {
            return null;
        }
    }

    /** Switches V-Sync (the video export renders as fast as it can). False if not possible. */
    public static boolean setVSync(boolean on) {
        if (SET_VSYNC == null) return false;
        try {
            SET_VSYNC.invoke(null, on);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    // ------------------------------------------------------------------ hiding the cursor (0.9.3)

    private static java.lang.reflect.Method mouseMethod(String name, Class<?>... params) {
        try {
            return Class.forName("org.lwjgl.input.Mouse").getMethod(name, params);
        } catch (Throwable t) {
            return null;
        }
    }

    // only what Minecraft itself uses (MouseHelper), so every LWJGL 2 layer has it
    private static final java.lang.reflect.Method SET_GRABBED = mouseMethod("setGrabbed", boolean.class);
    private static final java.lang.reflect.Method GET_DX = mouseMethod("getDX");
    private static final java.lang.reflect.Method GET_DY = mouseMethod("getDY");
    private static final java.lang.reflect.Method SET_CURSOR = mouseMethod("setCursorPosition", int.class, int.class);

    /** Can the cursor be hidden ({@link #grab})? */
    public static boolean canHideCursor() {
        return SET_GRABBED != null && GET_DX != null && GET_DY != null && SET_CURSOR != null;
    }

    /**
     * Grabs the mouse (the cursor disappears, movement is still reported by {@link #mouseMoved}) or gives it back
     * at window position {@code x}/{@code y} (pixels, origin bottom left). False if that failed.
     */
    public static boolean grab(boolean grab, int x, int y) {
        if (!canHideCursor()) return false;
        try {
            SET_GRABBED.invoke(null, grab);
            if (!grab) SET_CURSOR.invoke(null, x, y);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Did the mouse move since the last call (also while grabbed)? Reading resets it. */
    public static boolean mouseMoved() {
        if (GET_DX == null || GET_DY == null) return false;
        try {
            int dx = (Integer) GET_DX.invoke(null), dy = (Integer) GET_DY.invoke(null);
            return dx != 0 || dy != 0;
        } catch (Throwable t) {
            return false;
        }
    }

    public static boolean available() {
        return IS_BUTTON_DOWN != null;
    }

    /** Can the viewer read the cursor and the keyboard (needed for its controls)? */
    public static boolean cursorAvailable() {
        return IS_BUTTON_DOWN != null && MOUSE_X != null && MOUSE_Y != null && KEY_DOWN != null;
    }
}

package dev.gamerewind.mc;

import dev.gamerewind.core.Log;
import net.minecraft.client.Minecraft;
import org.polyfrost.oneconfig.api.event.v1.events.MouseInputEvent;
import org.polyfrost.oneconfig.api.notifications.v1.NotificationsRenderer;

import java.lang.reflect.Method;

/**
 * OneConfig's notifications ("Export finished" with "Done" / "Open folder") can be clicked in a replay without
 * opening the chat (client 0.9.4: "um das anzuklicken muss man irgendwie immer in den Chat gehen").
 * <p>
 * OneConfig 1.11 lets a notification be clicked only while a screen is open: its renderer asks
 * {@code Platform.screen().current() != null} before it looks for the notification under the pointer, and it learns
 * where the pointer is only from {@code MouseInputEvent.Moved}, which OneConfig posts only while a screen is open. In
 * a replay the cursor is free without a screen (the viewer's controls, also during a video export), so here:
 * {@link #clickable()} tells the renderer (mixin {@code Mixin_NotificationsRenderer}) that it may, and
 * {@link #frame} posts the pointer position the way OneConfig does. The click itself goes through OneConfig's own
 * mouse handling, which already runs without a screen. Never in a normal game: there the mouse turns the camera.
 * Client thread only.
 */
public final class ToastMouse {
    private ToastMouse() {}

    private static boolean clickable;
    private static float lastX = Float.NaN, lastY = Float.NaN;
    private static boolean broken;

    private static final Object PYLON = pylonDisplay();
    private static final Method WIDTH = pylonMethod("getWidth"), WINDOW_WIDTH = pylonMethod("getWindowWidth");
    private static final Method HEIGHT = pylonMethod("getHeight"), WINDOW_HEIGHT = pylonMethod("getWindowHeight");

    /** May the notifications be clicked now although no screen is open? (Asked by the mixin.) */
    public static boolean clickable() {
        return clickable;
    }

    /**
     * Every frame of a replay (also while exporting): {@code cursorFree} – no screen, Minecraft does not hold the
     * mouse, the viewer did not hide the cursor.
     */
    public static void frame(Minecraft mc, boolean cursorFree) {
        clickable = cursorFree && !broken && Lwjgl.cursorAvailable();
        if (!clickable) {
            lastX = lastY = Float.NaN;
            return;
        }
        // OneConfig (LegacyInputEvents.postMouse): x / (framebuffer width / window width), y from the top
        float ratioX = 1, ratioY = 1;
        int height = 0;
        if (PYLON != null && WIDTH != null && WINDOW_WIDTH != null && HEIGHT != null && WINDOW_HEIGHT != null) {
            try {
                int w = (Integer) WIDTH.invoke(PYLON), ww = (Integer) WINDOW_WIDTH.invoke(PYLON);
                int h = (Integer) HEIGHT.invoke(PYLON), wh = (Integer) WINDOW_HEIGHT.invoke(PYLON);
                if (ww > 0 && wh > 0) {
                    ratioX = w / (float) ww;
                    ratioY = h / (float) wh;
                }
                height = h;
            } catch (Throwable ignored) {
                // the window size from LWJGL below
            }
        }
        if (height <= 0) height = Lwjgl.windowSize()[1];
        if (height <= 0) return;
        float x = Lwjgl.mouseX() / ratioX;
        float y = (height - 1 - Lwjgl.mouseY()) / ratioY;
        if (x == lastX && y == lastY) return;
        lastX = x;
        lastY = y;
        try {
            MouseInputEvent.Moved.post(x, y);
        } catch (LinkageError | RuntimeException e) {
            broken = true;
            clickable = false;
            Log.warn("Notifications cannot be clicked in the replay (OneConfig changed)", e);
        }
    }

    /** Is the pointer over a notification (then a click belongs to it, not to the replay)? */
    public static boolean overToast() {
        if (!clickable) return false;
        try {
            return NotificationsRenderer.isPointerOverToast();
        } catch (LinkageError | RuntimeException e) {
            return false;
        }
    }

    /** The replay closed. */
    public static void reset() {
        clickable = false;
        lastX = lastY = Float.NaN;
    }

    private static Object pylonDisplay() {
        try {
            return Class.forName("pl.tomgirl.pylon.window.DisplaySdl").getMethod("instance").invoke(null);
        } catch (Throwable t) {
            return null; // not Pylon: window and framebuffer have the same size
        }
    }

    private static Method pylonMethod(String name) {
        try {
            return Class.forName("pl.tomgirl.pylon.window.DisplaySdl").getMethod(name);
        } catch (Throwable t) {
            return null;
        }
    }
}

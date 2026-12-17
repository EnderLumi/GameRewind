package dev.gamerewind.mc.screen;

import dev.gamerewind.Replays;
import dev.gamerewind.core.JsonReader;
import dev.gamerewind.mc.BlurCompat;
import dev.gamerewind.mc.Lwjgl;
import dev.gamerewind.mc.ToastMouse;
import dev.gamerewind.mixin.GameRendererAccessor;
import dev.gamerewind.replay.CameraViews;
import dev.gamerewind.replay.PickMath;
import dev.gamerewind.replay.ReplayPlayer;
import dev.gamerewind.replay.TimelineMarkers;
import dev.gamerewind.replay.ViewerMath;
import dev.gamerewind.ui.GameRewindConfig;
import dev.gamerewind.ui.Lang;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiElement;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.options.GameOptions;
import net.minecraft.client.options.KeyBinding;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.Window;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.scoreboard.team.Team;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The replay viewer's controls (spec 8.5/8.6/9.3), drawn in Minecraft's style on top of the game's HUD:
 * a YouTube-like timeline (click jumps, dragging scrubs, hover shows the time, percent), play/pause, ±5 s,
 * replay speed and camera speed, a button to leave, the view button, auto-hide after a few seconds without mouse
 * movement while playing (setting, 0 = never).
 *
 * <p>This is deliberately <b>not</b> a {@code Screen}: blur mods blur the game behind every open screen, so
 * the replay would be blurred behind its own controls. Instead the controls are part of the HUD (drawn after
 * {@code GameGui.render}) and read the mouse and keyboard themselves every frame. The mouse stays free like
 * in a video player – Minecraft may only grab it while the right mouse button is held to look around (see
 * the mixins on {@code Minecraft.lockMouse}). WASD/space/shift fly the camera as usual, F1 hides everything.
 * Clicks and jumps run at the start of the next client tick, not in the middle of drawing a frame.
 */
public final class ViewerOverlay extends GuiElement {
    private static final int ID_PLAY = 1;
    private static final int ID_BACK = 2;
    private static final int ID_FORWARD = 3;
    private static final int ID_SPEED_DOWN = 4;
    private static final int ID_SPEED_UP = 5;
    private static final int ID_CAMERA_DOWN = 6;
    private static final int ID_CAMERA_UP = 7;
    private static final int ID_LEAVE = 8;
    private static final int ID_VIEW = 9;
    private static final int ID_EXPORT = 10;
    private static final int VIEW_WIDTH = 130;
    private int exportWidth = 70;
    /** Players are a bit easier to hit than their real hitbox (spec 8.5). */
    private static final double PICK_GROW = 0.3;
    private static final double PICK_RANGE = 512;
    private static final long DRAG_SEEK_INTERVAL_MS = 100; // spec 8.2: at most ~10 jumps per second while dragging
    /** Fixed video-player keys (LWJGL codes): ← → and 1–9, 0. */
    private static final int KEY_LEFT = 203;
    private static final int KEY_RIGHT = 205;
    private static final int[] KEYS = {KEY_LEFT, KEY_RIGHT, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11};

    private final Minecraft mc;
    private final String title;
    private final PlayerViewHud playerHud = new PlayerViewHud();
    private final List<ButtonWidget> buttons = new ArrayList<>();
    private ButtonWidget play;
    private ButtonWidget view;
    private int speedLabelRight, speedValueCenter, cameraLabelRight, cameraValueCenter;

    /** Scaled GUI size of the current frame and the size the buttons were laid out for. */
    private int width, height;
    private int layoutWidth = -1, layoutHeight = -1;

    // input (read every frame)
    private int mouseX, mouseY;
    private boolean looking;
    private boolean leftWasDown, rightWasDown;
    private final boolean[] keyWasDown = new boolean[256];
    private boolean sneakWasDown;
    private boolean dragging;
    private long dragUs = -1;
    private long lastDragSeekMs;
    private boolean wasFreecam = true;
    /** What clicks and keys asked for; run at the start of the next tick. */
    private final ArrayDeque<Runnable> pending = new ArrayDeque<>();

    // drawing state
    private boolean controls = true;
    private long lastActivityMs = System.currentTimeMillis();
    /** The cursor is hidden with the controls (0.9.3) – where it was, in window pixels. */
    private boolean cursorHidden;
    private int hiddenAtX, hiddenAtY;
    private int lastMouseX = Integer.MIN_VALUE, lastMouseY = Integer.MIN_VALUE;
    /** Player under the mouse this frame (hover highlight, left click switches to their view). */
    private PlayerEntity hovered;

    public ViewerOverlay(Minecraft mc, ReplayPlayer player) {
        this.mc = mc;
        this.title = titleOf(player);
    }

    private static String t(String key, Object... args) {
        return Lang.INSTANCE.t(key, args);
    }

    /** "eu.mineman.club · 08.12.2026 21:28" (or "Singleplayer: world"), from the recording's metadata. */
    private static String titleOf(ReplayPlayer player) {
        try {
            Map<String, Object> m = JsonReader.object(player.metadataJson());
            String server = JsonReader.string(m, "server", "");
            String world = JsonReader.string(m, "world", "");
            if (server.equals("Singleplayer") || server.equals("Einzelspieler")) {
                server = world.isEmpty() ? t("library.singleplayer") : t("library.singleplayer") + ": " + world;
            }
            String at = JsonReader.string(m, "recordedAt", null);
            if (at == null) return server;
            String date = DateTimeFormatter.ofPattern(t("library.dateFormat")).withZone(ZoneId.systemDefault())
                .format(Instant.parse(at));
            return server.isEmpty() ? date : server + "  ·  " + date;
        } catch (RuntimeException e) {
            return player.file().getFileName().toString();
        }
    }

    private static ReplayPlayer player() {
        return Replays.INSTANCE.current();
    }

    private static boolean freecam(ReplayPlayer p) {
        return p == null || p.views().isFreecam();
    }

    // ------------------------------------------------------------------ layout

    private int trackLeft() {
        return 8;
    }

    private int trackRight() {
        return width - 44;
    }

    private int trackY() {
        return height - 40;
    }

    private int barTop() {
        return height - 52;
    }

    private void updateSize() {
        Window w = new Window(mc);
        width = w.getWidth();
        height = w.getHeight();
        if (width != layoutWidth || height != layoutHeight) layout();
    }

    private void layout() {
        layoutWidth = width;
        layoutHeight = height;
        buttons.clear();
        int y = height - 24;
        play = button(ID_PLAY, 6, y, 20, "");
        button(ID_BACK, 28, y, 28, "-5");
        button(ID_FORWARD, 58, y, 28, "+5");
        var tr = mc.textRenderer;
        button(ID_LEAVE, 6, 6, Math.max(90, tr.getWidth(t("viewer.leave")) + 12), t("viewer.leave"));
        view = button(ID_VIEW, width - 6 - VIEW_WIDTH, 6, VIEW_WIDTH, "");
        exportWidth = Math.max(70, tr.getWidth(t("viewer.export")) + 12);
        button(ID_EXPORT, width - 6 - VIEW_WIDTH - 4 - exportWidth, 6, exportWidth, t("viewer.export")); // spec 9.3

        // right side, from the right edge: [Speed − 1× +]  [Camera − 1× +]
        int x = width - 6;
        button(ID_CAMERA_UP, x - 16, y, 16, "+");
        x -= 16;
        cameraValueCenter = x - 18;
        x -= 36;
        button(ID_CAMERA_DOWN, x - 16, y, 16, "-");
        x -= 16;
        cameraLabelRight = x - 4;
        x -= 8 + tr.getWidth(t("viewer.camera")) + 10;
        button(ID_SPEED_UP, x - 16, y, 16, "+");
        x -= 16;
        speedValueCenter = x - 18;
        x -= 36;
        button(ID_SPEED_DOWN, x - 16, y, 16, "-");
        x -= 16;
        speedLabelRight = x - 4;
    }

    private ButtonWidget button(int id, int x, int y, int w, String text) {
        ButtonWidget b = new ButtonWidget(id, x, y, w, 20, text);
        buttons.add(b);
        return b;
    }

    private boolean overTimeline(int mx, int my) {
        return mx >= trackLeft() - 3 && mx <= trackRight() + 3 && my >= trackY() - 6 && my <= trackY() + 6;
    }

    /** Over the bar at the bottom or the buttons at the top. */
    private boolean overControls(int mx, int my) {
        return my >= barTop() - 4 || my <= 28 && (mx <= 120 || mx >= width - VIEW_WIDTH - exportWidth - 14);
    }

    // ------------------------------------------------------------------ state for Replays / mixins

    /** Looking around: the right mouse button is held in the free camera and the mouse belongs to the camera. */
    public boolean isLooking() {
        return looking;
    }

    /** Did the viewer hide the cursor (idle while playing)? */
    public boolean isCursorHidden() {
        return cursorHidden;
    }

    /** May Minecraft grab the mouse now? Only to look around. */
    public boolean allowsMouseLock() {
        return looking;
    }

    /** No game window controls in the game (no screen open) and the HUD is shown (not F1). */
    private boolean controlsUsable() {
        return mc.screen == null && !mc.options.hideGui;
    }

    // ------------------------------------------------------------------ input, every frame

    /** Start of every frame (before the world is drawn and before Minecraft turns the camera with the mouse). */
    public void onFrame() {
        ReplayPlayer p = player();
        if (p == null || mc.world == null || mc.player == null || !Lwjgl.cursorAvailable()) {
            showCursor();
            return;
        }
        updateSize();
        readMouse();
        boolean inGame = mc.screen == null;
        boolean active = Lwjgl.windowActive();
        boolean right = active && Lwjgl.mouseDown(1);
        boolean left = active && Lwjgl.mouseDown(0);
        boolean fly = freecam(p);
        if (cursorHidden && (Lwjgl.mouseMoved() || left || right || !inGame || !active || looking || !p.isPlaying())) {
            showCursor(); // the mouse moved (or something else needs it): cursor and controls come back
            lastActivityMs = System.currentTimeMillis();
        }

        if (looking) {
            if (!right || !inGame || !fly) stopLooking(inGame);
        } else if (inGame && right && !rightWasDown && fly && !(controls && controlsUsable() && overControls(mouseX, mouseY))) {
            startLooking();
        }
        rightWasDown = right;
        if (inGame && !looking && mc.focused) freeMouse(); // e.g. after a screen was closed

        if (inGame && !looking && controlsUsable()) {
            if (left && !leftWasDown) mousePressed(p);
            else if (left && dragging) mouseDragged(p);
            else if (!left && leftWasDown && dragging) mouseReleased(p);
        } else if (dragging) {
            dragging = false; // a screen opened or the controls were hidden meanwhile
            dragUs = -1;
        }
        leftWasDown = left;

        for (int key : KEYS) {
            boolean down = Lwjgl.keyDown(key);
            if (down && !keyWasDown[key] && inGame && active) keyPressed(p, key);
            keyWasDown[key] = down;
        }
        // sneak in a player view: back to the free camera, like a spectator in Minecraft (client's wish 0.5.2)
        boolean sneak = active && GameOptions.isPressed(mc.options.sneakKey);
        if (sneak && !sneakWasDown && inGame && !fly) pending.add(() -> {
            ReplayPlayer now = player();
            if (now != null) now.views().freecam("sneak key");
        });
        sneakWasDown = sneak;
        if (mouseX != lastMouseX || mouseY != lastMouseY) {
            lastMouseX = mouseX;
            lastMouseY = mouseY;
            if (!cursorHidden) lastActivityMs = System.currentTimeMillis();
        }
        if (!cursorHidden && idle(p, inGame, active)) hideCursor();
    }

    /**
     * The controls hide themselves after the set time while playing (see {@link #render}); then the cursor goes too
     * (client 0.9.3: "dass dann auch die Maus ausgeblendet wird und somit auch das Drüberhovern über andere Spieler
     * nicht mehr angezeigt wird"), until the mouse moves.
     */
    private boolean idle(ReplayPlayer p, boolean inGame, boolean active) {
        long hideAfterMs = Math.round(GameRewindConfig.INSTANCE.getHideControlsAfter()) * 1000L;
        return Lwjgl.canHideCursor() && inGame && active && !looking && !dragging && !mc.focused && p.isPlaying()
            && hideAfterMs > 0 && System.currentTimeMillis() - lastActivityMs >= hideAfterMs
            && !(controlsUsable() && overControls(mouseX, mouseY));
    }

    /**
     * Hides the cursor by grabbing the mouse the way Minecraft does (only functions Minecraft itself uses, so every
     * LWJGL layer has them) – without giving the game the focus, so moving the mouse does not turn the camera.
     */
    private void hideCursor() {
        hiddenAtX = Lwjgl.mouseX();
        hiddenAtY = Lwjgl.mouseY();
        if (!Lwjgl.grab(true, 0, 0)) return;
        cursorHidden = true;
        Lwjgl.mouseMoved(); // forget what moved before
        hovered = null;
    }

    /** Shows the cursor again where it was hidden (not while looking around: Minecraft holds the mouse then). */
    private void showCursor() {
        if (!cursorHidden) return;
        cursorHidden = false;
        if (!looking && !mc.focused) Lwjgl.grab(false, hiddenAtX, hiddenAtY);
    }

    /** The replay closes: never leave the cursor hidden. */
    public void release() {
        showCursor();
    }

    /** Start of every client tick: runs what clicks and keys asked for; keeps the movement keys right. */
    public void tick() {
        ReplayPlayer p = player();
        while (!pending.isEmpty()) {
            Runnable r = pending.poll();
            if (p != null) r.run();
        }
        p = player();
        boolean fly = freecam(p);
        if (fly != wasFreecam) syncMovementKeys(); // back in the free camera: keys held now count again
        else if (!fly) syncMovementKeys(); // in a player view the camera does not fly
        wasFreecam = fly;
    }

    private void readMouse() {
        if (mc.width <= 0 || mc.height <= 0) return;
        mouseX = Lwjgl.mouseX() * width / mc.width;
        mouseY = height - Lwjgl.mouseY() * height / mc.height - 1;
    }

    private void startLooking() {
        looking = true;
        dragging = false;
        mc.lockMouse(); // allowed now (allowsMouseLock)
    }

    private void stopLooking(boolean inGame) {
        looking = false;
        if (inGame) freeMouse();
    }

    /** Gives the mouse back (cursor visible). Minecraft releases all keys then: the held ones are set again. */
    private void freeMouse() {
        if (!mc.focused) return;
        mc.unlockMouse();
        syncMovementKeys();
    }

    /** Movement keys as they are held on the keyboard – in the free camera only (a player view does not fly). */
    private void syncMovementKeys() {
        GameOptions o = mc.options;
        boolean fly = freecam(player()) && mc.screen == null;
        for (KeyBinding k : new KeyBinding[] {o.forwardKey, o.backKey, o.leftKey, o.rightKey, o.jumpKey,
            o.sneakKey, o.sprintKey}) {
            KeyBinding.set(k.getKeyCode(), fly && GameOptions.isPressed(k));
        }
    }

    private void mousePressed(ReplayPlayer p) {
        lastActivityMs = System.currentTimeMillis();
        if (ToastMouse.overToast()) return; // the click belongs to the notification (0.9.4)
        int mx = mouseX, my = mouseY;
        if (controls) {
            for (ButtonWidget b : buttons) {
                if (b.mouseClicked(mc, mx, my)) {
                    b.playClickSound(mc.getSoundManager());
                    int id = b.id;
                    pending.add(() -> buttonClicked(id));
                    return;
                }
            }
            if (overTimeline(mx, my)) {
                dragging = true;
                dragUs = ViewerMath.positionAt(mx, trackLeft(), trackRight(), p.durationUs());
                lastDragSeekMs = System.currentTimeMillis();
                long to = dragUs;
                pending.add(() -> seek(to));
                return;
            }
            if (overControls(mx, my)) return;
        }
        PlayerEntity target = hovered;
        if (target != null) {
            pending.add(() -> {
                ReplayPlayer now = player();
                if (now == null) return;
                if (target.getNetworkId() == now.recordedSelfId()) now.views().self("click");
                else Replays.INSTANCE.viewPlayer(target.getUuid(), target.getName(), "click");
            });
        }
    }

    private void mouseDragged(ReplayPlayer p) {
        lastActivityMs = System.currentTimeMillis();
        dragUs = ViewerMath.positionAt(mouseX, trackLeft(), trackRight(), p.durationUs());
        if (System.currentTimeMillis() - lastDragSeekMs >= DRAG_SEEK_INTERVAL_MS) {
            lastDragSeekMs = System.currentTimeMillis();
            long to = dragUs;
            pending.add(() -> seek(to));
        }
    }

    private void mouseReleased(ReplayPlayer p) {
        dragging = false;
        long to = ViewerMath.positionAt(mouseX, trackLeft(), trackRight(), p.durationUs()); // exact on release
        dragUs = to;
        pending.add(() -> {
            seek(to);
            dragUs = -1;
        });
    }

    private static void seek(long positionUs) {
        ReplayPlayer p = player();
        if (p != null) p.seekTo(positionUs);
    }

    private void buttonClicked(int id) {
        ReplayPlayer p = player();
        if (p == null) return;
        lastActivityMs = System.currentTimeMillis();
        switch (id) {
            case ID_PLAY -> p.togglePause();
            case ID_BACK -> p.seekRelative(-Replays.SKIP_US);
            case ID_FORWARD -> p.seekRelative(Replays.SKIP_US);
            case ID_SPEED_DOWN -> p.setSpeed(ViewerMath.step(ViewerMath.PLAYBACK_SPEEDS, p.speed(), -1));
            case ID_SPEED_UP -> p.setSpeed(ViewerMath.step(ViewerMath.PLAYBACK_SPEEDS, p.speed(), 1));
            case ID_CAMERA_DOWN -> p.setCameraSpeed(ViewerMath.step(ViewerMath.CAMERA_SPEEDS, p.cameraSpeed(), -1));
            case ID_CAMERA_UP -> p.setCameraSpeed(ViewerMath.step(ViewerMath.CAMERA_SPEEDS, p.cameraSpeed(), 1));
            case ID_LEAVE -> Replays.INSTANCE.leave();
            case ID_VIEW -> mc.openScreen(new ViewSelectScreen(p));
            case ID_EXPORT -> mc.openScreen(new ExportScreen(p, p.file(), null));
            default -> { }
        }
    }

    /**
     * Fixed video-player keys (spec 8.6): arrows ±5 s, 1–9/0 jump to 10–90 %/start. Everything changeable
     * (play/pause, ±5 s, ticks, speed, views) is a OneConfig keybind; Esc, E and F1 are handled with Minecraft's
     * own keys (mixins). Space stays "fly up" like everywhere in Minecraft.
     */
    private void keyPressed(ReplayPlayer p, int key) {
        lastActivityMs = System.currentTimeMillis();
        if (key == KEY_LEFT) pending.add(() -> player().seekRelative(-Replays.SKIP_US));
        else if (key == KEY_RIGHT) pending.add(() -> player().seekRelative(Replays.SKIP_US));
        else if (key >= 2 && key <= 11) {
            int percent = key == 11 ? 0 : (key - 1) * 10;
            pending.add(() -> player().seekToPercent(percent));
        }
    }

    // ------------------------------------------------------------------ drawing (after the game's HUD)

    /** Called after {@code GameGui.render} (with F1 Minecraft draws no HUD – then nothing of ours either). */
    public void render(float delta) {
        ReplayPlayer p = player();
        if (p == null || mc.world == null || mc.options.hideGui) return;
        updateSize();
        readMouse();
        boolean inGame = mc.screen == null;
        if (inGame) BlurCompat.stopPostBlur(mc); // a blur shader left over from a menu
        GlStateManager.clear(256); // depth: our items and texts lie on top of the HUD
        GlStateManager.color4f(1, 1, 1, 1);
        int mx = mouseX, my = mouseY;
        long now = System.currentTimeMillis();
        // 0 = never hide; otherwise after that many seconds without moving the mouse while playing
        long hideAfterMs = Math.round(GameRewindConfig.INSTANCE.getHideControlsAfter()) * 1000L;
        controls = inGame && !looking && !cursorHidden && (dragging || !p.isPlaying() || overControls(mx, my) || hideAfterMs <= 0
            || now - lastActivityMs < hideAfterMs);
        boolean hudMovesUp = GameRewindConfig.INSTANCE.getHudMovesUp();
        if (controls) { // shading first: the hotbar of a player view stays clearly visible on it
            fillGradient(0, 0, width, 34, 0xA0000000, 0x00000000);
            fillGradient(0, barTop() - 14, width, height, 0x00000000, 0xC0000000);
        }
        playerHud.render(mc, p, width, height, controls && hudMovesUp ? height - barTop() + 6 : 0);
        hovered = inGame && !looking && !dragging && !cursorHidden && !(controls && overControls(mx, my)) ? pick(mx, my, delta) : null;
        if (hovered != null) drawHover(hovered, delta);
        drawOutOfRange(p);
        if (!controls) return;

        var tr = mc.textRenderer;
        GlStateManager.clear(256); // the controls lie on top of the hotbar
        drawCenteredString(tr, tr.trim(title, width - 260), width / 2, 8, 0xFFFFFF);
        drawCenteredString(tr, tr.trim(t("viewer.hint"), width - 260), width / 2, 20, 0xA0A0A0);

        long duration = p.durationUs();
        long position = dragUs >= 0 ? dragUs : p.positionUs();
        int left = trackLeft();
        int right = trackRight();
        int ty = trackY();
        boolean hover = overTimeline(mx, my) || dragging;
        int half = hover ? 2 : 1;
        int px = ViewerMath.xFor(position, duration, left, right);
        fill(left, ty - half, right, ty + half, 0x60FFFFFF);
        fill(left, ty - half, px, ty + half, 0xFFE53935);
        TimelineMarkers.Marker hovered = null;
        for (TimelineMarkers.Marker m : p.markers()) { // kills, deaths, beds, game start (M6)
            long at = m.timeUs() - p.originUs();
            if (at < 0 || at > duration) continue;
            int x = ViewerMath.xFor(at, duration, left, right);
            fill(x, ty - half - 2, x + 1, ty + half + 2, m.color());
            if (overTimeline(mx, my) && !dragging && Math.abs(mx - x) <= 2) hovered = m;
        }
        drawExportMarks(p, duration, left, right, ty, half);
        int knob = hover ? 4 : 3;
        fill(px - knob, ty - knob, px + knob, ty + knob, 0xFFFFFFFF);
        drawString(tr, ViewerMath.percent(position, duration) + " %", right + 7, ty - 4, 0xFFFFFF);

        play.message = p.isPlaying() ? "||" : "▶";
        view.message = tr.trim(t("viewer.viewButton", viewName(p)), VIEW_WIDTH - 8);
        drawString(tr, ViewerMath.clock(position) + " / " + ViewerMath.clock(duration), 92, height - 18, 0xFFFFFF);
        String speedLabel = t("viewer.speed");
        String cameraLabel = t("viewer.camera");
        drawString(tr, speedLabel, speedLabelRight - tr.getWidth(speedLabel), height - 18, 0xA0A0A0);
        drawCenteredString(tr, ViewerMath.factor(p.speed()), speedValueCenter, height - 18, 0xFFFFFF);
        drawString(tr, cameraLabel, cameraLabelRight - tr.getWidth(cameraLabel), height - 18, 0xA0A0A0);
        drawCenteredString(tr, ViewerMath.factor(p.cameraSpeed()), cameraValueCenter, height - 18, 0xFFFFFF);

        for (ButtonWidget b : buttons) {
            b.visible = true;
            b.render(mc, mx, my);
        }

        if (overTimeline(mx, my) && !dragging) {
            String at = hovered != null
                ? ViewerMath.clock(hovered.timeUs() - p.originUs()) + "  " + hovered.label()
                : ViewerMath.clock(ViewerMath.positionAt(mx, left, right, duration));
            int w = tr.getWidth(at) + 6;
            int bx = Math.max(2, Math.min(width - w - 2, mx - w / 2));
            fill(bx, ty - 20, bx + w, ty - 8, 0xC0000000);
            drawString(tr, at, bx + 3, ty - 18, 0xFFFFFF);
        }
        GlStateManager.color4f(1, 1, 1, 1);
    }

    /**
     * In another player's view while that player is not in the replay's world (0.9.7, client: "Bei Minemen werden
     * immer nur so 4 Chunks geladen, weswegen es in Fireball Fight häufig passiert, dass wenn man jemandem zuschaut
     * und der stirbt, die Kamera einfach still in Position bleibt – das ist vielleicht etwas verwirrend beim ersten
     * Mal"): a grey line at the bottom right says why the camera stands still. The server sends a player only while
     * they are near you, so the recording has nothing of them then. Above the controls when they are shown; never
     * in the video.
     */
    private void drawOutOfRange(ReplayPlayer p) {
        CameraViews v = p.views();
        if (!v.targetMissing()) return;
        var tr = mc.textRenderer;
        String text = tr.trim(t("viewer.outOfRange", v.targetName()), width - 8);
        int y = (controls ? barTop() - 16 : height - 12);
        drawString(tr, text, width - 4 - tr.getWidth(text), y, 0xA0A0A0);
    }

    /** The part to export (keys I/O, M8): brackets at its ends and a light band between them. */
    private void drawExportMarks(ReplayPlayer p, long duration, int left, int right, int ty, int half) {
        long[] range = dev.gamerewind.Exports.markedRange(p);
        if (range == null) return;
        int a = ViewerMath.xFor(range[0], duration, left, right);
        int b = ViewerMath.xFor(range[1], duration, left, right);
        int c = 0xFF55DDFF;
        fill(a, ty + half + 1, b + 1, ty + half + 2, 0xA055DDFF);
        if (dev.gamerewind.Exports.getMarkIn() >= 0) {
            fill(a, ty - half - 4, a + 1, ty + half + 4, c);
            fill(a, ty - half - 4, a + 3, ty - half - 3, c);
            fill(a, ty + half + 3, a + 3, ty + half + 4, c);
        }
        if (dev.gamerewind.Exports.getMarkOut() >= 0) {
            fill(b, ty - half - 4, b + 1, ty + half + 4, c);
            fill(b - 2, ty - half - 4, b + 1, ty - half - 3, c);
            fill(b - 2, ty + half + 3, b + 1, ty + half + 4, c);
        }
    }

    /**
     * Video export with HUD in a player view (M8): only what that player saw – hotbar, hearts, armor – no controls,
     * no hover frame. Drawn at the video's size (Minecraft's size fields are the video's while it draws).
     */
    public void renderForVideo() {
        ReplayPlayer p = player();
        if (p == null || mc.world == null || mc.options.hideGui) return;
        updateSize();
        GlStateManager.clear(256);
        GlStateManager.color4f(1, 1, 1, 1);
        playerHud.render(mc, p, width, height, 0);
        GlStateManager.color4f(1, 1, 1, 1);
    }

    // ------------------------------------------------------------------ views (M5)

    /** "Freecam", "My view" or the player's name (spec 9.3 "View" button). */
    public static String viewName(ReplayPlayer p) {
        CameraViews v = p.views();
        return switch (v.kind()) {
            case FREECAM -> t("viewer.view.freecam");
            case SELF -> t("viewer.view.self");
            case PLAYER -> v.targetMissing() ? t("viewer.view.missing", v.targetName()) : v.targetName();
        };
    }

    /**
     * Where Minecraft really drew the world from in this frame: {@code Camera.getPos} is the camera entity plus the
     * offset Minecraft measured from its own matrices – the eyes in first person, behind (F5) or in front of the
     * player (F5 twice), pulled closer by walls. The front view looks back (yaw + 180°, pitch mirrored).
     */
    private PickMath camera(float delta) {
        var cam = mc.player;
        if (cam == null || mc.world == null || mc.height <= 0) return null;
        double ex = cam.lastX + (cam.x - cam.lastX) * delta;
        double ey = cam.lastY + (cam.y - cam.lastY) * delta + cam.getEyeHeight();
        double ez = cam.lastZ + (cam.z - cam.lastZ) * delta;
        try {
            Vec3d at = Camera.getPos(cam, delta);
            ex = at.x;
            ey = at.y;
            ez = at.z;
        } catch (RuntimeException notYet) {
            // no frame drawn yet: the eyes
        }
        float yaw = cam.lastYaw + (cam.yaw - cam.lastYaw) * delta;
        float pitch = cam.lastPitch + (cam.pitch - cam.lastPitch) * delta;
        if (mc.options.perspective == 2) {
            yaw += 180f;
            pitch = -pitch;
        }
        double fov = ((GameRendererAccessor) mc.gameRenderer).gamerewind$getFov(delta, true);
        return new PickMath(new double[] {ex, ey, ez}, yaw, pitch, fov, mc.width / (double) mc.height);
    }

    /** The player under the mouse: ray from the mouse into the world against slightly enlarged hitboxes. */
    private PlayerEntity pick(int mx, int my, float delta) {
        PickMath m = camera(delta);
        if (m == null) return null;
        double[] dir = m.ray(mx / (double) width, my / (double) height);
        PlayerEntity best = null;
        double bestT = PICK_RANGE;
        for (PlayerEntity e : mc.world.players) {
            if (e == mc.player || e.removed || Replays.isHiddenEntity(e) || player().views().isViewed(e)) continue;
            Box b = e.getShape();
            double[] o = drawnOffset(e, delta);
            double hit = m.hit(dir, b.minX - PICK_GROW + o[0], b.minY - PICK_GROW + o[1], b.minZ - PICK_GROW + o[2],
                b.maxX + PICK_GROW + o[0], b.maxY + PICK_GROW + o[1], b.maxZ + PICK_GROW + o[2]);
            if (hit >= 0 && hit < bestT) {
                bestT = hit;
                best = e;
            }
        }
        return best;
    }

    /**
     * Where the player is drawn this frame relative to its box (its position now): Minecraft draws it between its
     * last and its current tick – in slow motion at the world's time (0.9.4, client: "der Effekt, wenn man über einen
     * Spieler drüber hovert, laggt immer noch enorm" – the frame used the camera's time and jumped against the body).
     */
    private static double[] drawnOffset(PlayerEntity e, float delta) {
        double f = Replays.framePartial(e, delta) - 1;
        return new double[] {(e.x - e.prevX) * f, (e.y - e.prevY) * f, (e.z - e.prevZ) * f};
    }

    /** Frame around the hovered player on the screen and its name (team colour) above it. */
    private void drawHover(PlayerEntity e, float delta) {
        PickMath m = camera(delta);
        if (m == null) return;
        Box b = e.getShape();
        double[] o = drawnOffset(e, delta);
        double ox = o[0], oy = o[1], oz = o[2];
        double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
        for (int i = 0; i < 8; i++) {
            double x = ((i & 1) == 0 ? b.minX - 0.1 : b.maxX + 0.1) + ox;
            double y = ((i & 2) == 0 ? b.minY - 0.1 : b.maxY + 0.1) + oy;
            double z = ((i & 4) == 0 ? b.minZ - 0.1 : b.maxZ + 0.1) + oz;
            double[] s = m.project(x, y, z);
            if (s == null) return; // partly behind the camera: no frame
            minX = Math.min(minX, s[0] * width);
            maxX = Math.max(maxX, s[0] * width);
            minY = Math.min(minY, s[1] * height);
            maxY = Math.max(maxY, s[1] * height);
        }
        int x0 = (int) Math.round(minX), x1 = (int) Math.round(maxX);
        int y0 = (int) Math.round(minY), y1 = (int) Math.round(maxY);
        int c = 0xC0FFFFFF;
        fill(x0, y0, x1, y0 + 1, c);
        fill(x0, y1 - 1, x1, y1, c);
        fill(x0, y0, x0 + 1, y1, c);
        fill(x1 - 1, y0, x1, y1, c);
        String name = e.getName();
        Team team = mc.world.getScoreboard().getTeamOfMember(name);
        String label = (team == null ? name : Team.getMemberDisplayName(team, name)) + "\u00A77  \u00B7  "
            + t("viewer.clickToView");
        var tr = mc.textRenderer;
        int w = tr.getWidth(label);
        int lx = (x0 + x1) / 2 - w / 2;
        int ly = y0 - 12;
        fill(lx - 2, ly - 1, lx + w + 2, ly + 9, 0x90000000);
        drawString(tr, label, lx, ly, 0xFFFFFF);
    }
}

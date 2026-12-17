package dev.gamerewind.mc.screen;

import dev.gamerewind.Exports;
import dev.gamerewind.Replays;
import dev.gamerewind.mc.VideoExport;
import dev.gamerewind.replay.CameraViews;
import dev.gamerewind.replay.ReplayPlayer;
import dev.gamerewind.replay.ViewerMath;
import dev.gamerewind.ui.GameRewindConfig;
import dev.gamerewind.ui.Lang;
import dev.gamerewind.ui.VideoFps;
import dev.gamerewind.ui.VideoQuality;
import dev.gamerewind.ui.VideoResolution;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Export dialog (spec 9.5, M8), Minecraft style like the recordings overview: video (.mp4) or replay file (.grw);
 * the whole recording or the part marked with I/O; for a video the view (free camera where it is now, your view, a
 * player – the view list opens from here and comes back), sound, Minecraft's own HUD (hotbar, hearts … – never the
 * HUDs of mods, explained when the mouse is on the button), size, frame rate and quality. Since 0.9.3 this page says
 * nothing about FFmpeg (client: "die Meldungen … fallen somit von der ersten Seite komplett weg"): FFmpeg is checked
 * in the background while the choices are made, and only if something is not right a second page comes after
 * "Export" ({@link ExportCheckScreen}).
 * The dialog starts with the choices from the settings ("Export" tab); clicking through them here changes only this
 * export, never the settings (0.9.2).
 *
 * <p>Opened from the replay ({@code replay} set) or from the overview for a file ({@code replay} null: the whole
 * file; a video opens the replay first, the view is yours or the free camera).
 */
public final class ExportScreen extends Screen {
    private static final int ID_TYPE = 1;
    private static final int ID_RANGE = 2;
    private static final int ID_VIEW = 3;
    private static final int ID_HUD = 4;
    private static final int ID_SIZE = 5;
    private static final int ID_FPS = 6;
    private static final int ID_QUALITY = 7;
    private static final int ID_START = 8;
    private static final int ID_CANCEL = 9;
    private static final int ID_EXPORT_FOLDER = 11;
    private static final int ID_SOUND = 13;
    /** Rows of buttons: 22 apart, so the lines below still fit on small windows. */
    private static final int TOP = 36, ROW = 22;
    /** Windows builds of FFmpeg ("ffmpeg-release-essentials.zip"), linked from ffmpeg.org's download page. */
    static final String DOWNLOAD_PAGE = "https://www.gyan.dev/ffmpeg/builds/";

    private final ReplayPlayer replay;
    private final Path file;
    private final Screen parent;

    private static boolean video = true;
    private boolean marked;
    /** File mode: your view (true) or the free camera. */
    private boolean fileSelfView = true;
    /** This export's choices: start as the settings say, changed only here (the settings stay as they are). */
    private VideoResolution resolution = config().getVideoResolution();
    private VideoFps frameRate = config().getVideoFps();
    private VideoQuality videoQuality = config().getVideoQuality();
    private boolean withHud = config().getVideoHud();
    private boolean withSound = config().getVideoSound();

    private ButtonWidget type, range, view, sound, hud, size, fps, quality, start, exportFolder;
    private int statusTicks;

    public ExportScreen(ReplayPlayer replay, Path file, Screen parent) {
        this.replay = replay;
        this.file = file;
        this.parent = parent;
        this.marked = replay != null && Exports.markedRange(replay) != null;
    }

    private static String t(String key, Object... args) {
        return Lang.INSTANCE.t(key, args);
    }

    @Override
    public boolean shouldPauseGame() {
        return false;
    }

    private static GameRewindConfig config() {
        return GameRewindConfig.INSTANCE;
    }

    @Override
    public void init() {
        buttons.clear();
        int cx = width / 2, left = cx - 150, y = TOP;
        buttons.add(type = new ButtonWidget(ID_TYPE, left, y, 300, 20, ""));
        buttons.add(range = new ButtonWidget(ID_RANGE, left, y + ROW, 300, 20, ""));
        buttons.add(view = new ButtonWidget(ID_VIEW, left, y + 2 * ROW, 196, 20, ""));
        buttons.add(sound = new ButtonWidget(ID_SOUND, left + 200, y + 2 * ROW, 100, 20, ""));
        buttons.add(hud = new ButtonWidget(ID_HUD, left, y + 3 * ROW, 300, 20, ""));
        buttons.add(size = new ButtonWidget(ID_SIZE, left, y + 4 * ROW, 98, 20, ""));
        buttons.add(fps = new ButtonWidget(ID_FPS, left + 101, y + 4 * ROW, 98, 20, ""));
        buttons.add(quality = new ButtonWidget(ID_QUALITY, left + 202, y + 4 * ROW, 98, 20, ""));
        buttons.add(start = new ButtonWidget(ID_START, cx - 152, height - 28, 148, 20, ""));
        buttons.add(new ButtonWidget(ID_CANCEL, cx + 4, height - 28, 148, 20, t("export.dialog.cancel")));
        buttons.add(exportFolder = new ButtonWidget(ID_EXPORT_FOLDER, cx + 4, height - 52, 148, 20, t("export.dialog.exportFolder")));
        refresh();
    }

    // ------------------------------------------------------------------ state

    private VideoExport.View chosenView() {
        if (replay == null) {
            return new VideoExport.View(fileSelfView ? CameraViews.Kind.SELF : CameraViews.Kind.FREECAM, null, null);
        }
        CameraViews v = replay.views();
        return new VideoExport.View(v.kind(), v.kind() == CameraViews.Kind.PLAYER ? v.target() : null,
            v.kind() == CameraViews.Kind.PLAYER ? v.targetName() : null);
    }

    private String viewLabel() {
        if (replay == null) return fileSelfView ? t("viewer.view.self") : t("viewer.view.freecam");
        return ViewerOverlay.viewName(replay);
    }

    /** The size the video will have (the window's now if "window size"). */
    private int[] videoSize() {
        VideoResolution r = resolution;
        int w = r.getWidth() > 0 ? r.getWidth() : minecraft.width & ~1;
        int h = r.getHeight() > 0 ? r.getHeight() : minecraft.height & ~1;
        return new int[] {w, h};
    }

    private long[] chosenRange() {
        if (replay == null) return new long[] {0, Long.MAX_VALUE};
        long[] m = Exports.markedRange(replay);
        if (marked && m != null) return m;
        return new long[] {0, replay.durationUs()};
    }

    private void refresh() {
        boolean freecam = chosenView().kind() == CameraViews.Kind.FREECAM;
        type.message = t("export.dialog.type", video ? t("export.dialog.type.video") : t("export.dialog.type.file"));
        if (replay == null) {
            range.message = t("export.dialog.range.whole");
            range.active = false;
        } else {
            long[] r = chosenRange();
            boolean whole = !marked || Exports.markedRange(replay) == null;
            range.message = whole ? t("export.dialog.range.wholeLength", ViewerMath.clock(replay.durationUs()))
                : t("export.dialog.range.marked", ViewerMath.clock(r[0]), ViewerMath.clock(r[1]));
            range.active = Exports.markedRange(replay) != null;
        }
        view.message = minecraft.textRenderer.trim(t("export.dialog.view", viewLabel()), 188);
        sound.message = t("export.dialog.sound", withSound ? t("export.dialog.on") : t("export.dialog.off"));
        hud.message = minecraft.textRenderer.trim(t(freecam ? "export.dialog.hud.freecam"
            : withHud ? "export.dialog.hud.on" : "export.dialog.hud.off"), 290);
        hud.active = !freecam;
        size.message = resolution == VideoResolution.WINDOW ? t("export.dialog.size.window")
            : t("export.dialog.size", resolution.getHeight() + "p");
        fps.message = t("export.dialog.fps", frameRate.getFps());
        quality.message = t("export.dialog.quality", t(videoQuality.getKey() + ".short"));
        for (ButtonWidget b : new ButtonWidget[] {view, sound, hud, size, fps, quality}) b.visible = video;
        if (video) { // checked in the background while the choices are made (the result is needed after "Export")
            int[] s = videoSize();
            Exports.ffmpegStatus(s[0], s[1], frameRate.getFps(), videoQuality.getQuality());
        }
        start.active = !VideoExport.running();
        start.message = t(video && replay == null && minecraft.world != null && !Replays.INSTANCE.isActive()
            ? "export.dialog.startLeave" : "export.dialog.start");
    }

    // ------------------------------------------------------------------ actions

    @Override
    protected void buttonClicked(ButtonWidget b) {
        switch (b.id) {
            case ID_TYPE -> video = !video;
            case ID_RANGE -> marked = !marked;
            case ID_VIEW -> {
                if (replay == null) fileSelfView = !fileSelfView;
                else {
                    minecraft.openScreen(new ViewSelectScreen(replay, this));
                    return;
                }
            }
            case ID_HUD -> withHud = !withHud;
            case ID_SOUND -> withSound = !withSound;
            case ID_SIZE -> resolution = next(VideoResolution.values(), resolution);
            case ID_FPS -> frameRate = next(VideoFps.values(), frameRate);
            case ID_QUALITY -> videoQuality = next(VideoQuality.values(), videoQuality);
            case ID_EXPORT_FOLDER -> Exports.INSTANCE.openFolder();
            case ID_CANCEL -> {
                minecraft.openScreen(parent);
                return;
            }
            case ID_START -> {
                if (!video) startExport();
                else { // FFmpeg, folder, space: a second page only if something is not right
                    int[] s = videoSize();
                    long[] r = chosenRange();
                    long duration = replay == null ? 0 : r[1] - r[0];
                    ExportCheckScreen.open(minecraft, this, new ExportCheckScreen.Job(s[0], s[1], frameRate.getFps(),
                        videoQuality.getQuality(), duration), this::startExport);
                }
                return;
            }
            default -> { }
        }
        refresh();
    }

    private static <T> T next(T[] values, T current) {
        for (int i = 0; i < values.length; i++) if (values[i] == current) return values[(i + 1) % values.length];
        return values[0];
    }

    private void startExport() {
        VideoExport.View v = chosenView();
        long[] r = chosenRange();
        Exports.Choice choice = new Exports.Choice(video, r[0], r[1], v, withHud && v.kind() != CameraViews.Kind.FREECAM,
            withSound, resolution.getWidth(), resolution.getHeight(), frameRate.getFps(), videoQuality.getQuality());
        if (replay != null) {
            minecraft.openScreen(null);
            Exports.start(replay, choice);
        } else if (!video) {
            Exports.INSTANCE.exportReplayFile(file, null);
            minecraft.openScreen(parent);
        } else {
            minecraft.openScreen(null);
            Exports.videoOfFile(file, choice);
        }
    }

    @Override
    protected void keyPressed(char chr, int key) {
        if (key == 1) { // Esc
            minecraft.openScreen(parent);
            return;
        }
        super.keyPressed(chr, key);
    }

    @Override
    public void tick() {
        if (replay != null && Replays.INSTANCE.current() != replay) {
            minecraft.openScreen(null);
            return;
        }
        if (++statusTicks % 10 == 0) refresh();
    }

    // ------------------------------------------------------------------ drawing

    @Override
    public void render(int mouseX, int mouseY, float delta) {
        renderBackground();
        int cx = width / 2;
        drawCenteredString(textRenderer, t("export.dialog.title"), cx, 10, 0xFFFFFF);
        drawCenteredString(textRenderer, textRenderer.trim(file.getFileName().toString(), 300), cx, 24, 0xA0A0A0);
        List<String[]> lines = new ArrayList<>(); // {text, colour}
        int y = video ? TOP + 5 * ROW + 4 : TOP + 2 * ROW + 4;
        if (!video) {
            lines.add(new String[] {t("export.dialog.fileInfo"), "A0A0A0"});
        } else {
            int[] s = videoSize();
            if (replay != null) {
                long[] r = chosenRange();
                long frames = Math.max(1, (r[1] - r[0]) * frameRate.getFps() / 1_000_000L);
                lines.add(new String[] {t("export.dialog.summary", s[0], s[1], frames), "A0A0A0"});
            } else {
                lines.add(new String[] {t("export.dialog.summaryFile", s[0], s[1]), "A0A0A0"});
            }
            lines.add(new String[] {t("export.dialog.hint"), "808080"});
        }
        if (video && withSound
            && minecraft.options.getSoundCategoryVolume(net.minecraft.client.sound.SoundCategory.MASTER) <= 0f) {
            lines.add(0, new String[] {t("export.dialog.soundMuted"), "FFAA00"}); // 1:1 what you hear: nothing
        }
        if (replay != null && Exports.markedRange(replay) == null) lines.add(new String[] {t("export.dialog.marksHint"), "808080"});
        if (video && replay == null && minecraft.world != null && !Replays.INSTANCE.isActive()) {
            lines.add(new String[] {t("export.dialog.leavesWorld"), "FFAA00"});
        }
        int maxY = height - 58;
        for (String[] l : lines) {
            if (y > maxY) break;
            drawCenteredString(textRenderer, textRenderer.trim(l[0], width - 20), cx, y, Integer.parseInt(l[1], 16));
            y += 11;
        }
        super.render(mouseX, mouseY, delta);
        if (video && hud.isHovered()) tooltip("export.dialog.hud.tip", mouseX, mouseY);
        else if (video && sound.isHovered()) tooltip("export.dialog.sound.tip", mouseX, mouseY);
        else if (video && (size.isHovered() || fps.isHovered() || quality.isHovered())) {
            tooltip("export.dialog.choice.tip", mouseX, mouseY);
        }
    }

    private void tooltip(String key, int mouseX, int mouseY) {
        renderTooltip(textRenderer.split(t(key), 220), mouseX, mouseY);
    }
}

package dev.gamerewind.mc.screen;

import dev.gamerewind.GameRewind;
import dev.gamerewind.Library;
import dev.gamerewind.Replays;
import dev.gamerewind.core.Log;
import dev.gamerewind.library.LibraryFiles;
import dev.gamerewind.library.LibraryIndex;
import dev.gamerewind.library.ReplayInfo;
import dev.gamerewind.mc.Scissor;
import dev.gamerewind.replay.ReplayPlayer;
import dev.gamerewind.replay.ViewerMath;
import dev.gamerewind.ui.GameRewindConfig;
import dev.gamerewind.ui.Lang;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.ConfirmScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.ListWidget;
import net.minecraft.client.render.TextRenderer;

import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * "View recordings" (spec 9.7) in Minecraft's own style, laid out like the singleplayer world list:
 * three tabs – the kept recordings (the oldest beyond the setting is deleted automatically), the clips and the
 * saved recordings (0.6.1: "Save" moves a recording there, never deleted automatically) – each with its count,
 * a scrolling list with date, server, length and size, and the actions watch, open folder, rename, save, delete.
 * File work runs on the IO thread; the list refreshes itself.
 */
public final class LibraryScreen extends Screen {
    private static final int ID_TAB_RECORDINGS = 1;
    private static final int ID_TAB_CLIPS = 2;
    private static final int ID_WATCH = 3;
    private static final int ID_FOLDER = 4;
    private static final int ID_RENAME = 5;
    private static final int ID_DELETE = 6;
    private static final int ID_DONE = 7;
    private static final int ID_TAB_SAVES = 8;
    private static final int ID_SAVE = 9;
    private static final int ID_EXPORT = 10;
    private static final int CONFIRM_DELETE = 100;
    private static final int CONFIRM_LEAVE = 101;
    /** When the screen was (re)opened: the moving lines start from here. */
    private long openedMs;
    private static final int TOP = 46;
    private static final int ROW_WIDTH = 270;

    private enum Tab { RECORDINGS, CLIPS, SAVES }

    /** Which tab was open last (kept while the game runs). */
    private static Tab lastTab = Tab.RECORDINGS;

    private final Screen parent;
    private Tab tab = lastTab;
    private boolean clips = lastTab == Tab.CLIPS;
    /** Files per tab (recordings, clips, saves), -1 until counted. */
    private final int[] counts = {-1, -1, -1};
    private List<ReplayInfo> entries = List.of();
    private boolean loading = true;
    private int generation;
    private Path selectedPath;
    private EntryList list;
    private TabButton tabRecordings, tabClips, tabSaves;
    private ButtonWidget watch, export, folder, save;
    /** Rename, Delete, Done: four in a row with "Save" (recordings tab), three wider ones in the other tabs. */
    private ButtonWidget rename4, delete4, done4, rename3, delete3, done3;
    private String status;
    private String info;
    private DateTimeFormatter dateFormat;

    public LibraryScreen(Screen parent) {
        this.parent = parent;
    }

    private static String t(String key, Object... args) {
        return Lang.INSTANCE.t(key, args);
    }

    @Override
    public void init() {
        openedMs = System.currentTimeMillis(); // moving lines start at their start (0.9.8)
        dateFormat = formatter();
        list = new EntryList();
        int cx = width / 2;
        buttons.clear();
        buttons.add(tabRecordings = new TabButton(ID_TAB_RECORDINGS, cx - 154, 22, 116, 20));
        buttons.add(tabClips = new TabButton(ID_TAB_CLIPS, cx - 36, 22, 94, 20));
        buttons.add(tabSaves = new TabButton(ID_TAB_SAVES, cx + 60, 22, 94, 20));
        buttons.add(watch = new ButtonWidget(ID_WATCH, cx - 154, height - 52, 100, 20, t("library.watch")));
        buttons.add(export = new ButtonWidget(ID_EXPORT, cx - 50, height - 52, 100, 20, t("library.export")));
        buttons.add(folder = new ButtonWidget(ID_FOLDER, cx + 54, height - 52, 100, 20, t("library.folder")));
        buttons.add(rename4 = new ButtonWidget(ID_RENAME, cx - 154, height - 28, 75, 20, t("library.rename")));
        buttons.add(save = new ButtonWidget(ID_SAVE, cx - 77, height - 28, 75, 20, t("library.save")));
        buttons.add(delete4 = new ButtonWidget(ID_DELETE, cx, height - 28, 75, 20, t("library.delete")));
        buttons.add(done4 = new ButtonWidget(ID_DONE, cx + 77, height - 28, 77, 20, t("library.done")));
        buttons.add(rename3 = new ButtonWidget(ID_RENAME, cx - 154, height - 28, 100, 20, t("library.rename")));
        buttons.add(delete3 = new ButtonWidget(ID_DELETE, cx - 50, height - 28, 100, 20, t("library.delete")));
        buttons.add(done3 = new ButtonWidget(ID_DONE, cx + 54, height - 28, 100, 20, t("library.done")));
        reload();
    }

    private static DateTimeFormatter formatter() {
        try {
            return DateTimeFormatter.ofPattern(t("library.dateFormat")).withZone(ZoneId.systemDefault());
        } catch (IllegalArgumentException e) {
            return DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault());
        }
    }

    /** Reads the current tab's folder on the IO thread; the result replaces the list on the client thread. */
    private void reload() {
        loading = true;
        int gen = ++generation;
        boolean wantClips = clips;
        Path dir = folderOf(tab);
        Path[] all = {Library.INSTANCE.getRecordings(), Library.INSTANCE.getClips(), Library.INSTANCE.getSaves()};
        updateButtons();
        GameRewind.INSTANCE.getIo().execute(() -> {
            List<ReplayInfo> loaded;
            try {
                loaded = LibraryIndex.load(dir, wantClips);
            } catch (Throwable t) {
                Log.warn("Could not read " + dir, t);
                loaded = List.of();
            }
            int[] n = new int[3];
            for (int i = 0; i < 3; i++) n[i] = LibraryFiles.list(all[i]).size(); // the counts on the tabs
            List<ReplayInfo> result = loaded;
            Minecraft.getInstance().executeTask(() -> {
                if (gen != generation) return; // tab switched meanwhile
                entries = result;
                System.arraycopy(n, 0, counts, 0, 3);
                loading = false;
                updateButtons();
            });
        });
    }

    private int selectedIndex() {
        if (selectedPath == null) return -1;
        for (int i = 0; i < entries.size(); i++) if (entries.get(i).file().equals(selectedPath)) return i;
        return -1;
    }

    private ReplayInfo selected() {
        int i = selectedIndex();
        return i < 0 ? null : entries.get(i);
    }

    private static boolean isOpenInViewer(ReplayInfo e) {
        ReplayPlayer p = Replays.INSTANCE.current();
        return p != null && p.file().equals(e.file());
    }

    private static Path folderOf(Tab tab) {
        return switch (tab) {
            case RECORDINGS -> Library.INSTANCE.getRecordings();
            case CLIPS -> Library.INSTANCE.getClips();
            case SAVES -> Library.INSTANCE.getSaves();
        };
    }

    private void updateButtons() {
        int keep = (int) GameRewindConfig.INSTANCE.getKeepRecordings();
        tabRecordings.message = counts[0] < 0 ? t("library.tab.recordings") : t("library.tab.recordingsCount", counts[0], keep);
        tabClips.message = counts[1] < 0 ? t("library.tab.clips") : t("library.tab.clipsCount", counts[1]);
        tabSaves.message = counts[2] < 0 ? t("library.tab.saves") : t("library.tab.savesCount", counts[2]);
        tabRecordings.setOpen(tab == Tab.RECORDINGS);
        tabClips.setOpen(tab == Tab.CLIPS);
        tabSaves.setOpen(tab == Tab.SAVES);
        ReplayInfo e = selected();
        boolean busy = e != null && isOpenInViewer(e);
        watch.active = e != null && e.readable() && !busy;
        export.active = e != null && e.readable() && !dev.gamerewind.mc.VideoExport.running();
        folder.active = true;
        // "Save" only for kept recordings (clips are never deleted automatically anyway)
        boolean saving = tab == Tab.RECORDINGS;
        save.visible = saving;
        save.active = saving && e != null && !busy;
        for (ButtonWidget b : new ButtonWidget[] {rename4, delete4, done4}) b.visible = saving;
        for (ButtonWidget b : new ButtonWidget[] {rename3, delete3, done3}) b.visible = !saving;
        for (ButtonWidget b : new ButtonWidget[] {rename4, rename3, delete4, delete3}) b.active = e != null && !busy;
    }

    // ------------------------------------------------------------------ actions

    @Override
    protected void buttonClicked(ButtonWidget button) {
        if (!button.active || !button.visible) return;
        switch (button.id) {
            case ID_TAB_RECORDINGS, ID_TAB_CLIPS, ID_TAB_SAVES -> {
                tab = button.id == ID_TAB_CLIPS ? Tab.CLIPS : button.id == ID_TAB_SAVES ? Tab.SAVES : Tab.RECORDINGS;
                clips = tab == Tab.CLIPS;
                lastTab = tab;
                selectedPath = null;
                entries = List.of();
                status = null;
                reload();
            }
            case ID_WATCH -> watch();
            case ID_EXPORT -> {
                ReplayInfo e = selected();
                if (e != null && e.readable()) minecraft.openScreen(new ExportScreen(null, e.file(), this));
            }
            case ID_FOLDER -> {
                switch (tab) {
                    case CLIPS -> Library.INSTANCE.openClipsFolder();
                    case SAVES -> Library.INSTANCE.openSavesFolder();
                    default -> Library.INSTANCE.openRecordingsFolder();
                }
            }
            case ID_SAVE -> saveSelected();
            case ID_RENAME -> {
                ReplayInfo e = selected();
                if (e != null) minecraft.openScreen(new RenameScreen(this, e.name(), name -> renameTo(e, name)));
            }
            case ID_DELETE -> {
                ReplayInfo e = selected();
                if (e != null) {
                    minecraft.openScreen(new ConfirmScreen(this, t("library.delete.title", e.name()),
                        t("library.delete.text"), t("library.delete.confirm"), t("library.cancel"), CONFIRM_DELETE));
                }
            }
            case ID_DONE -> close();
            default -> list.buttonClicked(button);
        }
    }

    private void watch() {
        ReplayInfo e = selected();
        if (e == null || !e.readable()) return;
        if (minecraft.world != null && !Replays.isActive()) {
            // spec 8.1: the viewer only runs without a world/server – ask first
            String text = GameRewindConfig.INSTANCE.getReturnAfterReplay()
                ? t("library.leave.textReturn") : t("library.leave.text");
            minecraft.openScreen(new ConfirmScreen(this, t("library.leave.title"), text, t("library.leave.confirm"),
                t("library.cancel"), CONFIRM_LEAVE));
            return;
        }
        Replays.INSTANCE.open(e.file(), true);
    }

    @Override
    public void confirmResult(boolean yes, int id) {
        ReplayInfo e = selected();
        if (yes && e != null && id == CONFIRM_LEAVE) {
            Replays.INSTANCE.open(e.file(), true); // leaves the world; the replay starts on the next tick
            return;
        }
        minecraft.openScreen(this);
        if (yes && e != null && id == CONFIRM_DELETE) {
            Path file = e.file();
            GameRewind.INSTANCE.getIo().execute(() -> {
                try {
                    LibraryFiles.delete(file);
                    LibraryIndex.forget(file);
                    Log.info("Deleted " + file.getFileName() + " from the overview");
                    afterFileChange(null, null);
                } catch (Exception ex) {
                    Log.warn("Could not delete " + file, ex);
                    afterFileChange(null, t("library.delete.failed", String.valueOf(ex.getMessage())));
                }
            });
        }
    }

    /** "Save": into the Saves folder, where it is never deleted automatically (IO thread). */
    private void saveSelected() {
        ReplayInfo e = selected();
        if (e == null || tab != Tab.RECORDINGS || isOpenInViewer(e)) return;
        Path file = e.file();
        GameRewind.INSTANCE.getIo().execute(() -> {
            try {
                Path saved = LibraryFiles.moveInto(file, Library.INSTANCE.getSaves());
                LibraryIndex.forget(file);
                Log.info("Saved " + file.getFileName() + " to " + saved);
                afterFileChange(null, null, t("library.save.done", e.name()));
            } catch (Exception ex) {
                Log.warn("Could not save " + file, ex);
                afterFileChange(file, t("library.save.failed", String.valueOf(ex.getMessage())));
            }
        });
    }

    private void renameTo(ReplayInfo e, String name) {
        Path file = e.file();
        GameRewind.INSTANCE.getIo().execute(() -> {
            try {
                Path renamed = LibraryFiles.rename(file, name);
                LibraryIndex.forget(file);
                Log.info("Renamed " + file.getFileName() + " to " + renamed.getFileName());
                afterFileChange(renamed, null);
            } catch (java.nio.file.FileAlreadyExistsException ex) {
                afterFileChange(file, t("library.rename.exists"));
            } catch (Exception ex) {
                Log.warn("Could not rename " + file, ex);
                afterFileChange(file, t("library.rename.failed", String.valueOf(ex.getMessage())));
            }
        });
    }

    /** IO thread → client thread: refresh the list and show a message. */
    private void afterFileChange(Path select, String message) {
        afterFileChange(select, message, null);
    }

    /** {@code info}: a green message instead of a red one. */
    private void afterFileChange(Path select, String message, String info) {
        Minecraft.getInstance().executeTask(() -> {
            selectedPath = select;
            status = message;
            this.info = info;
            if (minecraft != null && minecraft.screen == this) reload();
        });
    }

    private void close() {
        minecraft.openScreen(parent);
    }

    @Override
    protected void keyPressed(char chr, int key) {
        if (key == 1) { // Esc: back to where the overview was opened from
            close();
            return;
        }
        if ((key == 28 || key == 156) && watch.active) { // Enter
            watch();
            return;
        }
        super.keyPressed(chr, key);
    }

    @Override
    public void handleMouse() {
        super.handleMouse();
        list.handleMouse();
    }

    @Override
    public void render(int mouseX, int mouseY, float delta) {
        list.render(mouseX, mouseY, delta);
        drawCenteredString(textRenderer, t("library.title"), width / 2, 8, 0xFFFFFF);
        int middle = (TOP + height - 64) / 2;
        if (loading) {
            drawCenteredString(textRenderer, t("library.loading"), width / 2, middle, 0xA0A0A0);
        } else if (entries.isEmpty()) {
            String which = switch (tab) {
                case CLIPS -> "clips";
                case SAVES -> "saves";
                default -> "recordings";
            };
            drawCenteredString(textRenderer, t("library.empty." + which), width / 2, middle - 6, 0xA0A0A0);
            drawCenteredString(textRenderer, t("library.hint." + which, (int) GameRewindConfig.INSTANCE.getKeepRecordings()),
                width / 2, middle + 6, 0x808080);
        }
        if (status != null) drawCenteredString(textRenderer, status, width / 2, height - 62, 0xFF5555);
        else if (info != null) drawCenteredString(textRenderer, info, width / 2, height - 62, 0x55FF55);
        super.render(mouseX, mouseY, delta);
    }

    // ------------------------------------------------------------------ list

    private String title(ReplayInfo e) {
        return e.autoNamed() ? server(e) : e.name();
    }

    private static String server(ReplayInfo e) {
        String s = e.server();
        if (s.isEmpty() || s.equals("unbekannt")) return t("library.unknownServer");
        if (s.equals("Singleplayer") || s.equals("Einzelspieler")) { // older files used the German word
            return e.world().isEmpty() ? t("library.singleplayer") : t("library.singleplayer") + ": " + e.world();
        }
        return s;
    }

    /**
     * One line of a row, at most {@code width} wide. Too long: cut off, or with "Long lines in the overview move"
     * (0.9.8, client: "Die dritte Zeile … ist meistens sehr lang. Zu lang. Man kann nicht alles lesen … eine bewegende
     * Sicht: Da soll dann der Name, wenn er zu lang ist, immer so nach links und wieder zurück nach rechts scrollen")
     * it moves slowly to its end and back ({@link ViewerMath#marqueeOffset}), drawn only inside its row (scissor).
     */
    private void drawLine(TextRenderer tr, String text, int x, int y, int width, int color) {
        int overflow = tr.getWidth(text) - width;
        if (overflow <= 0 || !GameRewindConfig.INSTANCE.getMovingLines() || !Scissor.available()
            || !Scissor.begin(x, y - 1, width, 10, this.width, this.height, minecraft.width, minecraft.height)) {
            drawString(tr, tr.trim(text, width), x, y, color);
            return;
        }
        try {
            double offset = ViewerMath.marqueeOffset(overflow, System.currentTimeMillis() - openedMs);
            tr.drawWithShadow(text, (float) (x - offset), y, color);
        } finally {
            Scissor.end();
        }
    }

    private static void append(StringBuilder line, String part) {
        if (!line.isEmpty()) line.append("  \u00B7  ");
        line.append(part);
    }

    /** A detected game (not a clip, a manual or an older recording). */
    private static boolean isGame(ReplayInfo e) {
        return !e.clip() && !"clip".equals(e.type()) && !"manual".equals(e.type()) && !e.type().isEmpty();
    }

    private static String type(ReplayInfo e) {
        if (e.clip() || "clip".equals(e.type())) return t("library.type.clip");
        if ("manual".equals(e.type())) return t("library.type.manual");
        if (e.type().isEmpty()) return t("library.type.recording");
        return t("library.type.game");
    }

    static String clock(long ms) {
        long s = Math.max(0, ms / 1000);
        return s >= 3600 ? String.format("%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
            : String.format("%d:%02d", s / 60, s % 60);
    }

    static String fileSize(long bytes) {
        return bytes >= 1_000_000 ? String.format("%.1f MB", bytes / 1e6) : String.format("%d KB", Math.max(1, bytes / 1000));
    }

    private final class EntryList extends ListWidget {
        EntryList() {
            super(LibraryScreen.this.minecraft, LibraryScreen.this.width, LibraryScreen.this.height, TOP,
                LibraryScreen.this.height - 64, 36);
        }

        @Override
        protected int size() {
            return entries.size();
        }

        @Override
        protected void entryClicked(int index, boolean doubleClick, int mouseX, int mouseY) {
            if (index < 0 || index >= entries.size()) return;
            selectedPath = entries.get(index).file();
            status = null;
            updateButtons();
            if (doubleClick && watch.active) watch();
        }

        @Override
        protected boolean isEntrySelected(int index) {
            return index < entries.size() && entries.get(index).file().equals(selectedPath);
        }

        @Override
        protected void renderBackground() {
            LibraryScreen.this.renderBackground();
        }

        @Override
        protected void renderEntry(int index, int x, int y, int rowHeight, int mouseX, int mouseY) {
            if (index >= entries.size()) return;
            ReplayInfo e = entries.get(index);
            int maxWidth = ROW_WIDTH - 6;
            var tr = LibraryScreen.this.textRenderer;
            // won or lost (0.9.4), on the right of the first line in its colour
            String result = switch (e.result()) {
                case "win" -> t("result.win");
                case "loss" -> t("result.loss");
                case "draw" -> t("result.draw");
                default -> "";
            };
            int resultWidth = result.isEmpty() ? 0 : tr.getWidth(result);
            if (!result.isEmpty()) {
                int c = switch (e.result()) {
                    case "win" -> 0x55FF55;
                    case "loss" -> 0xFF5555;
                    default -> 0xFFFF55;
                };
                drawString(tr, result, x + maxWidth - resultWidth, y + 1, c);
            }
            drawLine(tr, title(e), x + 2, y + 1, maxWidth - (resultWidth > 0 ? resultWidth + 6 : 0), 0xFFFFFF);
            String line2 = dateFormat.format(Instant.ofEpochMilli(e.recordedAtMs())) + "  \u00B7  "
                + (e.readable() ? clock(e.durationMs()) + "  \u00B7  " : "") + fileSize(e.sizeBytes());
            drawLine(tr, line2, x + 2, y + 12, maxWidth, 0x808080);
            // a game says what it was, not "Game" first (0.9.7, client: "Mach bitte aus dieser Beschreibung … dieses
            // Game am Anfang raus … Wenn man eigene manuelle Aufnahmen mit F9 macht, soll es immer noch Manual
            // recording heißen"); clips and manual recordings keep their word, a game without details too
            StringBuilder line3 = new StringBuilder();
            if (!e.autoNamed()) append(line3, server(e));
            if (!e.mode().isEmpty()) append(line3, e.mode());
            if (!e.map().isEmpty()) append(line3, e.map());
            if (!e.opponent().isEmpty()) append(line3, t("word.vs") + ' ' + e.opponent());
            if (!isGame(e) || line3.isEmpty()) line3.insert(0, line3.isEmpty() ? type(e) : type(e) + "  \u00B7  ");
            int color = 0x808080;
            if (!e.readable()) {
                line3.append("  \u00B7  ").append(t("library.unreadable"));
                color = 0xFF5555;
            } else if (e.damaged()) {
                line3.append("  \u00B7  ").append(t("library.damaged"));
                color = 0xFFAA00;
            }
            if (isOpenInViewer(e)) line3.append("  \u00B7  ").append(t("library.playing"));
            drawLine(tr, line3.toString(), x + 2, y + 23, maxWidth, color);
        }

        @Override
        public int getRowWidth() {
            return ROW_WIDTH;
        }

        @Override
        protected int getScrollbarPosition() {
            return this.width / 2 + ROW_WIDTH / 2 + 6;
        }
    }
}

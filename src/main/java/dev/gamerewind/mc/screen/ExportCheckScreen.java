package dev.gamerewind.mc.screen;

import dev.gamerewind.Exports;
import dev.gamerewind.export.Ffmpeg;
import dev.gamerewind.export.FfmpegAdvice;
import dev.gamerewind.export.GpuHint;
import dev.gamerewind.mc.Lwjgl;
import dev.gamerewind.ui.GameRewindConfig;
import dev.gamerewind.ui.Lang;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * The second page of the export dialog (0.9.3): after "Export", only if something about FFmpeg, the export folder or
 * the free space is not right ({@link FfmpegAdvice}) – FFmpeg missing or still packed, not starting, without a
 * working encoder, not using the graphics card, several copies, the folder not writable, little space. Problems that
 * stop the export have no "Export anyway". Warnings the player accepted with "Export anyway" are not asked again
 * until the game restarts (except the space). While FFmpeg is still being checked it waits and then starts by
 * itself if all is well.
 */
public final class ExportCheckScreen extends Screen {
    private static final int ID_ANYWAY = 1, ID_AGAIN = 2, ID_FOLDER = 3, ID_DOWNLOAD = 4, ID_BACK = 5;
    /** FFmpeg 7.1.1 at gyan.dev's mirror: built for NVIDIA's older encoder interface (GTX 9xx/10xx, 0.9.1). */
    static final String OLDER_FFMPEG_PAGE = "https://github.com/GyanD/codexffmpeg/releases/tag/7.1.1";
    /** Warnings answered with "Export anyway" in this game session. */
    private static final Set<FfmpegAdvice.Kind> ACCEPTED = EnumSet.noneOf(FfmpegAdvice.Kind.class);

    /** What the export is going to make: for the FFmpeg check and the size guess. */
    public record Job(int width, int height, int fps, Ffmpeg.Quality quality, long durationUs) {}

    private final Screen back;
    private final Job job;
    private final Runnable start;
    private Exports.FfmpegStatus status;
    private List<FfmpegAdvice.Advice> advice;
    private GpuHint.Hint gpu;
    private ButtonWidget anyway, download;
    private int ticks;

    ExportCheckScreen(Screen back, Job job, Runnable start) {
        this.back = back;
        this.job = job;
        this.start = start;
    }

    private static String t(String key, Object... args) {
        return Lang.INSTANCE.t(key, args);
    }

    @Override
    public boolean shouldPauseGame() {
        return false;
    }

    /**
     * What stands in the way of this export, without the warnings already accepted – or null while FFmpeg is still
     * being checked. Render thread (asks OpenGL which graphics card it is).
     */
    static List<FfmpegAdvice.Advice> adviceFor(Job job, Exports.FfmpegStatus status, GpuHint.Hint[] gpuOut) {
        if (status == null || status.getChecking()) return null;
        Ffmpeg.Encoder preferred = GameRewindConfig.INSTANCE.getVideoEncoder().getEncoder();
        GpuHint.Hint gpu = status.getEncoder() == null ? null : GpuHint.of(Lwjgl.glString(0x1F00), Lwjgl.glString(0x1F01),
            status.getEncoder(), preferred != null && !preferred.hardware, status.getSkipped());
        if (gpuOut != null) gpuOut[0] = gpu;
        Path folder = Exports.INSTANCE.getFolder();
        String folderProblem = null;
        long free = -1;
        try {
            Files.createDirectories(folder);
            if (!Files.isWritable(folder)) folderProblem = folder.toString();
            free = Files.getFileStore(folder).getUsableSpace();
        } catch (Exception e) {
            folderProblem = folder + " (" + e.getClass().getSimpleName() + ")";
        }
        Path root = Exports.INSTANCE.getFfmpegFolder().getParent();
        FfmpegAdvice.Facts facts = new FfmpegAdvice.Facts(status.getPath() != null,
            status.getPath() == null ? "" : status.getPath().toString(), status.getVersion() != null, status.getEncoder(),
            status.getSkipped(), gpu, status.getPath() == null ? FfmpegAdvice.packedFiles(Exports.INSTANCE.getFfmpegFolder())
            : List.of(), Ffmpeg.ownCopies(root), folderProblem, free,
            FfmpegAdvice.estimateBytes(job.durationUs(), job.width(), job.height(), job.fps(), job.quality()));
        List<FfmpegAdvice.Advice> out = new ArrayList<>();
        for (FfmpegAdvice.Advice a : FfmpegAdvice.of(facts)) if (a.blocking() || !ACCEPTED.contains(a.kind())) out.add(a);
        return out;
    }

    private Exports.FfmpegStatus currentStatus() {
        return Exports.ffmpegStatus(job.width(), job.height(), job.fps(), job.quality());
    }

    @Override
    public void init() {
        buttons.clear();
        int cx = width / 2;
        buttons.add(anyway = new ButtonWidget(ID_ANYWAY, cx - 152, height - 52, 148, 20, t("export.check.anyway")));
        buttons.add(new ButtonWidget(ID_AGAIN, cx + 4, height - 52, 148, 20, t("export.check.again")));
        buttons.add(new ButtonWidget(ID_FOLDER, cx - 152, height - 28, 98, 20, t("export.check.folder")));
        buttons.add(download = new ButtonWidget(ID_DOWNLOAD, cx - 50, height - 28, 98, 20, t("export.check.download")));
        buttons.add(new ButtonWidget(ID_BACK, cx + 52, height - 28, 100, 20, t("export.check.back")));
        refresh();
    }

    private void refresh() {
        status = currentStatus();
        GpuHint.Hint[] g = new GpuHint.Hint[1];
        advice = adviceFor(job, status, g);
        gpu = g[0];
        boolean checking = advice == null;
        anyway.active = !checking && !FfmpegAdvice.blocks(advice);
        anyway.visible = !checking;
        download.message = olderFfmpeg() ? t("export.gpu.download") : t("export.check.download");
        download.visible = !checking && advice.stream().anyMatch(a -> switch (a.kind()) {
            case NOT_FOUND, ZIP, SEVEN_ZIP, SOURCE_CODE, BROKEN, NO_ENCODER -> true;
            case GPU -> gpu != null && (gpu.kind() == GpuHint.Kind.NVIDIA_OLDER_FFMPEG || gpu.kind() == GpuHint.Kind.NOT_IN_FFMPEG);
            default -> false;
        });
    }

    private boolean olderFfmpeg() {
        return gpu != null && gpu.kind() == GpuHint.Kind.NVIDIA_OLDER_FFMPEG && advice != null
            && advice.stream().anyMatch(a -> a.kind() == FfmpegAdvice.Kind.GPU);
    }

    @Override
    public void tick() {
        if (advice == null && ++ticks % 5 == 0) {
            refresh();
            if (advice != null && advice.isEmpty()) start.run(); // checked meanwhile: all is well
        }
    }

    @Override
    protected void buttonClicked(ButtonWidget b) {
        switch (b.id) {
            case ID_ANYWAY -> {
                if (advice == null || FfmpegAdvice.blocks(advice)) return;
                for (FfmpegAdvice.Advice a : advice) if (a.kind() != FfmpegAdvice.Kind.LOW_DISK) ACCEPTED.add(a.kind());
                start.run();
                return;
            }
            case ID_AGAIN -> {
                Exports.forgetFfmpegStatus();
                refresh();
                if (advice != null && advice.isEmpty()) {
                    start.run();
                    return;
                }
            }
            case ID_FOLDER -> {
                Exports.INSTANCE.openFfmpegFolder();
                Exports.forgetFfmpegStatus(); // look again when the window gets focus back
            }
            case ID_DOWNLOAD -> browse(olderFfmpeg() ? OLDER_FFMPEG_PAGE : ExportScreen.DOWNLOAD_PAGE);
            case ID_BACK -> {
                minecraft.openScreen(back);
                return;
            }
            default -> { }
        }
        refresh();
    }

    private static void browse(String url) {
        try {
            org.polyfrost.oneconfig.api.platform.v1.DesktopHelper.browse(java.net.URI.create(url));
        } catch (Throwable ignored) {
            // no browser: the address is written on the page
        }
    }

    @Override
    protected void keyPressed(char chr, int key) {
        if (key == 1) { // Esc: back to the choices
            minecraft.openScreen(back);
            return;
        }
        super.keyPressed(chr, key);
    }

    @Override
    public void render(int mouseX, int mouseY, float delta) {
        renderBackground();
        int cx = width / 2;
        drawCenteredString(textRenderer, t("export.check.title"), cx, 12, 0xFFFFFF);
        List<String[]> lines = new ArrayList<>(); // {text, colour}
        if (advice == null) {
            lines.add(new String[] {t("export.check.checking"), "A0A0A0"});
        } else {
            for (FfmpegAdvice.Advice a : advice) add(lines, a);
            if (!FfmpegAdvice.blocks(advice)) lines.add(new String[] {t("export.check.once"), "808080"});
        }
        int y = 32, maxY = height - 60, wrap = Math.min(width - 40, 400);
        for (String[] l : lines) {
            if (l[0].isEmpty()) {
                y += 6;
                continue;
            }
            for (String part : textRenderer.split(l[0], wrap)) {
                if (y > maxY) break;
                drawCenteredString(textRenderer, part, cx, y, Integer.parseInt(l[1], 16));
                y += 10;
            }
        }
        super.render(mouseX, mouseY, delta);
    }

    private void add(List<String[]> lines, FfmpegAdvice.Advice a) {
        String red = "FF5555", orange = "FFAA00", text = "E0E0E0";
        switch (a.kind()) {
            case EXPORT_FOLDER -> {
                lines.add(new String[] {t("export.check.exportFolder"), red});
                lines.add(new String[] {t("export.check.exportFolder.text", a.detail()), text});
            }
            case NOT_FOUND -> {
                lines.add(new String[] {t("export.check.notFound"), red});
                lines.add(new String[] {t("export.check.notFound.text"), text});
            }
            case ZIP -> lines.add(new String[] {t("export.check.zip", a.detail()), orange});
            case SEVEN_ZIP -> lines.add(new String[] {t("export.check.sevenZip", a.detail()), orange});
            case SOURCE_CODE -> lines.add(new String[] {t("export.check.source", a.detail()), orange});
            case BROKEN -> {
                lines.add(new String[] {t("export.check.broken"), red});
                lines.add(new String[] {t("export.check.broken.text", a.detail()), text});
            }
            case NO_ENCODER -> {
                lines.add(new String[] {t("export.check.noEncoder"), red});
                lines.add(new String[] {t("export.check.noEncoder.text"), text});
                if (!a.detail().isEmpty()) lines.add(new String[] {a.detail(), "A0A0A0"});
            }
            case GPU -> {
                lines.add(new String[] {t("export.gpu.title"), orange});
                if (gpu != null) lines.add(new String[] {gpuText(gpu), text});
                lines.add(new String[] {t("export.check.slower"), text});
            }
            case SEVERAL -> {
                lines.add(new String[] {t("export.check.several"), orange});
                lines.add(new String[] {t("export.check.several.text", a.detail()), text});
            }
            case LOW_DISK -> {
                String[] mb = a.detail().split("\\|");
                lines.add(new String[] {t("export.check.disk"), orange});
                lines.add(new String[] {"?".equals(mb[1]) ? t("export.check.disk.text", mb[0])
                    : t("export.check.disk.needed", mb[0], mb[1]), text});
            }
        }
        lines.add(new String[] {"", text});
    }

    private static String gpuText(GpuHint.Hint hint) {
        String versions = hint.required() != null && hint.found() != null
            ? t("export.gpu.versions", hint.required(), hint.found()) : "";
        String error = hint.error() == null ? "" : hint.error().length() > 90 ? hint.error().substring(0, 90) + "…" : hint.error();
        return switch (hint.kind()) {
            case NVIDIA_OLDER_FFMPEG -> t("export.gpu.olderFfmpeg", hint.card(), versions);
            case NVIDIA_UPDATE_DRIVER -> t("export.gpu.nvidiaDriver", hint.card(), versions);
            case NOT_IN_FFMPEG -> t("export.gpu.notInFfmpeg", hint.card());
            case AMD_DRIVER -> t("export.gpu.amdDriver", hint.card(), error);
            case INTEL_DRIVER -> t("export.gpu.intelDriver", hint.card(), error);
            case OTHER -> t("export.gpu.other", hint.card(), error);
        };
    }

    /** Opens this page (or starts at once if nothing stands in the way). */
    static void open(net.minecraft.client.Minecraft mc, Screen back, Job job, Runnable start) {
        Exports.FfmpegStatus s = Exports.ffmpegStatus(job.width(), job.height(), job.fps(), job.quality());
        List<FfmpegAdvice.Advice> a = adviceFor(job, s, null);
        if (a != null && a.isEmpty()) start.run();
        else mc.openScreen(new ExportCheckScreen(back, job, start));
    }
}

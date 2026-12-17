package dev.gamerewind.export;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * What the second page of the export dialog says before a video export (0.9.3, client: "erst wenn man auf
 * Exportieren drückt und erkannt wird, dass es nicht die optimale Version ist, kommt ein zweites Fenster … falls gar
 * kein FFmpeg erkannt wird … falls im FFmpeg-Ordner eine Zip-Datei gefunden wird … andere Fehlermeldungen in Bezug
 * auf FFmpeg"). Problems that stop the export ({@link Advice#blocking}) and warnings that let it run anyway. No
 * advice: the export starts at once. Minecraft-independent, tested.
 */
public final class FfmpegAdvice {
    private FfmpegAdvice() {}

    public enum Kind {
        /** No FFmpeg anywhere. */
        NOT_FOUND,
        /** A packed download lies in the FFmpeg folder (detail: its name). */
        ZIP,
        /** A .7z download – Windows' own unpacking often cannot open it. */
        SEVEN_ZIP,
        /** FFmpeg's source code instead of the program. */
        SOURCE_CODE,
        /** Found, but it does not start (detail: its path). */
        BROKEN,
        /** It starts, but no video encoder works (detail: FFmpeg's first error). */
        NO_ENCODER,
        /** It works, but without the graphics card ({@link GpuHint}). */
        GPU,
        /** Several FFmpeg in the FFmpeg folder (detail: the one used). */
        SEVERAL,
        /** The export folder cannot be written (detail: folder and reason). */
        EXPORT_FOLDER,
        /** Little space left where the video goes (detail: free MB, needed MB or "?"). */
        LOW_DISK
    }

    public record Advice(Kind kind, boolean blocking, String detail) {}

    /** Below this much free space a warning comes in any case. */
    static final long LOW_DISK_BYTES = 500L * 1024 * 1024;

    /** Everything the page needs to know, collected in the background. */
    public record Facts(boolean found, String path, boolean starts, Ffmpeg.Encoder encoder, List<String> skipped,
                        GpuHint.Hint gpu, List<String> packed, int ownCopies, String folderProblem, long freeBytes,
                        long neededBytes) {}

    public static List<Advice> of(Facts f) {
        List<Advice> out = new ArrayList<>();
        if (f.folderProblem() != null) out.add(new Advice(Kind.EXPORT_FOLDER, true, f.folderProblem()));
        if (!f.found()) {
            out.add(new Advice(Kind.NOT_FOUND, true, ""));
            for (String name : f.packed()) {
                String n = name.toLowerCase(Locale.ROOT);
                if (n.endsWith(".zip")) out.add(new Advice(Kind.ZIP, true, name));
                else if (n.endsWith(".7z")) out.add(new Advice(Kind.SEVEN_ZIP, true, name));
                else out.add(new Advice(Kind.SOURCE_CODE, true, name));
            }
        } else if (!f.starts()) {
            out.add(new Advice(Kind.BROKEN, true, f.path()));
        } else if (f.encoder() == null) {
            out.add(new Advice(Kind.NO_ENCODER, true, f.skipped().isEmpty() ? "" : f.skipped().get(0)));
        } else {
            if (f.ownCopies() > 1) out.add(new Advice(Kind.SEVERAL, false, f.path()));
            if (f.gpu() != null) out.add(new Advice(Kind.GPU, false, ""));
        }
        if (f.freeBytes() >= 0 && (f.freeBytes() < LOW_DISK_BYTES || f.neededBytes() > f.freeBytes())) {
            String needed = f.neededBytes() > 0 ? String.valueOf(f.neededBytes() / (1024 * 1024)) : "?";
            out.add(new Advice(Kind.LOW_DISK, false, f.freeBytes() / (1024 * 1024) + "|" + needed));
        }
        return out;
    }

    public static boolean blocks(List<Advice> advice) {
        for (Advice a : advice) if (a.blocking()) return true;
        return false;
    }

    /** Packed downloads (.zip, .7z, source archives) in the FFmpeg folder, up to 3 folders deep. */
    public static List<String> packedFiles(Path ffmpegFolder) {
        List<String> out = new ArrayList<>();
        if (ffmpegFolder == null || !Files.isDirectory(ffmpegFolder)) return out;
        try (Stream<Path> files = Files.walk(ffmpegFolder, 3)) {
            files.filter(Files::isRegularFile).map(p -> p.getFileName().toString()).filter(FfmpegAdvice::isPacked)
                .sorted().limit(3).forEach(out::add);
        } catch (IOException | RuntimeException ignored) {
            // unreadable folder: nothing to say about it
        }
        return out;
    }

    static boolean isPacked(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        return n.endsWith(".zip") || n.endsWith(".7z") || n.endsWith(".tar.xz") || n.endsWith(".tar.gz")
            || n.endsWith(".tar.bz2");
    }

    /**
     * A generous guess of the video's size, for the space warning: about 10 Mbit/s at 1080p, 60 fps, medium quality
     * (measured on the client's PC: 1440p, 60 fps, high = 20 Mbit/s), scaled by pixels, quality and frame rate.
     * 0 if the length is unknown.
     */
    public static long estimateBytes(long durationUs, int width, int height, int fps, Ffmpeg.Quality quality) {
        if (durationUs <= 0 || durationUs == Long.MAX_VALUE || width <= 0 || height <= 0) return 0;
        double mbit = 10.0 * (width * (double) height) / (1920.0 * 1080.0);
        mbit *= switch (quality) {
            case LOW -> 0.5;
            case MEDIUM -> 1.0;
            case HIGH -> 2.0;
        };
        mbit *= fps <= 30 ? 0.6 : 1.0;
        return (long) (mbit * 1_000_000 / 8 * (durationUs / 1_000_000.0));
    }
}

package dev.gamerewind.export;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * File names in the export folder: the recording's name, what was filmed, size and frame rate –
 * "2026-12-09_16-55-56_eu.mineman.club_EnderLumi_1920x1080_60fps.mp4". Only letters, digits, {@code . _ -}
 * (safe on every system and for links); an existing file is never overwritten ({@code _2}, {@code _3} …).
 */
public final class ExportNames {
    private ExportNames() {}

    public static String safe(String s) {
        String out = s.replaceAll("[^\\p{L}\\p{N}._-]+", "_").replaceAll("_+", "_");
        out = out.replaceAll("^[._]+|[._]+$", "");
        return out.isEmpty() ? "export" : out.length() > 80 ? out.substring(0, 80) : out;
    }

    /** Base name of a recording file without {@code .grw}. */
    public static String base(Path recording) {
        String n = recording.getFileName().toString();
        return n.toLowerCase(java.util.Locale.ROOT).endsWith(".grw") ? n.substring(0, n.length() - 4) : n;
    }

    public static String video(Path recording, String view, int width, int height, int fps) {
        return safe(base(recording) + "_" + view) + "_" + width + "x" + height + "_" + fps + "fps.mp4";
    }

    public static String replay(Path recording, boolean part) {
        return safe(base(recording) + (part ? "_part" : "")) + ".grw";
    }

    /** {@code dir/name}, or {@code name_2}, {@code name_3} … if that exists. */
    public static Path unique(Path dir, String name) {
        int dot = name.lastIndexOf('.');
        String stem = dot > 0 ? name.substring(0, dot) : name;
        String ext = dot > 0 ? name.substring(dot) : "";
        if (free(dir, stem, ext)) return dir.resolve(name);
        for (int i = 2; ; i++) {
            if (free(dir, stem + "_" + i, ext)) return dir.resolve(stem + "_" + i + ext);
        }
    }

    /** Neither the file nor its temporary parts of a video still being finished ("….part.mp4", "….part.wav"). */
    private static boolean free(Path dir, String stem, String ext) {
        return !Files.exists(dir.resolve(stem + ext)) && !Files.exists(dir.resolve(stem + ".part" + ext))
            && !Files.exists(dir.resolve(stem + ".part.wav"));
    }
}

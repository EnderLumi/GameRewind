package dev.gamerewind.library;

import dev.gamerewind.core.Log;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/**
 * File operations of the recordings library (spec 9.7), Minecraft-independent: listing, the rotation that
 * keeps the newest N recordings (clips are never touched), renaming and deleting.
 */
public final class LibraryFiles {
    private LibraryFiles() {}

    /** Finished {@code .grw} files of a folder, newest first (by last change). Missing folder = empty list. */
    public static List<Path> list(Path dir) {
        List<Path> out = new ArrayList<>();
        if (!Files.isDirectory(dir)) return out;
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir, "*.grw")) {
            for (Path p : ds) if (Files.isRegularFile(p)) out.add(p);
        } catch (IOException e) {
            Log.warn("Could not list " + dir, e);
        }
        out.sort(Comparator.comparingLong(LibraryFiles::modified).reversed().thenComparing(Path::toString));
        return out;
    }

    private static long modified(Path p) {
        try {
            return Files.getLastModifiedTime(p).toMillis();
        } catch (IOException e) {
            return 0;
        }
    }

    /**
     * Deletes the oldest recordings so that {@code keep} remain (spec F6: "the 13th deletes the oldest").
     * Files for which {@code inUse} is true (e.g. open in the viewer) are skipped and do not count as kept.
     * Returns the deleted files.
     */
    public static List<Path> rotate(Path recordingsDir, int keep, Predicate<Path> inUse) {
        List<Path> files = list(recordingsDir);
        List<Path> deleted = new ArrayList<>();
        int kept = 0;
        for (Path p : files) {
            if (kept < keep) {
                kept++;
                continue;
            }
            if (inUse.test(p)) continue;
            try {
                Files.deleteIfExists(p);
                deleted.add(p);
                Log.info("Rotation: deleted old recording " + p.getFileName() + " (keeping the newest " + keep + ")");
            } catch (IOException e) {
                Log.warn("Rotation: could not delete " + p.getFileName(), e);
            }
        }
        return deleted;
    }

    /** Characters Windows does not allow in file names, plus control characters. */
    private static final Set<Character> FORBIDDEN = Set.of('<', '>', ':', '"', '/', '\\', '|', '?', '*');
    private static final Set<String> RESERVED = Set.of("CON", "PRN", "AUX", "NUL", "COM1", "COM2", "COM3", "COM4",
        "COM5", "COM6", "COM7", "COM8", "COM9", "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9");
    public static final int MAX_NAME = 80;

    /** A name that works as a file name on Windows, macOS and Linux; empty if nothing usable is left. */
    public static String sanitize(String name) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < name.length() && b.length() < MAX_NAME; i++) {
            char c = name.charAt(i);
            if (c < 32 || c == 127 || FORBIDDEN.contains(c)) continue;
            b.append(c);
        }
        String s = b.toString().strip();
        while (s.endsWith(".")) s = s.substring(0, s.length() - 1).strip(); // Windows drops trailing dots
        if (s.toLowerCase(java.util.Locale.ROOT).endsWith(".grw")) s = s.substring(0, s.length() - 4).strip();
        if (RESERVED.contains(s.toUpperCase(java.util.Locale.ROOT))) s = s + "_";
        return s;
    }

    /**
     * Renames {@code file} to {@code <name>.grw} in the same folder. Returns the new path, or throws if the
     * name is empty after cleaning or another file already has it.
     */
    public static Path rename(Path file, String newName) throws IOException {
        String clean = sanitize(newName);
        if (clean.isEmpty()) throw new IOException("empty name");
        Path target = file.resolveSibling(clean + ".grw");
        if (target.equals(file)) return file;
        boolean sameFileOtherCase = target.toString().equalsIgnoreCase(file.toString());
        if (!sameFileOtherCase && Files.exists(target)) throw new FileAlreadyExistsException(target.getFileName().toString());
        return Files.move(file, target); // same folder: a rename, keeps the date
    }

    public static void delete(Path file) throws IOException {
        Files.delete(file);
    }

    /**
     * Moves {@code file} into {@code dir} under the same name ({@code name_2.grw} … if it is taken) – "Save" moves a
     * recording into the Saves folder, where the rotation never deletes it (0.6.1). Keeps the file date.
     */
    public static Path moveInto(Path file, Path dir) throws IOException {
        Files.createDirectories(dir);
        String name = file.getFileName().toString();
        String base = name.toLowerCase(java.util.Locale.ROOT).endsWith(".grw") ? name.substring(0, name.length() - 4) : name;
        Path target = dir.resolve(base + ".grw");
        for (int i = 2; Files.exists(target); i++) target = dir.resolve(base + "_" + i + ".grw");
        try {
            return Files.move(file, target, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        } catch (java.nio.file.AtomicMoveNotSupportedException e) {
            return Files.move(file, target); // another drive: copy + delete
        }
    }
}

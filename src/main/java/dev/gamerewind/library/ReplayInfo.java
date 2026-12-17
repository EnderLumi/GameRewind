package dev.gamerewind.library;

import dev.gamerewind.core.JsonReader;
import dev.gamerewind.format.GrwFormat;
import dev.gamerewind.format.GrwReader;
import dev.gamerewind.format.IndexEntry;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * What the recordings overview shows about one {@code .grw} file: read from its index and JSON metadata
 * (spec 9.7: date, server, mode, map, duration, size; 0.9.4: won or lost, opponent). Never throws: a file that
 * cannot be read is listed with {@link #readable()} = false.
 */
public record ReplayInfo(
    Path file,
    boolean clip,
    long sizeBytes,
    long modifiedMs,
    boolean readable,
    String error,
    long recordedAtMs,
    String server,
    String world,
    String type,
    String mode,
    String map,
    /** "win", "loss", "draw" or "" (0.9.4: the server's result rules; older recordings have none). */
    String result,
    String opponent,
    long durationMs,
    boolean damaged,
    boolean autoNamed
) {
    /** File names as GameRewind creates them: {@code 2026-12-08_21-28-03_server} / {@code Clip_server_2026-…}. */
    private static final Pattern AUTO_RECORDING = Pattern.compile("^\\d{4}-\\d{2}-\\d{2}_\\d{2}-\\d{2}-\\d{2}_.*");
    private static final Pattern AUTO_CLIP = Pattern.compile("^Clip_.*_\\d{4}-\\d{2}-\\d{2}_\\d{2}-\\d{2}-\\d{2}(_\\d+)?$");

    /** File name without {@code .grw}. */
    public String name() {
        String n = file.getFileName().toString();
        return n.endsWith(".grw") ? n.substring(0, n.length() - 4) : n;
    }

    public static boolean isAutoName(String name, boolean clip) {
        return (clip ? AUTO_CLIP : AUTO_RECORDING).matcher(name).matches();
    }

    public static ReplayInfo read(Path file, boolean clip) {
        long size = 0;
        long modified = 0;
        try {
            size = Files.size(file);
            modified = Files.getLastModifiedTime(file).toMillis();
        } catch (IOException ignored) {
            // listed as unreadable below
        }
        String name = file.getFileName().toString().replaceAll("\\.grw$", "");
        boolean auto = isAutoName(name, clip);
        GrwReader reader = null;
        try {
            boolean scanned;
            try {
                reader = GrwReader.open(file);
                scanned = false;
            } catch (IOException e) {
                reader = GrwReader.openLenient(file); // unfinished/damaged: still show what is there
                scanned = true;
            }
            Map<String, Object> meta = JsonReader.object(reader.metadataJson());
            long created = reader.fileHeader().createdAtMs();
            long recordedAt = parseTime(JsonReader.string(meta, "recordedAt", null), created > 0 ? created : modified);
            long first = reader.firstStartUs();
            long last = reader.lastEndUs();
            long view = JsonReader.number(meta, "viewStartUs", Long.MIN_VALUE);
            long from = usableViewStart(view, first, last);
            boolean damagedSegment = false;
            for (IndexEntry e : reader.segments()) damagedSegment |= (e.flags() & GrwFormat.FLAG_DAMAGED) != 0;
            boolean damaged = scanned || damagedSegment || JsonReader.bool(meta, "recovered", false)
                || JsonReader.bool(JsonReader.child(meta, "flags"), "damaged", false);
            boolean isClip = clip || JsonReader.bool(JsonReader.child(meta, "flags"), "clip", false);
            return new ReplayInfo(file, isClip, size, modified, !reader.segments().isEmpty(),
                reader.segments().isEmpty() ? "no data" : null, recordedAt,
                JsonReader.string(meta, "server", ""), JsonReader.string(meta, "world", ""),
                JsonReader.string(meta, "type", isClip ? "clip" : ""),
                JsonReader.string(meta, "mode", ""), JsonReader.string(meta, "map", ""),
                JsonReader.string(meta, "result", ""), JsonReader.string(meta, "opponent", ""),
                Math.max(0, (last - from) / 1000), damaged, auto);
        } catch (IOException | RuntimeException e) {
            return new ReplayInfo(file, clip, size, modified, false, e.getMessage() == null ? e.toString() : e.getMessage(),
                modified, "", "", clip ? "clip" : "", "", "", "", "", 0, true, auto);
        } finally {
            if (reader != null) {
                try {
                    reader.close();
                } catch (IOException ignored) {
                    // read-only
                }
            }
        }
    }

    private static long parseTime(String iso, long fallback) {
        if (iso == null) return fallback;
        try {
            return Instant.parse(iso).toEpochMilli();
        } catch (DateTimeParseException e) {
            return fallback;
        }
    }

    /**
     * Where watching starts: the view start from the metadata, or the start of the file if it has none or if it
     * leaves less than a second to watch (0.6.0 gave the recording of a game that was directly followed by the next
     * one the next game's start = its own end; such files are shown whole).
     */
    public static long usableViewStart(long viewStartUs, long firstUs, long lastUs) {
        if (viewStartUs == Long.MIN_VALUE || viewStartUs < firstUs) return firstUs;
        if (viewStartUs > lastUs - 1_000_000L) return firstUs;
        return viewStartUs;
    }
}

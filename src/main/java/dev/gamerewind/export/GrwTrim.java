package dev.gamerewind.export;

import dev.gamerewind.core.Json;
import dev.gamerewind.core.JsonReader;
import dev.gamerewind.format.GrwReader;
import dev.gamerewind.format.GrwWriter;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * "Export as replay file" for a part of a recording (spec 9.5, range set with I/O): the compressed segments are
 * copied as they are – from the last keyframe at or before the start (so the copy has a valid start state, like a
 * clip) to the segment that contains the end. The metadata gets the range ({@code viewStartUs}, {@code viewEndUs},
 * {@code clip}), so the replay of the copy starts and ends there. Without a range the file is copied whole.
 */
public final class GrwTrim {
    private GrwTrim() {}

    public record Result(Path file, int segments, long bytes) {}

    /**
     * Copies {@code [fromUs, toUs]} (session µs; {@code Long.MIN_VALUE}/{@code Long.MAX_VALUE} = from the start / to
     * the end) of {@code source} into {@code target} (written as {@code .part}, then moved into place).
     */
    public static Result copy(Path source, Path target, long fromUs, long toUs) throws IOException {
        Files.createDirectories(target.toAbsolutePath().getParent());
        try (GrwReader r = GrwReader.open(source)) {
            int count = r.segments().size();
            if (count == 0) throw new IOException("recording has no segments");
            boolean whole = fromUs <= r.firstStartUs() && toUs >= r.lastEndUs();
            if (whole) {
                Path part = target.resolveSibling(target.getFileName() + ".part");
                Files.copy(source, part, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                GrwWriter.moveIntoPlace(part, target);
                return new Result(target, count, Files.size(target));
            }
            int first = Math.max(0, r.keyframeSegmentAtOrBefore(fromUs));
            int last = first;
            for (int i = first; i < count; i++) {
                if (r.segments().get(i).startUs() < toUs) last = i;
                else break;
            }
            Path part = target.resolveSibling(target.getFileName() + ".part");
            long created = r.fileHeader().createdAtMs();
            try (GrwWriter w = GrwWriter.create(part, created)) {
                for (int i = first; i <= last; i++) {
                    GrwReader.RawSegment s = r.readRaw(i);
                    var h = s.header();
                    w.appendSegment(h.flags(), h.codecId(), h.startUs(), h.endUs(), h.uncompressedLen(), h.payloadCrc(),
                        s.compressed());
                }
                w.finish(metadata(r.metadataJson(), source, Math.max(fromUs, r.segments().get(first).startUs()),
                    Math.min(toUs, r.segments().get(last).endUs())));
            } catch (IOException | RuntimeException e) {
                Files.deleteIfExists(part);
                throw e;
            }
            GrwWriter.moveIntoPlace(part, target);
            return new Result(target, last - first + 1, Files.size(target));
        }
    }

    static byte[] metadata(String original, Path source, long fromUs, long toUs) {
        Map<String, Object> m = new LinkedHashMap<>(JsonReader.object(original));
        m.put("viewStartUs", fromUs);
        m.put("viewEndUs", toUs);
        m.put("clip", true);
        m.put("exportedFrom", source.getFileName().toString());
        Json j = Json.obj();
        for (Map.Entry<String, Object> e : m.entrySet()) j.put(e.getKey(), e.getValue());
        return j.toBytes();
    }
}

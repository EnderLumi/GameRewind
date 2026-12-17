package dev.gamerewind.record;

import dev.gamerewind.format.GrwWriter;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/** Writes a list of sealed segments as a finished {@code .grw} file (clips). Call on the IO thread. */
public final class SegmentFiles {
    private SegmentFiles() {}

    public static void append(GrwWriter writer, SealedSegment s) throws IOException {
        writer.appendSegment(s.flags, s.codecId, s.startUs, s.endUs, s.uncompressedLen, s.payloadCrc, s.data());
    }

    /** Writes {@code target}.part and renames it to {@code target} when complete. */
    public static void writeFile(Path target, List<SealedSegment> segments, long createdAtMs, byte[] metadataJson)
        throws IOException {
        Path part = target.resolveSibling(target.getFileName() + ".part");
        try (GrwWriter w = GrwWriter.create(part, createdAtMs)) {
            for (SealedSegment s : segments) append(w, s);
            w.finish(metadataJson);
        }
        GrwWriter.moveIntoPlace(part, target);
    }
}

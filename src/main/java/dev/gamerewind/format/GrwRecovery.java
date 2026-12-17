package dev.gamerewind.format;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.function.Function;

/**
 * Repairs a file whose writer never finished (crash, game closed, power loss): finds all intact segments
 * by magic + header CRC + length + payload CRC, cuts off the damaged tail and writes a fresh index,
 * metadata and footer (spec 6.3).
 */
public final class GrwRecovery {
    private GrwRecovery() {}

    /** What recovery found; handed to the metadata function so it can describe the recovered file. */
    public record Info(int segments, long firstStartUs, long lastEndUs, long bytesCutOff, boolean alreadyComplete) {}

    public record Result(Info info, boolean recovered) {}

    /**
     * @param metadata builds the metadata JSON for the repaired file (e.g. from a sidecar written when the
     *                 recording started, plus {@code "damaged": true})
     * @return {@code recovered=false} if not even the file header was readable (nothing to save)
     */
    public static Result recover(Path file, Function<Info, byte[]> metadata) throws IOException {
        try (FileChannel ch = FileChannel.open(file, StandardOpenOption.READ, StandardOpenOption.WRITE)) {
            long size = ch.size();
            if (size < GrwFormat.FILE_HEADER_SIZE) return new Result(new Info(0, 0, 0, size, false), false);
            ByteBuffer fh = ByteBuffer.allocate(GrwFormat.FILE_HEADER_SIZE);
            GrwIo.readFully(ch, fh, 0);
            fh.flip();
            try {
                GrwFormat.readFileHeader(fh);
            } catch (GrwFormatException e) {
                return new Result(new Info(0, 0, 0, size, false), false);
            }

            GrwIo.Trailer trailer = GrwIo.tryReadTrailer(ch, size);
            if (trailer != null) {
                List<IndexEntry> e = trailer.entries();
                long first = e.isEmpty() ? 0 : e.getFirst().startUs();
                long last = e.isEmpty() ? 0 : e.getLast().endUs();
                return new Result(new Info(e.size(), first, last, 0, true), true);
            }

            GrwIo.ScanResult scan = GrwIo.scan(ch, size);
            List<IndexEntry> entries = scan.entries();
            long first = entries.isEmpty() ? 0 : entries.getFirst().startUs();
            long last = entries.isEmpty() ? 0 : entries.getLast().endUs();
            Info info = new Info(entries.size(), first, last, size - scan.validEnd(), false);
            ch.truncate(scan.validEnd());
            GrwIo.writeTrailer(ch, scan.validEnd(), entries, metadata.apply(info));
            ch.force(true);
            return new Result(info, true);
        }
    }
}

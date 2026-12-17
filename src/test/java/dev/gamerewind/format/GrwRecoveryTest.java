package dev.gamerewind.format;

import dev.gamerewind.record.SealedSegment;
import dev.gamerewind.record.SegmentFiles;
import org.junit.jupiter.api.Test;

import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class GrwRecoveryTest {
    private static byte[] meta(GrwRecovery.Info info) {
        return ("{\"damaged\":true,\"segments\":" + info.segments() + "}").getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void recoversEveryCompleteSegmentAfterTruncation() throws Exception {
        List<GrwRoundTripTest.Rec> recs = GrwRoundTripTest.randomRecords(3_000, 5);
        Path dir = Files.createTempDirectory("rec");
        try (Codec codec = new DeflateCodec(1)) {
            List<SealedSegment> segs = GrwRoundTripTest.build(recs, codec);
            Path full = dir.resolve("full.grw.part");
            List<Long> segmentEnds = new ArrayList<>();
            try (GrwWriter w = GrwWriter.create(full, 7)) {
                for (SealedSegment s : segs) {
                    SegmentFiles.append(w, s);
                    segmentEnds.add(w.bytesWritten());
                }
            }
            long size = Files.size(full);
            Random rnd = new Random(3);
            for (int trial = 0; trial < 25; trial++) {
                long cut = trial == 0 ? size : GrwFormat.FILE_HEADER_SIZE + (long) (rnd.nextDouble() * (size - 32));
                Path f = dir.resolve("t" + trial + ".grw.part");
                Files.copy(full, f);
                try (FileChannel ch = FileChannel.open(f, StandardOpenOption.WRITE)) {
                    ch.truncate(cut);
                }
                int expectedSegments = 0;
                while (expectedSegments < segmentEnds.size() && segmentEnds.get(expectedSegments) <= cut) {
                    expectedSegments++;
                }
                GrwRecovery.Result res = GrwRecovery.recover(f, GrwRecoveryTest::meta);
                assertTrue(res.recovered());
                assertEquals(expectedSegments, res.info().segments(), "segments after cut at " + cut);
                try (GrwReader r = GrwReader.open(f)) {
                    assertEquals(expectedSegments, r.segments().size());
                    assertTrue(r.metadataJson().contains("\"damaged\":true"));
                    GrwRoundTripTest.readAll(r); // every payload must decode
                }
                // running recovery again is a no-op
                assertTrue(GrwRecovery.recover(f, GrwRecoveryTest::meta).info().alreadyComplete());
            }
        }
    }

    @Test
    void detectsCorruptedPayload() throws Exception {
        List<GrwRoundTripTest.Rec> recs = GrwRoundTripTest.randomRecords(2_000, 6);
        Path dir = Files.createTempDirectory("rec");
        try (Codec codec = new DeflateCodec(1)) {
            List<SealedSegment> segs = GrwRoundTripTest.build(recs, codec);
            Path f = dir.resolve("c.grw.part");
            long secondSegmentPayload;
            try (GrwWriter w = GrwWriter.create(f, 7)) {
                SegmentFiles.append(w, segs.get(0));
                secondSegmentPayload = w.bytesWritten() + GrwFormat.SEGMENT_HEADER_SIZE + 3;
                for (int i = 1; i < segs.size(); i++) SegmentFiles.append(w, segs.get(i));
            }
            try (FileChannel ch = FileChannel.open(f, StandardOpenOption.WRITE)) {
                ch.write(java.nio.ByteBuffer.wrap(new byte[]{0x55, 0x66}), secondSegmentPayload);
            }
            GrwRecovery.Result res = GrwRecovery.recover(f, GrwRecoveryTest::meta);
            assertEquals(1, res.info().segments());
        }
    }

    @Test
    void finishedFileIsLeftAlone() throws Exception {
        Path dir = Files.createTempDirectory("rec");
        Path f = dir.resolve("ok.grw");
        try (Codec codec = new DeflateCodec(1)) {
            SegmentFiles.writeFile(f, GrwRoundTripTest.build(GrwRoundTripTest.randomRecords(300, 8), codec), 1,
                "{}".getBytes(StandardCharsets.UTF_8));
        }
        long before = Files.size(f);
        GrwRecovery.Result res = GrwRecovery.recover(f, GrwRecoveryTest::meta);
        assertTrue(res.info().alreadyComplete());
        assertEquals(before, Files.size(f));
    }
}

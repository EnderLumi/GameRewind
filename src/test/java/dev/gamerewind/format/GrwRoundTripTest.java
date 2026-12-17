package dev.gamerewind.format;

import dev.gamerewind.record.SealedSegment;
import dev.gamerewind.record.SegmentBuilder;
import dev.gamerewind.record.SegmentFiles;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class GrwRoundTripTest {
    record Rec(byte type, long timeUs, byte[] data) {}

    static List<Rec> randomRecords(int n, long seed) {
        Random r = new Random(seed);
        List<Rec> out = new ArrayList<>();
        long t = 1_000;
        for (int i = 0; i < n; i++) {
            t += r.nextInt(20_000);
            int len = r.nextInt(10) == 0 ? r.nextInt(40_000) : r.nextInt(200);
            byte[] d = new byte[len];
            for (int k = 0; k < len; k++) d[k] = (byte) (r.nextInt(8) == 0 ? r.nextInt() : k % 13);
            byte type = r.nextInt(20) == 0 ? RecordType.SELF_CAMERA : RecordType.MC_PACKET;
            out.add(new Rec(type, t, d));
        }
        return out;
    }

    /** Builds segments of ~5 s like the recorder does. */
    static List<SealedSegment> build(List<Rec> recs, Codec codec) {
        SegmentBuilder b = new SegmentBuilder(codec);
        List<SealedSegment> segs = new ArrayList<>();
        boolean first = true;
        for (Rec rec : recs) {
            if (!b.isEmpty() && rec.timeUs() - b.startUs() >= 5_000_000) segs.add(b.seal());
            if (b.isEmpty() && (first || segs.size() % 3 == 0)) b.addFlags(GrwFormat.FLAG_KEYFRAME);
            first = false;
            ByteBuffer src = ByteBuffer.allocateDirect(rec.data().length + 7);
            src.position(7);
            src.put(rec.data());
            b.append(rec.type(), rec.timeUs(), src, 7, rec.data().length);
        }
        segs.add(b.seal());
        return segs;
    }

    static List<Rec> readAll(GrwReader reader) throws Exception {
        List<Rec> out = new ArrayList<>();
        RecordCursor c = new RecordCursor();
        for (int i = 0; i < reader.segments().size(); i++) {
            ByteBuffer p = reader.readPayload(i);
            c.reset(p, reader.segments().get(i).startUs());
            while (c.next()) out.add(new Rec(c.type(), c.timeUs(), c.copyBytes()));
        }
        return out;
    }

    static void assertSame(List<Rec> expected, List<Rec> actual) {
        assertEquals(expected.size(), actual.size(), "record count");
        for (int i = 0; i < expected.size(); i++) {
            assertEquals(expected.get(i).type(), actual.get(i).type(), "type #" + i);
            assertEquals(expected.get(i).timeUs(), actual.get(i).timeUs(), "time #" + i);
            assertArrayEquals(expected.get(i).data(), actual.get(i).data(), "data #" + i);
        }
    }

    @Test
    void writeReadRoundTrip() throws Exception {
        Path dir = Files.createTempDirectory("grw");
        List<Rec> recs = randomRecords(5_000, 1);
        try (Codec codec = new DeflateCodec(1)) {
            List<SealedSegment> segs = build(recs, codec);
            assertTrue(segs.size() > 5);
            Path file = dir.resolve("a.grw");
            String meta = "{\"server\":\"test\",\"ä\":\"ü\"}";
            SegmentFiles.writeFile(file, segs, 1234L, meta.getBytes(StandardCharsets.UTF_8));
            assertFalse(Files.exists(dir.resolve("a.grw.part")));
            try (GrwReader reader = GrwReader.open(file)) {
                assertFalse(reader.wasScanned());
                assertEquals(1234L, reader.fileHeader().createdAtMs());
                assertEquals(47, reader.fileHeader().protocolVersion());
                assertEquals(meta, reader.metadataJson());
                assertEquals(segs.size(), reader.segments().size());
                assertTrue(reader.segments().getFirst().hasKeyframe());
                assertSame(recs, readAll(reader));
                long mid = recs.get(recs.size() / 2).timeUs();
                int k = reader.keyframeSegmentAtOrBefore(mid);
                assertTrue(k >= 0 && reader.segments().get(k).hasKeyframe() && reader.segments().get(k).startUs() <= mid);
            }
        }
    }

    @Test
    void unknownRecordTypesCanBeSkipped() throws Exception {
        try (Codec codec = new StoreCodec()) {
            SegmentBuilder b = new SegmentBuilder(codec);
            b.append((byte) 99, 10, new byte[]{1, 2, 3}, 0, 3);
            b.append(RecordType.MC_PACKET, 20, new byte[]{4}, 0, 1);
            SealedSegment s = b.seal();
            ByteBuffer p = ByteBuffer.allocate(s.uncompressedLen);
            codec.decompress(s.data(), p, s.uncompressedLen);
            p.flip();
            RecordCursor c = new RecordCursor().reset(p, s.startUs);
            int known = 0;
            while (c.next()) if (RecordType.isKnown(c.type())) known++;
            assertEquals(1, known);
        }
    }

    @Test
    void timeNeverGoesBackwards() throws Exception {
        try (Codec codec = new StoreCodec()) {
            SegmentBuilder b = new SegmentBuilder(codec);
            b.append(RecordType.MC_PACKET, 100, new byte[1], 0, 1);
            b.append(RecordType.MC_PACKET, 90, new byte[1], 0, 1);
            assertEquals(1, b.clampedRecords());
            SealedSegment s = b.seal();
            assertEquals(100, s.endUs);
        }
    }

    @Test
    void strictOpenRejectsUnfinishedFile() throws Exception {
        Path dir = Files.createTempDirectory("grw");
        Path file = dir.resolve("b.grw.part");
        try (Codec codec = new DeflateCodec(1); GrwWriter w = GrwWriter.create(file, 1)) {
            for (SealedSegment s : build(randomRecords(500, 2), codec)) SegmentFiles.append(w, s);
        }
        assertThrows(GrwFormatException.class, () -> GrwReader.open(file).close());
        try (GrwReader r = GrwReader.openLenient(file)) {
            assertTrue(r.wasScanned());
            assertTrue(r.segments().size() > 0);
        }
    }

    @Test
    void rejectsNonGrwFiles() throws Exception {
        Path f = Files.createTempFile("x", ".grw");
        Files.write(f, "hello, this is not a replay file at all......".getBytes(StandardCharsets.UTF_8));
        assertThrows(GrwFormatException.class, () -> GrwReader.open(f).close());
    }
}

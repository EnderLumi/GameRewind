package dev.gamerewind.export;

import dev.gamerewind.core.Json;
import dev.gamerewind.core.JsonReader;
import dev.gamerewind.format.GrwFormat;
import dev.gamerewind.format.GrwReader;
import dev.gamerewind.format.GrwWriter;
import dev.gamerewind.format.RecordType;
import dev.gamerewind.format.StoreCodec;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** M8 "export as replay file" for a range: segments from the keyframe before the start up to the end, metadata. */
class GrwTrimTest {
    /** 12 segments of 5 s from 0 s, a keyframe every 30 s (segments 0, 6). */
    static Path recording() throws Exception {
        Path p = Files.createTempDirectory("trim").resolve("2026-12-09_16-55-56_eu.mineman.club.grw");
        try (GrwWriter w = GrwWriter.create(p, 1234L)) {
            for (int i = 0; i < 12; i++) {
                ByteBuffer payload = ByteBuffer.allocate(16);
                payload.put(RecordType.MC_PACKET).put((byte) 0).put((byte) 1).put((byte) i).flip();
                w.appendSegment(i % 6 == 0 ? GrwFormat.FLAG_KEYFRAME : 0, StoreCodec.ID, i * 5_000_000L, (i + 1) * 5_000_000L,
                    payload.remaining(), GrwFormat.crcRemaining(payload), payload);
            }
            w.finish(Json.obj().put("server", "eu.mineman.club").put("type", "game").put("viewStartUs", 2_000_000L)
                .put("game", Json.obj().put("server", "Minemen Club")).toBytes());
        }
        return p;
    }

    @Test
    void aRangeKeepsItsKeyframeAndNothingAfterTheEnd() throws Exception {
        Path src = recording();
        Path dst = src.resolveSibling("part.grw");
        GrwTrim.Result r = GrwTrim.copy(src, dst, 37_000_000L, 44_000_000L);
        assertEquals(3, r.segments()); // 30–35 (keyframe), 35–40, 40–45
        try (GrwReader in = GrwReader.open(dst)) {
            assertEquals(30_000_000L, in.firstStartUs());
            assertEquals(45_000_000L, in.lastEndUs());
            assertTrue(in.segments().get(0).hasKeyframe());
            assertEquals(1234L, in.fileHeader().createdAtMs());
            assertEquals(7, in.readPayload(1).get(3)); // the original segment 7, unchanged
            Map<String, Object> m = JsonReader.object(in.metadataJson());
            assertEquals(37_000_000L, m.get("viewStartUs"));
            assertEquals(44_000_000L, m.get("viewEndUs"));
            assertEquals(Boolean.TRUE, m.get("clip"));
            assertEquals("game", m.get("type"));
            assertEquals("Minemen Club", JsonReader.child(m, "game").get("server"));
            assertEquals(src.getFileName().toString(), m.get("exportedFrom"));
        }
        assertFalse(Files.exists(dst.resolveSibling("part.grw.part")));
    }

    @Test
    void theWholeRecordingIsCopiedAsItIs() throws Exception {
        Path src = recording();
        Path dst = src.resolveSibling("whole.grw");
        GrwTrim.copy(src, dst, Long.MIN_VALUE, Long.MAX_VALUE);
        assertArrayEquals(Files.readAllBytes(src), Files.readAllBytes(dst));
    }
}

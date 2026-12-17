package dev.gamerewind.library;

import dev.gamerewind.core.Json;
import dev.gamerewind.core.JsonReader;
import dev.gamerewind.format.GrwWriter;
import dev.gamerewind.format.RecordType;
import dev.gamerewind.format.StoreCodec;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class LibraryFilesTest {
    private static Path file(Path dir, String name, long ageMinutes) throws Exception {
        Path p = dir.resolve(name);
        Files.write(p, new byte[] {1, 2, 3});
        Files.setLastModifiedTime(p, FileTime.fromMillis(System.currentTimeMillis() - ageMinutes * 60_000));
        return p;
    }

    @Test
    void rotationKeepsTheNewestAndSkipsFilesInUse() throws Exception {
        Path dir = Files.createTempDirectory("rot");
        for (int i = 0; i < 15; i++) file(dir, "r" + i + ".grw", i); // r0 newest … r14 oldest
        file(dir, "running.grw.part", 100);
        file(dir, "notes.txt", 200);
        Path open = dir.resolve("r13.grw");
        List<Path> deleted = LibraryFiles.rotate(dir, 12, p -> p.equals(open));
        assertEquals(List.of(dir.resolve("r12.grw"), dir.resolve("r14.grw")), deleted);
        assertTrue(Files.exists(open), "a file open in the viewer is not deleted");
        assertTrue(Files.exists(dir.resolve("running.grw.part")), "unfinished recordings are not touched");
        assertTrue(Files.exists(dir.resolve("notes.txt")));
        assertEquals(13, LibraryFiles.list(dir).size());
        assertEquals(dir.resolve("r0.grw"), LibraryFiles.list(dir).getFirst(), "newest first");
        assertEquals(0, LibraryFiles.rotate(dir.resolve("missing"), 12, p -> false).size());
    }

    @Test
    void namesAreMadeSafeForEveryOperatingSystem() {
        assertEquals("Bedwars Sieg", LibraryFiles.sanitize("  Bedwars: Sieg?  "));
        assertEquals("ab", LibraryFiles.sanitize("a/\\b"));
        assertEquals("Final", LibraryFiles.sanitize("Final.grw"));
        assertEquals("x", LibraryFiles.sanitize("x..."));
        assertEquals("con_", LibraryFiles.sanitize("con"), "reserved Windows names get a suffix");
        assertEquals("", LibraryFiles.sanitize(" <>|* "));
        assertEquals(LibraryFiles.MAX_NAME, LibraryFiles.sanitize("a".repeat(500)).length());
        assertEquals("Grüße über Größe", LibraryFiles.sanitize("Grüße über Größe"));
    }

    @Test
    void renameKeepsFolderAndRefusesToOverwrite() throws Exception {
        Path dir = Files.createTempDirectory("ren");
        Path a = file(dir, "a.grw", 5);
        Path b = file(dir, "b.grw", 1);
        long time = Files.getLastModifiedTime(a).toMillis();
        Path renamed = LibraryFiles.rename(a, "Mein bester Clip");
        assertEquals(dir.resolve("Mein bester Clip.grw"), renamed);
        assertEquals(time, Files.getLastModifiedTime(renamed).toMillis(), "keeps its place in the list");
        assertThrows(FileAlreadyExistsException.class, () -> LibraryFiles.rename(renamed, "b"));
        assertThrows(java.io.IOException.class, () -> LibraryFiles.rename(b, "???"));
        assertEquals(b, LibraryFiles.rename(b, "b"));
    }

    @Test
    void infoIsReadFromIndexAndMetadata() throws Exception {
        Path dir = Files.createTempDirectory("info");
        Path p = dir.resolve("2026-12-08_21-28-03_eu.mineman.club.grw");
        try (GrwWriter w = GrwWriter.create(p, 1234L)) {
            ByteBuffer payload = ByteBuffer.allocate(64);
            payload.put(RecordType.MC_PACKET).put((byte) 0).put((byte) 1).put((byte) 0x03).flip();
            int len = payload.remaining();
            w.appendSegment(1, StoreCodec.ID, 1_000_000, 61_000_000, len,
                dev.gamerewind.format.GrwFormat.crcRemaining(payload), payload);
            w.finish(Json.obj().put("server", "eu.mineman.club").put("type", "manual")
                .put("recordedAt", "2026-12-08T20:28:03Z").put("viewStartUs", 11_000_000L)
                .put("flags", Json.obj().put("damaged", false).put("clip", false)).toBytes());
        }
        ReplayInfo i = ReplayInfo.read(p, false);
        assertTrue(i.readable(), String.valueOf(i.error()));
        assertEquals("eu.mineman.club", i.server());
        assertEquals("manual", i.type());
        assertEquals(50_000, i.durationMs(), "from the view start to the end");
        assertEquals(java.time.Instant.parse("2026-12-08T20:28:03Z").toEpochMilli(), i.recordedAtMs());
        assertFalse(i.damaged());
        assertTrue(i.autoNamed());
        assertEquals("2026-12-08_21-28-03_eu.mineman.club", i.name());

        Path junk = dir.resolve("Kaputt.grw");
        Files.write(junk, new byte[] {1, 2, 3});
        ReplayInfo bad = ReplayInfo.read(junk, true);
        assertFalse(bad.readable());
        assertTrue(bad.clip());
        assertFalse(bad.autoNamed());
        assertTrue(ReplayInfo.isAutoName("Clip_eu.mineman.club_2026-12-08_21-28-03", true));
        assertTrue(ReplayInfo.isAutoName("Clip_x_2026-12-08_21-28-03_2", true));
    }

    @Test
    void jsonReaderReadsOurMetadata() {
        Map<String, Object> m = JsonReader.object(Json.obj().put("a", "x\"y\\n").put("n", -12L).put("d", 1.5)
            .put("b", true).put("z", null).put("o", Json.obj().put("k", List.of(1, 2))).toString());
        assertEquals("x\"y\\n", JsonReader.string(m, "a", null));
        assertEquals(-12, JsonReader.number(m, "n", 0));
        assertEquals(1, JsonReader.number(m, "d", 0));
        assertTrue(JsonReader.bool(m, "b", false));
        assertTrue(m.containsKey("z"));
        assertEquals(List.of(1L, 2L), JsonReader.child(m, "o").get("k"));
        assertEquals(Map.of(), JsonReader.object("{broken"));
        assertEquals(Map.of(), JsonReader.object(""));
        assertEquals("ü€", JsonReader.parse("\"\\u00fc\\u20ac\""));
    }

    @Test
    void viewStartsThatLeaveNothingToWatchFallBackToTheFileStart() {
        assertEquals(25_000_000L, ReplayInfo.usableViewStart(25_000_000L, 0, 40_000_000L));
        assertEquals(0L, ReplayInfo.usableViewStart(Long.MIN_VALUE, 0, 40_000_000L));
        assertEquals(0L, ReplayInfo.usableViewStart(40_000_000L, 0, 40_000_000L)); // 0.6.0: the next game's start
        assertEquals(0L, ReplayInfo.usableViewStart(39_500_000L, 0, 40_000_000L));
        assertEquals(5L, ReplayInfo.usableViewStart(1L, 5L, 40_000_000L));
    }

    @Test
    void savingMovesIntoTheSavesFolderWithoutOverwriting() throws Exception {
        Path root = Files.createTempDirectory("saves");
        Path recordings = Files.createDirectories(root.resolve("recordings"));
        Path saves = root.resolve("saves");
        Path a = Files.writeString(recordings.resolve("game.grw"), "a");
        Path b = Files.writeString(Files.createDirectories(root.resolve("other")).resolve("game.grw"), "b");
        Path savedA = LibraryFiles.moveInto(a, saves);
        Path savedB = LibraryFiles.moveInto(b, saves);
        assertEquals(saves.resolve("game.grw"), savedA);
        assertEquals(saves.resolve("game_2.grw"), savedB);
        assertFalse(Files.exists(a));
        assertEquals("a", Files.readString(savedA));
        // the rotation of the recordings folder never sees saved files
        for (int i = 0; i < 3; i++) Files.writeString(recordings.resolve("r" + i + ".grw"), "x");
        assertEquals(2, LibraryFiles.rotate(recordings, 1, p -> false).size());
        assertEquals(2, LibraryFiles.list(saves).size());
    }
}

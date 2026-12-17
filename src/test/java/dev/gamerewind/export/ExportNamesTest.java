package dev.gamerewind.export;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class ExportNamesTest {
    @Test
    void namesAreSafeAndUnique() throws Exception {
        Path rec = Path.of("2026-12-09_16-55-56_eu.mineman.club.grw");
        assertEquals("2026-12-09_16-55-56_eu.mineman.club_EnderLumi_1920x1080_60fps.mp4",
            ExportNames.video(rec, "EnderLumi", 1920, 1080, 60));
        assertEquals("2026-12-09_16-55-56_eu.mineman.club_Freie_Kamera_1280x720_30fps.mp4",
            ExportNames.video(rec, "Freie Kamera", 1280, 720, 30));
        assertEquals("a_b_c", ExportNames.safe("a & b # c'"));
        assertEquals("export", ExportNames.safe("???"));
        assertEquals("Clip_x_part.grw", ExportNames.replay(Path.of("Clip_x.grw"), true));
        Path dir = Files.createTempDirectory("names");
        assertEquals(dir.resolve("v.mp4"), ExportNames.unique(dir, "v.mp4"));
        Files.writeString(dir.resolve("v.mp4"), "");
        Files.writeString(dir.resolve("v_2.mp4"), "");
        assertEquals(dir.resolve("v_3.mp4"), ExportNames.unique(dir, "v.mp4"));
    }

    /** A video still being finished (picture and sound in temporary files) keeps its name taken (0.8.1). */
    @Test
    void videoBeingFinishedKeepsItsName() throws Exception {
        Path dir = Files.createTempDirectory("names");
        Files.writeString(dir.resolve("w.part.mp4"), "");
        assertEquals(dir.resolve("w_2.mp4"), ExportNames.unique(dir, "w.mp4"));
        Files.writeString(dir.resolve("w_2.part.wav"), "");
        assertEquals(dir.resolve("w_3.mp4"), ExportNames.unique(dir, "w.mp4"));
        assertEquals(dir.resolve("w_3.part.mp4"), dev.gamerewind.mc.VideoExport.partFile(dir.resolve("w_3.mp4"), ".part.mp4"));
    }
}

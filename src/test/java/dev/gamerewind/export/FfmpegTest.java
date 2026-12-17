package dev.gamerewind.export;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** M8: finding FFmpeg, the command line, and which encoder really works (needs FFmpeg for the last part). */
class FfmpegTest {
    static Path ffmpeg() {
        return Ffmpeg.find("", null);
    }

    @Test
    void placesAreSearchedInOrder() throws Exception {
        Path dir = Files.createTempDirectory("ff");
        Path own = dir.resolve("gamerewind");
        String exe = Ffmpeg.exeName();
        // Windows' "Extract all" of the gyan.dev zip: a folder named after the zip around the zip's own folder
        Path unpacked = own.resolve("ffmpeg").resolve("ffmpeg-release-essentials").resolve("ffmpeg-9.1-essentials_build")
            .resolve("bin").resolve(exe);
        Files.createDirectories(unpacked.getParent());
        Files.writeString(unpacked, "");
        List<Path> c = Ffmpeg.candidates(dir.toString(), own, "/a" + java.io.File.pathSeparator + "/b", Map.of());
        assertEquals(dir.resolve(exe), c.get(0)); // the setting: a folder
        assertEquals(dir.resolve("bin").resolve(exe), c.get(1));
        assertEquals(own.resolve("ffmpeg").resolve(exe), c.get(2));
        assertEquals(own.resolve("ffmpeg").resolve("bin").resolve(exe), c.get(3));
        assertEquals(unpacked, c.get(4));
        assertTrue(c.indexOf(Path.of("/a", exe)) > 4 && c.indexOf(Path.of("/b", exe)) > c.indexOf(Path.of("/a", exe)));
        Path file = Files.writeString(dir.resolve("my-ffmpeg"), "");
        assertEquals(file, Ffmpeg.candidates(file.toString(), null, null, Map.of()).get(0)); // the setting: the program
    }

    @Test
    void commandLine() {
        List<String> c = Ffmpeg.command(Path.of("ffmpeg"), Ffmpeg.Encoder.X264, Ffmpeg.Quality.HIGH, 1920, 1080, 60, Path.of("out.mp4"));
        String s = String.join(" ", c);
        assertTrue(s.contains("-f rawvideo -pix_fmt bgra -s 1920x1080 -framerate 60 -i -"), s);
        assertTrue(s.contains("-vf vflip -c:v libx264 -preset veryfast -crf 18 -g 120 -pix_fmt yuv420p"), s);
        assertTrue(s.endsWith("-movflags +faststart out.mp4"), s);
        assertEquals("vflip,crop=1366:766:0:0", Ffmpeg.filter(1367, 767)); // odd window sizes
        assertEquals("vflip", Ffmpeg.filter(1280, 720));
        assertTrue(String.join(" ", Ffmpeg.encoderArgs(Ffmpeg.Encoder.NVENC, Ffmpeg.Quality.LOW, 1280, 720, 30))
            .contains("-c:v h264_nvenc -preset p4 -rc vbr -cq 30 -b:v 0"));
        assertTrue(String.join(" ", Ffmpeg.encoderArgs(Ffmpeg.Encoder.QSV, Ffmpeg.Quality.MEDIUM, 1280, 720, 30))
            .endsWith("-pix_fmt nv12"));
        assertEquals("12442k", Ffmpeg.bitrate(Ffmpeg.Quality.MEDIUM, 1920, 1080, 60));
    }

    @Test
    void errorTextNamesTheCause() {
        // FFmpeg 6.1's real output when an encoder cannot run (measured here)
        String nvenc = "[h264_nvenc @ 0x555632956c40] Cannot load libcuda.so.1\n"
            + "[vost#0:0/h264_nvenc @ 0x555632956840] Error while opening encoder - maybe incorrect parameters such as bit_rate, rate, width or height.\n"
            + "Error while filtering: Operation not permitted\n"
            + "[out#0/null @ 0x555632955380] Nothing was written into output file, because at least one of its streams received no packets.\n";
        assertEquals("Cannot load libcuda.so.1", Ffmpeg.cause(nvenc, "?"));
        String amf = "[vost#0:0 @ 0x564b3b876840] Unknown encoder 'h264_amf'\n[vost#0:0 @ 0x564b3b876840] Error selecting an encoder\n"
            + "Error opening output file -.\nError opening output files: Encoder not found\n";
        assertEquals("Unknown encoder 'h264_amf'", Ffmpeg.cause(amf, "?"));
        assertEquals("Conversion failed!", Ffmpeg.cause("Conversion failed!\n", "?"));
        assertEquals("?", Ffmpeg.cause("\n \n", "?"));
    }

    @Test
    void onlyEncodersThatReallyWorkAreChosen() {
        Path ff = ffmpeg();
        Assumptions.assumeTrue(ff != null, "no FFmpeg on this machine");
        assertNotNull(Ffmpeg.version(ff));
        assertTrue(Ffmpeg.builtIn(ff).contains("libx264"));
        assertNull(Ffmpeg.probe(ff, Ffmpeg.Encoder.X264, Ffmpeg.Quality.MEDIUM, 640, 360, 30));
        assertNull(Ffmpeg.probe(ff, Ffmpeg.Encoder.MPEG4, Ffmpeg.Quality.MEDIUM, 641, 361, 60));
        List<String> log = new java.util.ArrayList<>();
        Ffmpeg.Choice c = Ffmpeg.choose(ff, null, Ffmpeg.Quality.MEDIUM, 1280, 720, 60, log::add);
        assertNotNull(c.encoder());
        // a listed hardware encoder without its hardware is skipped with FFmpeg's reason (this build lists NVENC)
        if (Ffmpeg.builtIn(ff).contains("h264_nvenc") && c.encoder() != Ffmpeg.Encoder.NVENC) {
            assertTrue(c.skipped().get(0).startsWith("h264_nvenc: "), c.skipped().toString());
            assertNotNull(Ffmpeg.probe(ff, Ffmpeg.Encoder.NVENC, Ffmpeg.Quality.MEDIUM, 1280, 720, 60));
        }
        assertEquals(1, log.size());
    }
}

package dev.gamerewind.export;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class FfmpegAdviceTest {
    static final long GB = 1024L * 1024 * 1024;

    static FfmpegAdvice.Facts ok() {
        return new FfmpegAdvice.Facts(true, "C:/ffmpeg.exe", true, Ffmpeg.Encoder.X264, List.of(), null, List.of(), 1,
            null, 50 * GB, 100L * 1024 * 1024);
    }

    static List<FfmpegAdvice.Kind> kinds(FfmpegAdvice.Facts f) {
        return FfmpegAdvice.of(f).stream().map(FfmpegAdvice.Advice::kind).toList();
    }

    @Test
    void allWellMeansNoSecondPage() {
        assertTrue(FfmpegAdvice.of(ok()).isEmpty());
    }

    @Test
    void missingFfmpegBlocksAndTheZipIsNamed() {
        var f = new FfmpegAdvice.Facts(false, "", false, null, List.of(), null,
            List.of("ffmpeg-release-essentials.zip", "ffmpeg-7.1.1.tar.xz"), 0, null, 50 * GB, 0);
        var advice = FfmpegAdvice.of(f);
        assertEquals(List.of(FfmpegAdvice.Kind.NOT_FOUND, FfmpegAdvice.Kind.ZIP, FfmpegAdvice.Kind.SOURCE_CODE), kinds(f));
        assertTrue(FfmpegAdvice.blocks(advice));
        assertEquals("ffmpeg-release-essentials.zip", advice.get(1).detail());
    }

    @Test
    void brokenOrWithoutEncoderBlocks() {
        var broken = new FfmpegAdvice.Facts(true, "C:/x/ffmpeg.exe", false, null, List.of(), null, List.of(), 1, null, 50 * GB, 0);
        assertEquals(List.of(FfmpegAdvice.Kind.BROKEN), kinds(broken));
        var noEncoder = new FfmpegAdvice.Facts(true, "C:/x/ffmpeg.exe", true, null, List.of("libx264: Unknown encoder"),
            null, List.of(), 1, null, 50 * GB, 0);
        var a = FfmpegAdvice.of(noEncoder);
        assertEquals(FfmpegAdvice.Kind.NO_ENCODER, a.get(0).kind());
        assertEquals("libx264: Unknown encoder", a.get(0).detail());
        assertTrue(FfmpegAdvice.blocks(a));
    }

    @Test
    void graphicsCardAndSeveralCopiesOnlyWarn() {
        var hint = new GpuHint.Hint(GpuHint.Kind.NVIDIA_OLDER_FFMPEG, "NVIDIA GeForce GTX 1080", "13.1", "13.0", "…");
        var f = new FfmpegAdvice.Facts(true, "C:/ffmpeg.exe", true, Ffmpeg.Encoder.X264, List.of(), hint, List.of(), 2,
            null, 50 * GB, 0);
        assertEquals(List.of(FfmpegAdvice.Kind.SEVERAL, FfmpegAdvice.Kind.GPU), kinds(f));
        assertFalse(FfmpegAdvice.blocks(FfmpegAdvice.of(f)));
    }

    @Test
    void folderAndSpace() {
        var folder = new FfmpegAdvice.Facts(true, "C:/ffmpeg.exe", true, Ffmpeg.Encoder.X264, List.of(), null, List.of(), 1,
            "D:/exports", 50 * GB, 0);
        assertTrue(FfmpegAdvice.blocks(FfmpegAdvice.of(folder)));
        var little = new FfmpegAdvice.Facts(true, "C:/ffmpeg.exe", true, Ffmpeg.Encoder.X264, List.of(), null, List.of(), 1,
            null, 300L * 1024 * 1024, 0);
        var a = FfmpegAdvice.of(little);
        assertEquals(FfmpegAdvice.Kind.LOW_DISK, a.get(0).kind());
        assertEquals("300|?", a.get(0).detail());
        var tooBig = new FfmpegAdvice.Facts(true, "C:/ffmpeg.exe", true, Ffmpeg.Encoder.X264, List.of(), null, List.of(), 1,
            null, 2 * GB, 3 * GB);
        assertEquals("2048|3072", FfmpegAdvice.of(tooBig).get(0).detail());
    }

    @Test
    void sizeGuessIsGenerousAndKnowsNoLength() {
        // the client's export: 2560×1440, 60 fps, high, 7.3 s → 17.9 MB measured; the guess must not be smaller
        long guess = FfmpegAdvice.estimateBytes(7_300_000, 2560, 1440, 60, Ffmpeg.Quality.HIGH);
        assertTrue(guess > 17_900_000L, "guess " + guess);
        assertEquals(0, FfmpegAdvice.estimateBytes(Long.MAX_VALUE, 1920, 1080, 60, Ffmpeg.Quality.MEDIUM));
    }

    @Test
    void packedFilesAreFoundButNotTheProgram() throws Exception {
        Path dir = Files.createTempDirectory("grw-ffmpeg");
        Files.createDirectories(dir.resolve("a/b"));
        Files.writeString(dir.resolve("ffmpeg-release-essentials.zip"), "x");
        Files.writeString(dir.resolve("a/b/ffmpeg-7.1.1.tar.xz"), "x");
        Files.writeString(dir.resolve("a/b/ffmpeg.exe"), "x");
        assertEquals(List.of("ffmpeg-7.1.1.tar.xz", "ffmpeg-release-essentials.zip"), FfmpegAdvice.packedFiles(dir));
        assertTrue(FfmpegAdvice.packedFiles(dir.resolve("missing")).isEmpty());
    }
}

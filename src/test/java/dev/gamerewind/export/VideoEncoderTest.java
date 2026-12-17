package dev.gamerewind.export;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * M8: frames through a real FFmpeg into an MP4 – frame count, size (odd sizes cropped to even), the picture the right
 * way up (OpenGL reads rows bottom-up), cancelling, and FFmpeg's own error when it cannot encode.
 */
class VideoEncoderTest {
    /** One frame as OpenGL gives it: BGRA, first row = bottom of the picture. Bottom half red, top half blue. */
    static void fill(ByteBuffer b, int w, int h, int frame) {
        for (int y = 0; y < h; y++) {
            boolean bottom = y < h / 2;
            for (int x = 0; x < w; x++) {
                int shade = (x + frame) % 32;
                b.put((byte) (bottom ? shade : 255)).put((byte) 0).put((byte) (bottom ? 255 : shade)).put((byte) 255);
            }
        }
        b.flip();
    }

    static Path ffmpeg() {
        return Ffmpeg.find("", null);
    }

    static VideoEncoder encoder(Path ff, Path out, int w, int h, int fps) throws IOException {
        return VideoEncoder.start(Ffmpeg.command(ff, Ffmpeg.Encoder.X264, Ffmpeg.Quality.MEDIUM, w, h, fps, out), out, w, h, 3);
    }

    /** RGB of pixel (x, y) – y from the top – of the video's first frame. */
    static int[] pixel(Path ff, Path video, int w, int h, int x, int y) throws Exception {
        Process p = new ProcessBuilder(ff.toString(), "-hide_banner", "-loglevel", "error", "-i", video.toString(),
            "-frames:v", "1", "-f", "rawvideo", "-pix_fmt", "rgb24", "-").start();
        byte[] rgb = p.getInputStream().readAllBytes();
        assertTrue(p.waitFor(20, TimeUnit.SECONDS));
        assertEquals(w * h * 3, rgb.length);
        int i = (y * w + x) * 3;
        return new int[] {rgb[i] & 0xFF, rgb[i + 1] & 0xFF, rgb[i + 2] & 0xFF};
    }

    static String probe(String what, Path video) throws Exception {
        Process p = new ProcessBuilder("ffprobe", "-v", "error", "-select_streams", "v:0", "-count_frames",
            "-show_entries", "stream=" + what, "-of", "csv=p=0", video.toString()).redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes()).trim();
        p.waitFor(20, TimeUnit.SECONDS);
        return out;
    }

    @Test
    void framesBecomeAnUprightVideo() throws Exception {
        Path ff = ffmpeg();
        Assumptions.assumeTrue(ff != null, "no FFmpeg on this machine");
        Path out = Files.createTempDirectory("enc").resolve("v.mp4");
        int w = 321, h = 181; // odd, like many windows
        VideoEncoder e = encoder(ff, out, w, h, 30);
        for (int i = 0; i < 45; i++) {
            ByteBuffer b = e.takeBuffer();
            fill(b, w, h, i);
            e.submit(b);
        }
        VideoEncoder.Result r = e.finish(30_000);
        assertTrue(r.ok(), r.error());
        assertEquals(45, r.frames());
        assertTrue(r.fileBytes() > 1000);
        int[] top = pixel(ff, out, 320, 180, 160, 10);
        int[] bottom = pixel(ff, out, 320, 180, 160, 170);
        assertTrue(top[2] > 200 && top[0] < 60, "top is blue: " + java.util.Arrays.toString(top));
        assertTrue(bottom[0] > 200 && bottom[2] < 60, "bottom is red: " + java.util.Arrays.toString(bottom));
        try {
            assertEquals("320,180", probe("width,height", out));
            assertEquals("45", probe("nb_read_frames", out));
        } catch (IOException noFfprobe) {
            // ffprobe is optional
        }
    }

    @Test
    void cancellingDeletesTheFile() throws Exception {
        Path ff = ffmpeg();
        Assumptions.assumeTrue(ff != null, "no FFmpeg on this machine");
        Path out = Files.createTempDirectory("enc").resolve("cancel.mp4");
        VideoEncoder e = encoder(ff, out, 160, 90, 30);
        for (int i = 0; i < 10; i++) {
            ByteBuffer b = e.takeBuffer();
            fill(b, 160, 90, i);
            e.submit(b);
        }
        e.cancel();
        assertFalse(Files.exists(out));
        assertThrows(IOException.class, e::takeBuffer);
    }

    @Test
    void ffmpegsOwnErrorIsReported() throws Exception {
        Path ff = ffmpeg();
        Assumptions.assumeTrue(ff != null, "no FFmpeg on this machine");
        Path out = Files.createTempDirectory("enc").resolve("bad.mp4");
        List<String> cmd = Ffmpeg.command(ff, Ffmpeg.Encoder.X264, Ffmpeg.Quality.LOW, 160, 90, 30, out);
        cmd.set(cmd.indexOf("libx264"), "no_such_encoder");
        VideoEncoder e = VideoEncoder.start(cmd, out, 160, 90, 2);
        IOException thrown = null;
        try {
            for (int i = 0; i < 50; i++) {
                ByteBuffer b = e.takeBuffer();
                fill(b, 160, 90, i);
                e.submit(b);
            }
        } catch (IOException ex) {
            thrown = ex;
        }
        VideoEncoder.Result r = e.finish(10_000);
        assertFalse(r.ok());
        assertTrue(r.error().contains("no_such_encoder"), r.error());
        assertTrue(thrown == null || thrown.getMessage().contains("no_such_encoder"), String.valueOf(thrown));
        assertFalse(Files.exists(out));
    }
}

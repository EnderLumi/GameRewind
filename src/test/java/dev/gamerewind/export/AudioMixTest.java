package dev.gamerewind.export;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import javax.sound.sampled.AudioFormat;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** 0.8.1: the sound of a video – timing, fading with distance, left/right, pitch, decoding, into the MP4. */
class AudioMixTest {
    /** A click: 100 samples of 1.0 at 48 kHz, mono. */
    static AudioMix.Pcm click() {
        float[] a = new float[100];
        java.util.Arrays.fill(a, 1f);
        return new AudioMix.Pcm(new float[][] {a}, AudioMix.RATE);
    }

    /** Facing south (+Z), standing at the origin, eyes at y 0. */
    static final AudioMix.Ears EARS = new AudioMix.Ears(0, 0, 0, 0, 0f, 0f);

    static short[] read(Path wav) throws Exception {
        byte[] b = Files.readAllBytes(wav);
        assertEquals("RIFF", new String(b, 0, 4));
        ByteBuffer bb = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN);
        assertEquals(b.length - 8, bb.getInt(4));
        assertEquals(2, bb.getShort(22));
        assertEquals(AudioMix.RATE, bb.getInt(24));
        assertEquals(b.length - 44, bb.getInt(40));
        short[] s = new short[(b.length - 44) / 2];
        bb.position(44);
        bb.asShortBuffer().get(s);
        return s;
    }

    @Test
    void soundsComeAtTheirTimeAndFadeWithDistance() throws Exception {
        Path wav = Files.createTempFile("mix", ".wav");
        List<AudioMix.Played> played = List.of(
            new AudioMix.Played(500_000, "near", 1f, 1f, 0, 0, 1, 16),    // 1 block ahead, at 0.5 s
            new AudioMix.Played(1_000_000, "far", 1f, 1f, 0, 0, 12, 16),  // 12 blocks ahead: 25 % left
            new AudioMix.Played(1_500_000, "gone", 1f, 1f, 0, 0, 20, 16)); // beyond 16 blocks: silent
        AudioMix.Result r = AudioMix.write(played, List.of(EARS), 2_000_000, name -> click(), wav);
        assertEquals(96_000, r.samples());
        short[] s = read(wav);
        assertEquals(96_000 * 2, s.length);
        assertEquals(0, s[2 * 23_999]);              // nothing before 0.5 s
        float near = s[2 * 24_000 + 10] / 32767f;     // left channel, 0.5 s
        float far = s[2 * 48_000 + 10] / 32767f;
        assertEquals(Math.sqrt(0.5) * (1 - 1 / 16.0), near, 0.002);
        assertEquals(Math.sqrt(0.5) * (1 - 12 / 16.0), far, 0.002);
        for (int i = 2 * 72_000; i < 2 * 72_200; i++) assertEquals(0, s[i]); // the one beyond the range
    }

    @Test
    void aSoundOnTheRightIsLouderOnTheRight() {
        // facing south (+Z): east (+X) is on the LEFT, west (−X) on the right
        float[] west = AudioMix.gains(new AudioMix.Played(0, "x", 1f, 1f, -4, 0, 0, 16), EARS, 1);
        float[] east = AudioMix.gains(new AudioMix.Played(0, "x", 1f, 1f, 4, 0, 0, 16), EARS, 1);
        assertTrue(west[1] > 0.7f && west[0] < 0.01f, java.util.Arrays.toString(west));
        assertTrue(east[0] > 0.7f && east[1] < 0.01f, java.util.Arrays.toString(east));
        // turned around (yaw 180, facing north): the sides swap
        AudioMix.Ears north = new AudioMix.Ears(0, 0, 0, 0, 180f, 0f);
        assertTrue(AudioMix.gains(new AudioMix.Played(0, "x", 1f, 1f, 4, 0, 0, 16), north, 1)[1] > 0.7f);
        // stereo files are not placed, only faded
        float[] stereo = AudioMix.gains(new AudioMix.Played(0, "x", 0.5f, 1f, 4, 0, 0, 16), EARS, 2);
        assertEquals(stereo[0], stereo[1]);
        assertEquals(0.5f * 0.75f, stereo[0], 1e-6);
    }

    @Test
    void pitchChangesTheLength() throws Exception {
        Path wav = Files.createTempFile("pitch", ".wav");
        float[] tone = new float[4800]; // 0.1 s at 48 kHz
        java.util.Arrays.fill(tone, 0.5f);
        AudioMix.Pcm pcm = new AudioMix.Pcm(new float[][] {tone}, AudioMix.RATE);
        AudioMix.write(List.of(new AudioMix.Played(0, "t", 1f, 2f, 0, 0, 0, 0)), List.of(EARS), 500_000, n -> pcm, wav);
        short[] s = read(wav);
        assertTrue(s[2 * 2300] != 0);  // pitch 2: half as long
        assertEquals(0, s[2 * 2420]);
    }

    @Test
    void missingFilesAreSkipped() throws Exception {
        Path wav = Files.createTempFile("missing", ".wav");
        AudioMix.Result r = AudioMix.write(List.of(new AudioMix.Played(0, "nope", 1f, 1f, 0, 0, 0, 16)), List.of(EARS),
            100_000, n -> null, wav);
        assertEquals(0, r.sounds());
        assertEquals(1, r.missing());
    }

    @Test
    void sixteenBitSamplesBothByteOrders() {
        AudioFormat little = new AudioFormat(44_100, 16, 1, true, false);
        AudioFormat big = new AudioFormat(22_050, 16, 2, true, true);
        assertEquals(-1f, OggDecoder.toPcm(new byte[] {0x00, (byte) 0x80}, little).channels()[0][0], 1e-6);
        AudioMix.Pcm p = OggDecoder.toPcm(new byte[] {0x40, 0x00, (byte) 0xC0, 0x00}, big);
        assertEquals(2, p.channels().length);
        assertEquals(0.5f, p.channels()[0][0], 1e-6);
        assertEquals(-0.5f, p.channels()[1][0], 1e-6);
        assertEquals(22_050, p.rate());
    }

    @Test
    void minecraftsDecoderReadsOggAndTheSoundGoesIntoTheVideo() throws Exception {
        Path ff = Ffmpeg.find("", null);
        Assumptions.assumeTrue(ff != null, "no FFmpeg on this machine");
        Path dir = Files.createTempDirectory("ogg");
        Path ogg = dir.resolve("tone.ogg");
        Process p = new ProcessBuilder(ff.toString(), "-hide_banner", "-loglevel", "error", "-f", "lavfi", "-i",
            "sine=frequency=440:sample_rate=44100:duration=0.5", "-ac", "1", "-c:a", "libvorbis", ogg.toString()).start();
        assertTrue(p.waitFor(30, TimeUnit.SECONDS));
        Assumptions.assumeTrue(p.exitValue() == 0 && Files.size(ogg) > 0, "this FFmpeg cannot write Ogg Vorbis");
        AudioMix.Pcm pcm = OggDecoder.decode("minecraft:sounds/test.ogg", () -> Files.newInputStream(ogg));
        assertNotNull(pcm);
        assertEquals(44_100, pcm.rate());
        assertEquals(1, pcm.channels().length);
        assertTrue(Math.abs(pcm.length() - 22_050) < 2_000, "samples " + pcm.length());
        float max = 0;
        for (float v : pcm.channels()[0]) max = Math.max(max, Math.abs(v));
        assertTrue(max > 0.1f && max <= 1f, "peak " + max);

        // a short video, then its sound track with the tone at 0.2 s, put together
        Path video = dir.resolve("v.part.mp4");
        VideoEncoder e = VideoEncoder.start(Ffmpeg.command(ff, Ffmpeg.Encoder.X264, Ffmpeg.Quality.LOW, 160, 90, 30, video), video, 160, 90, 2);
        for (int i = 0; i < 30; i++) {
            ByteBuffer b = e.takeBuffer();
            VideoEncoderTest.fill(b, 160, 90, i);
            e.submit(b);
        }
        assertTrue(e.finish(30_000).ok());
        Path wav = dir.resolve("a.wav");
        AudioMix.Result r = AudioMix.write(List.of(new AudioMix.Played(200_000, "tone", 0.8f, 1f, 0, 0, 2, 16)),
            List.of(EARS), 1_000_000, n -> pcm, wav);
        assertEquals(1, r.sounds());
        Path out = dir.resolve("v.mp4");
        assertNull(Ffmpeg.muxAudio(ff, video, wav, out));
        Process probe = new ProcessBuilder("ffprobe", "-v", "error", "-show_entries", "stream=codec_type,codec_name",
            "-of", "csv=p=0", out.toString()).redirectErrorStream(true).start();
        String streams = new String(probe.getInputStream().readAllBytes()).trim();
        probe.waitFor(20, TimeUnit.SECONDS);
        assertTrue(streams.contains("h264,video") && streams.contains("aac,audio"), streams);
    }
}

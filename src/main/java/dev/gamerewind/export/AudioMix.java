package dev.gamerewind.export;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * The sound track of a video export (0.8.1): every sound Minecraft played while the video was drawn, mixed like the
 * game's sound system plays it – what you hear in the replay, from the camera's position (in a player view: their
 * ears). Minecraft-independent.
 *
 * <p>Rules taken from the game (measured in its classes): a sound fades linearly to silence at
 * {@code 16 × max(1, volume)} blocks (paulscode's {@code ATTENUATION_LINEAR}: gain {@code 1 − distance / range});
 * sounds without fading keep their gain; the volume already contains the instance, the sound file's volume, the
 * category slider and the master slider; pitch changes speed and length (OpenAL {@code AL_PITCH}). One-channel
 * sounds are placed left/right by their direction to the listener (equal-power panning, the listener's "right" is
 * look × up as Minecraft sets it); two-channel files (records, music) play as they are. Output: 48 kHz, 16 bit,
 * stereo WAV, mixed in blocks so a long video needs little memory.
 */
public final class AudioMix {
    private AudioMix() {}

    public static final int RATE = 48_000;
    private static final int BLOCK = 1024;

    /** Where the ears were in a frame: position and yaw/pitch of the camera, as the game gives them to OpenAL. */
    public record Ears(long timeUs, double x, double y, double z, float yaw, float pitch) {}

    /**
     * One sound the game played: video time, the sound file, gain (all volume sliders included), pitch, position,
     * fading range in blocks (0 = no fading).
     */
    public record Played(long timeUs, String sound, float gain, float pitch, double x, double y, double z, float range) {}

    /** A decoded sound file: one array per channel, samples −1…1. */
    public record Pcm(float[][] channels, int rate) {
        public int length() {
            return channels[0].length;
        }
    }

    public interface Decoder {
        /** Null if the file cannot be read (it is skipped). */
        Pcm decode(String sound) throws IOException;
    }

    public record Result(int sounds, int missing, float peak, long samples) {}

    /** Writes the mix of {@code played} (any order) for a video of {@code lengthUs} to {@code wav}. */
    public static Result write(List<Played> played, List<Ears> ears, long lengthUs, Decoder decoder, Path wav) throws IOException {
        List<Played> order = new ArrayList<>(played);
        order.sort(Comparator.comparingLong(Played::timeUs));
        List<Ears> listeners = new ArrayList<>(ears);
        listeners.sort(Comparator.comparingLong(Ears::timeUs));
        long total = Math.max(0, lengthUs * RATE / 1_000_000L);
        Map<String, Pcm> cache = new HashMap<>();
        List<Voice> active = new ArrayList<>();
        int next = 0, used = 0, missing = 0;
        float peak = 0;
        float[] left = new float[BLOCK], right = new float[BLOCK];
        ByteBuffer out = ByteBuffer.allocate(BLOCK * 4).order(ByteOrder.LITTLE_ENDIAN);
        try (FileChannel ch = FileChannel.open(wav, StandardOpenOption.CREATE, StandardOpenOption.WRITE,
            StandardOpenOption.TRUNCATE_EXISTING)) {
            ch.write(header(0));
            for (long start = 0; start < total; start += BLOCK) {
                int n = (int) Math.min(BLOCK, total - start);
                long end = start + n;
                while (next < order.size() && sampleOf(order.get(next).timeUs()) < end) {
                    Played p = order.get(next++);
                    Pcm pcm;
                    if (cache.containsKey(p.sound())) {
                        pcm = cache.get(p.sound());
                    } else {
                        try {
                            pcm = decoder.decode(p.sound());
                        } catch (IOException | RuntimeException e) {
                            pcm = null;
                        }
                        cache.put(p.sound(), pcm);
                    }
                    if (pcm == null || pcm.length() == 0 || p.pitch() <= 0 || p.gain() <= 0) {
                        missing += pcm == null ? 1 : 0;
                        continue;
                    }
                    active.add(new Voice(p, pcm, Math.max(0, sampleOf(p.timeUs()))));
                    used++;
                }
                java.util.Arrays.fill(left, 0, n, 0f);
                java.util.Arrays.fill(right, 0, n, 0f);
                Ears e = earsAt(listeners, (start + n / 2) * 1_000_000L / RATE);
                for (Iterator<Voice> it = active.iterator(); it.hasNext(); ) {
                    if (it.next().mix(e, start, n, left, right)) it.remove();
                }
                out.clear();
                for (int i = 0; i < n; i++) {
                    peak = Math.max(peak, Math.max(Math.abs(left[i]), Math.abs(right[i])));
                    out.putShort(pcm16(left[i])).putShort(pcm16(right[i]));
                }
                out.flip();
                while (out.hasRemaining()) ch.write(out);
            }
            ch.write(header(total * 4), 0);
        }
        return new Result(used, missing, peak, total);
    }

    private static long sampleOf(long timeUs) {
        return Math.floorDiv(timeUs * RATE, 1_000_000L);
    }

    /** The listener of the last frame at or before {@code timeUs} (the first one before that). */
    static Ears earsAt(List<Ears> ears, long timeUs) {
        if (ears.isEmpty()) return null;
        int lo = 0, hi = ears.size() - 1, found = 0;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (ears.get(mid).timeUs() <= timeUs) {
                found = mid;
                lo = mid + 1;
            } else {
                hi = mid - 1;
            }
        }
        return ears.get(found);
    }

    /** A sound being mixed. */
    private static final class Voice {
        final Played played;
        final Pcm pcm;
        final long startSample;
        final double step; // source samples per output sample

        Voice(Played played, Pcm pcm, long startSample) {
            this.played = played;
            this.pcm = pcm;
            this.startSample = startSample;
            this.step = played.pitch() * pcm.rate() / (double) RATE;
        }

        /** Adds this block; true when the sound is over. */
        boolean mix(Ears ears, long blockStart, int n, float[] left, float[] right) {
            float[] g = gains(played, ears, pcm.channels().length);
            int len = pcm.length();
            float[] a = pcm.channels()[0];
            float[] b = pcm.channels().length > 1 ? pcm.channels()[1] : a;
            for (int i = (int) Math.max(0, startSample - blockStart); i < n; i++) {
                double pos = (blockStart + i - startSample) * step;
                int i0 = (int) pos;
                if (i0 >= len - 1) return true;
                float frac = (float) (pos - i0);
                float sa = a[i0] + (a[i0 + 1] - a[i0]) * frac;
                float sb = b == a ? sa : b[i0] + (b[i0 + 1] - b[i0]) * frac;
                left[i] += sa * g[0];
                right[i] += sb * g[1];
            }
            return (blockStart + n - startSample) * step >= len - 1;
        }
    }

    /** Left/right gain of a sound for the listener now. */
    static float[] gains(Played p, Ears e, int channels) {
        double dx = 0, dy = 0, dz = 0, distance = 0;
        if (e != null) {
            dx = p.x() - e.x();
            dy = p.y() - e.y();
            dz = p.z() - e.z();
            distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
        }
        double fade = 1;
        if (p.range() > 0) fade = distance <= 0 ? 1 : distance >= p.range() ? 0 : 1 - distance / p.range();
        double g = p.gain() * fade;
        if (channels > 1 || e == null || distance < 1e-3) {
            double c = channels > 1 ? g : g * Math.sqrt(0.5);
            return new float[] {(float) c, (float) c};
        }
        // listener axes exactly as Minecraft hands them to OpenAL (SoundEngine.update)
        double rad = Math.PI / 180;
        double f2 = Math.cos((e.yaw() + 90) * rad), f3 = Math.sin((e.yaw() + 90) * rad);
        double f4 = Math.cos(-e.pitch() * rad), f5 = Math.sin(-e.pitch() * rad);
        double f6 = Math.cos((-e.pitch() + 90) * rad), f7 = Math.sin((-e.pitch() + 90) * rad);
        double lx = f2 * f4, ly = f5, lz = f3 * f4;   // look
        double ux = f2 * f6, uy = f7, uz = f3 * f6;   // up
        double rx = ly * uz - lz * uy, ry = lz * ux - lx * uz, rz = lx * uy - ly * ux; // right = look × up
        double lateral = (dx * rx + dy * ry + dz * rz) / distance;
        lateral = Math.max(-1, Math.min(1, lateral));
        double angle = (lateral + 1) * Math.PI / 4; // equal power: centre = 0.707 each
        return new float[] {(float) (g * Math.cos(angle)), (float) (g * Math.sin(angle))};
    }

    private static short pcm16(float v) {
        // soft above 0.9 instead of hard clipping when many sounds come together
        float a = Math.abs(v);
        if (a > 0.9f) a = 0.9f + 0.1f * (float) Math.tanh((a - 0.9f) / 0.1f);
        return (short) Math.round(Math.copySign(a, v) * 32767f);
    }

    private static ByteBuffer header(long dataBytes) {
        ByteBuffer h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
        int data = (int) Math.min(Integer.MAX_VALUE - 36, dataBytes);
        h.put("RIFF".getBytes()).putInt(36 + data).put("WAVE".getBytes());
        h.put("fmt ".getBytes()).putInt(16).putShort((short) 1).putShort((short) 2).putInt(RATE).putInt(RATE * 4)
            .putShort((short) 4).putShort((short) 16);
        h.put("data".getBytes()).putInt(data);
        h.flip();
        return h;
    }
}

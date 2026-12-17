package dev.gamerewind.export;

import paulscode.sound.SoundBuffer;
import paulscode.sound.codecs.CodecJOrbis;

import javax.sound.sampled.AudioFormat;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLStreamHandler;

/**
 * Decodes a sound file (Ogg Vorbis, like all of Minecraft's sounds) with the same decoder the game uses (paulscode's
 * {@code CodecJOrbis}, part of Minecraft). The file comes from a stream – in the game from the resource manager, so
 * resource packs count. Minecraft-independent.
 */
public final class OggDecoder {
    private OggDecoder() {}

    public interface Source {
        InputStream open() throws IOException;
    }

    /** The decoded sound, or null if it is no readable Ogg Vorbis file. */
    public static AudioMix.Pcm decode(String name, Source source) throws IOException {
        URL url = URL.of(URI.create("gamerewind-sound:" + name.replaceAll("[^A-Za-z0-9._/:-]", "_")), new URLStreamHandler() {
            @Override
            protected URLConnection openConnection(URL u) {
                return new URLConnection(u) {
                    @Override
                    public void connect() {
                    }

                    @Override
                    public InputStream getInputStream() throws IOException {
                        return source.open();
                    }
                };
            }
        });
        CodecJOrbis codec = new CodecJOrbis();
        try {
            if (!codec.initialize(url)) return null;
            SoundBuffer buffer = codec.readAll();
            if (buffer == null || buffer.audioData == null || buffer.audioFormat == null) return null;
            return toPcm(buffer.audioData, buffer.audioFormat);
        } finally {
            codec.cleanup();
        }
    }

    /** 8 or 16 bit PCM bytes → one float array per channel. */
    static AudioMix.Pcm toPcm(byte[] data, AudioFormat f) {
        int channels = Math.max(1, f.getChannels());
        int bytes = Math.max(1, f.getSampleSizeInBits() / 8);
        int frames = data.length / (bytes * channels);
        float[][] out = new float[channels][frames];
        boolean big = f.isBigEndian();
        boolean signed = f.getEncoding() != AudioFormat.Encoding.PCM_UNSIGNED;
        for (int i = 0, at = 0; i < frames; i++) {
            for (int c = 0; c < channels; c++, at += bytes) {
                if (bytes == 2) {
                    int lo = data[at + (big ? 1 : 0)] & 0xFF, hi = data[at + (big ? 0 : 1)];
                    out[c][i] = (short) ((hi << 8) | lo) / 32768f;
                } else {
                    int v = signed ? data[at] : (data[at] & 0xFF) - 128;
                    out[c][i] = v / 128f;
                }
            }
        }
        return new AudioMix.Pcm(out, Math.round(f.getSampleRate()));
    }
}

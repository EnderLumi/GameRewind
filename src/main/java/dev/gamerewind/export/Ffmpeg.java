package dev.gamerewind.export;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * FFmpeg for the video export (spec 11): where it is, which H.264 encoder really works on this PC, and the command
 * line. Minecraft-independent.
 *
 * <p>Measured: {@code ffmpeg -encoders} lists every encoder FFmpeg was built with, not the ones this PC can run –
 * on a machine without an NVIDIA card it still lists {@code h264_nvenc}, which then fails with "Cannot load
 * libcuda". So an encoder counts only after a short test encode with the real arguments ({@link #probe}).
 */
public final class Ffmpeg {
    private Ffmpeg() {}

    /** Encoders in the order of spec 11 (hardware first), then software fallbacks every FFmpeg build has one of. */
    public enum Encoder {
        NVENC("h264_nvenc", true, "NVIDIA"),
        AMF("h264_amf", true, "AMD"),
        QSV("h264_qsv", true, "Intel"),
        VIDEOTOOLBOX("h264_videotoolbox", true, "Apple"),
        X264("libx264", false, "x264"),
        OPENH264("libopenh264", false, "OpenH264"),
        MPEG4("mpeg4", false, "MPEG-4");

        public final String ffmpegName;
        public final boolean hardware;
        public final String label;

        Encoder(String ffmpegName, boolean hardware, String label) {
            this.ffmpegName = ffmpegName;
            this.hardware = hardware;
            this.label = label;
        }
    }

    public enum Quality { LOW, MEDIUM, HIGH }

    public static boolean windows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }

    private static boolean mac() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("mac");
    }

    public static String exeName() {
        return windows() ? "ffmpeg.exe" : "ffmpeg";
    }

    // ------------------------------------------------------------------ finding it

    /**
     * Finds FFmpeg: the setting (the program itself or a folder with it), {@code gamerewind/ffmpeg} (also its
     * {@code bin} folder, as in the usual Windows zip), every folder of PATH, then common install places (winget,
     * Chocolatey, Scoop, C:\ffmpeg). Null if there is none.
     */
    public static Path find(String configured, Path gamerewindDir) {
        for (Path p : candidates(configured, gamerewindDir, System.getenv("PATH"), System.getenv())) {
            if (Files.isRegularFile(p) && (windows() || Files.isExecutable(p))) return p;
        }
        return null;
    }

    /** How many FFmpeg programs lie in GameRewind's own FFmpeg folder (0.9.3: several = maybe the wrong one is used). */
    public static int ownCopies(Path gamerewindDir) {
        if (gamerewindDir == null) return 0;
        Path own = gamerewindDir.resolve("ffmpeg");
        if (!Files.isDirectory(own)) return 0;
        String exe = exeName();
        try (var files = Files.walk(own, 4)) {
            return (int) files.filter(f -> f.getFileName().toString().equalsIgnoreCase(exe) && Files.isRegularFile(f)).count();
        } catch (IOException | RuntimeException e) {
            return 0;
        }
    }

    static List<Path> candidates(String configured, Path gamerewindDir, String pathEnv, Map<String, String> env) {
        String exe = exeName();
        Set<Path> out = new LinkedHashSet<>();
        if (configured != null && !configured.isBlank()) {
            try {
                Path c = Path.of(configured.trim().replace("\"", ""));
                if (Files.isDirectory(c)) {
                    out.add(c.resolve(exe));
                    out.add(c.resolve("bin").resolve(exe));
                } else {
                    out.add(c);
                }
            } catch (RuntimeException ignored) {
                // not a path
            }
        }
        if (gamerewindDir != null) {
            Path own = gamerewindDir.resolve("ffmpeg");
            out.add(own.resolve(exe));
            out.add(own.resolve("bin").resolve(exe));
            // an unpacked zip keeps its own folder names: gamerewind/ffmpeg/ffmpeg-9.1-essentials_build/bin/ffmpeg.exe,
            // with Windows' "Extract all" one level deeper (…/ffmpeg-release-essentials/ffmpeg-9.1-essentials_build/bin)
            try (var files = Files.walk(own, 4)) {
                files.filter(f -> f.getFileName().toString().equalsIgnoreCase(exe) && Files.isRegularFile(f)).sorted()
                    .forEach(out::add);
            } catch (IOException | RuntimeException ignored) {
                // no such folder
            }
        }
        if (pathEnv != null) {
            for (String dir : pathEnv.split(java.io.File.pathSeparator)) {
                if (dir.isBlank()) continue;
                try {
                    out.add(Path.of(dir.trim().replace("\"", "")).resolve(exe));
                } catch (RuntimeException ignored) {
                    // a broken PATH entry
                }
            }
        }
        if (windows()) {
            String local = env.get("LOCALAPPDATA");
            if (local != null) out.add(Path.of(local, "Microsoft", "WinGet", "Links", exe));
            String home = env.get("USERPROFILE");
            if (home != null) out.add(Path.of(home, "scoop", "shims", exe));
            String data = env.getOrDefault("ProgramData", "C:\\ProgramData");
            out.add(Path.of(data, "chocolatey", "bin", exe));
            out.add(Path.of("C:\\ffmpeg\\bin", exe));
            String pf = env.get("ProgramFiles");
            if (pf != null) out.add(Path.of(pf, "ffmpeg", "bin", exe));
        } else {
            out.add(Path.of("/usr/bin", exe));
            out.add(Path.of("/usr/local/bin", exe));
            out.add(Path.of("/opt/homebrew/bin", exe));
        }
        return new ArrayList<>(out);
    }

    /** First line of {@code ffmpeg -version} ("ffmpeg version 7.1 …"), or null if it does not run. */
    public static String version(Path ffmpeg) {
        Run r = run(List.of(ffmpeg.toString(), "-hide_banner", "-version"), 10_000);
        if (r == null || r.exit != 0) return null;
        String first = r.output.lines().findFirst().orElse("").trim();
        return first.isEmpty() ? null : first;
    }

    // ------------------------------------------------------------------ the command

    /** Pixel format the encoder takes (QSV wants NV12; ffmpeg converts from BGRA). */
    private static String pixFmt(Encoder e) {
        return e == Encoder.QSV ? "nv12" : "yuv420p";
    }

    /** Encoder arguments for a quality: constant quality where the encoder has it, else a bitrate. */
    static List<String> encoderArgs(Encoder e, Quality q, int width, int height, int fps) {
        int i = q.ordinal(); // 0 low, 1 medium, 2 high
        List<String> a = new ArrayList<>(List.of("-c:v", e.ffmpegName));
        switch (e) {
            case X264 -> a.addAll(List.of("-preset", "veryfast", "-crf", String.valueOf(new int[] {28, 23, 18}[i])));
            case NVENC -> a.addAll(List.of("-preset", "p4", "-rc", "vbr", "-cq", String.valueOf(new int[] {30, 25, 20}[i]),
                "-b:v", "0"));
            case AMF -> a.addAll(List.of("-quality", "balanced", "-rc", "cqp",
                "-qp_i", String.valueOf(new int[] {30, 25, 20}[i]), "-qp_p", String.valueOf(new int[] {32, 27, 22}[i])));
            case QSV -> a.addAll(List.of("-preset", "medium", "-global_quality", String.valueOf(new int[] {30, 25, 20}[i])));
            case MPEG4 -> a.addAll(List.of("-q:v", String.valueOf(new int[] {8, 5, 3}[i])));
            case VIDEOTOOLBOX, OPENH264 -> a.addAll(List.of("-b:v", bitrate(q, width, height, fps)));
        }
        a.addAll(List.of("-g", String.valueOf(Math.max(1, fps * 2)), "-pix_fmt", pixFmt(e)));
        return a;
    }

    /** For encoders without constant quality: about 0.05 / 0.1 / 0.15 bits per pixel and frame. */
    static String bitrate(Quality q, int width, int height, int fps) {
        double bpp = new double[] {0.05, 0.1, 0.15}[q.ordinal()];
        long kbit = Math.max(500, Math.round(width * (double) height * fps * bpp / 1000));
        return kbit + "k";
    }

    /**
     * Raw frames from stdin (BGRA, rows bottom-up as OpenGL reads them, {@code width × height}) → MP4 at
     * {@code output}. H.264 needs even sizes: an odd window size loses its last column/row.
     */
    public static List<String> command(Path ffmpeg, Encoder e, Quality q, int width, int height, int fps, Path output) {
        List<String> c = new ArrayList<>(List.of(ffmpeg.toString(), "-hide_banner", "-loglevel", "error", "-y",
            "-f", "rawvideo", "-pix_fmt", "bgra", "-s", width + "x" + height, "-framerate", String.valueOf(fps),
            "-i", "-", "-an"));
        c.addAll(List.of("-vf", filter(width, height)));
        c.addAll(encoderArgs(e, q, width & ~1, height & ~1, fps));
        c.addAll(List.of("-movflags", "+faststart", output.toString()));
        return c;
    }

    static String filter(int width, int height) {
        String f = "vflip";
        if ((width & 1) != 0 || (height & 1) != 0) f += ",crop=" + (width & ~1) + ":" + (height & ~1) + ":0:0";
        return f;
    }

    /**
     * Puts the sound track into the finished video (0.8.1): the picture is copied as it is, the sound (WAV) becomes
     * AAC, 192 kbit/s. Null if it worked, otherwise FFmpeg's error.
     */
    public static String muxAudio(Path ffmpeg, Path video, Path wav, Path output) {
        Run r = run(List.of(ffmpeg.toString(), "-hide_banner", "-loglevel", "error", "-y", "-i", video.toString(),
            "-i", wav.toString(), "-map", "0:v:0", "-map", "1:a:0", "-c:v", "copy", "-c:a", "aac", "-b:a", "192k",
            "-shortest", "-movflags", "+faststart", output.toString()), 600_000);
        if (r == null) return "FFmpeg did not finish";
        if (r.exit != 0) return cause(r.output, "exit code " + r.exit);
        return null;
    }

    // ------------------------------------------------------------------ which encoder works

    /** Encoders FFmpeg was built with ({@code ffmpeg -encoders}); empty if that fails. */
    public static Set<String> builtIn(Path ffmpeg) {
        Set<String> out = new LinkedHashSet<>();
        Run r = run(List.of(ffmpeg.toString(), "-hide_banner", "-encoders"), 15_000);
        if (r == null || r.exit != 0) return out;
        for (String line : r.output.split("\\R")) {
            String[] parts = line.trim().split("\\s+");
            if (parts.length >= 2 && parts[0].length() == 6 && parts[0].charAt(0) == 'V') out.add(parts[1]);
        }
        return out;
    }

    private static final Map<String, String> PROBES = new ConcurrentHashMap<>();

    /**
     * A test encode of a few black frames with exactly the arguments of the real export: null = this encoder works
     * here, otherwise FFmpeg's error. Results are kept for the session.
     */
    public static String probe(Path ffmpeg, Encoder e, Quality q, int width, int height, int fps) {
        int w = Math.max(2, width & ~1), h = Math.max(2, height & ~1);
        String key = ffmpeg + "|" + e + "|" + q + "|" + w + "x" + h + "@" + fps;
        String cached = PROBES.get(key);
        if (cached != null) return cached.isEmpty() ? null : cached;
        List<String> c = new ArrayList<>(List.of(ffmpeg.toString(), "-hide_banner", "-loglevel", "error",
            "-f", "lavfi", "-i", "color=c=black:s=" + w + "x" + h + ":r=" + fps, "-frames:v", "5", "-an"));
        c.addAll(encoderArgs(e, q, w, h, fps));
        c.addAll(List.of("-f", "null", "-"));
        Run r = run(c, 30_000);
        String result;
        if (r == null) result = "did not run";
        else if (r.exit == 0) result = "";
        else result = cause(r.output, "exit code " + r.exit);
        PROBES.put(key, result);
        return result.isEmpty() ? null : result;
    }

    /** The encoder to use and why the ones before it were skipped. */
    public record Choice(Encoder encoder, List<String> skipped) {}

    /**
     * First working encoder: the preferred one (setting; null = automatic), otherwise hardware encoders in the order
     * of spec 11, then libx264, OpenH264 and MPEG-4. Null encoder if none works. Takes up to a few seconds.
     */
    public static Choice choose(Path ffmpeg, Encoder preferred, Quality q, int width, int height, int fps,
                                Consumer<String> log) {
        Set<String> built = builtIn(ffmpeg);
        List<Encoder> order = new ArrayList<>();
        if (preferred != null) order.add(preferred);
        for (Encoder e : Encoder.values()) {
            if (order.contains(e)) continue;
            if (e == Encoder.VIDEOTOOLBOX && !mac()) continue;
            if ((e == Encoder.NVENC || e == Encoder.AMF || e == Encoder.QSV) && mac()) continue;
            order.add(e);
        }
        List<String> skipped = new ArrayList<>();
        for (Encoder e : order) {
            if (!built.isEmpty() && !built.contains(e.ffmpegName)) {
                skipped.add(e.ffmpegName + ": not in this FFmpeg");
                continue;
            }
            String error = probe(ffmpeg, e, q, width, height, fps);
            if (error == null) {
                if (log != null) log.accept("Video encoder: " + e.ffmpegName + (skipped.isEmpty() ? "" : " (skipped: " + String.join("; ", skipped) + ")"));
                return new Choice(e, skipped);
            }
            skipped.add(e.ffmpegName + ": " + error);
        }
        if (log != null) log.accept("No working video encoder: " + String.join("; ", skipped));
        return new Choice(null, skipped);
    }

    // ------------------------------------------------------------------ running

    private record Run(int exit, String output) {}

    /** Runs a command, stdout and stderr together; null if it could not start or did not end in time. */
    private static Run run(List<String> command, long timeoutMs) {
        Process p;
        try {
            p = new ProcessBuilder(command).redirectErrorStream(true).redirectInput(ProcessBuilder.Redirect.PIPE).start();
            p.getOutputStream().close();
        } catch (IOException | RuntimeException e) {
            return null;
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Thread reader = new Thread(() -> {
            try (InputStream in = p.getInputStream()) {
                in.transferTo(out);
            } catch (IOException ignored) {
                // process ended
            }
        }, "GameRewind-ffmpeg-probe");
        reader.setDaemon(true);
        reader.start();
        try {
            if (!p.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) {
                p.destroyForcibly();
                return null;
            }
            reader.join(2000);
        } catch (InterruptedException e) {
            p.destroyForcibly();
            Thread.currentThread().interrupt();
            return null;
        }
        return new Run(p.exitValue(), out.toString(StandardCharsets.UTF_8));
    }

    /** FFmpeg's general follow-up lines; the line before them names the cause. */
    private static final java.util.regex.Pattern GENERIC = java.util.regex.Pattern.compile(
        "^(Error while opening encoder|Error while filtering|Nothing was written|Error selecting an encoder"
            + "|Error opening output file|Error opening output files|Conversion failed|Error sending frames"
            + "|Could not open encoder|Error initializing output stream|Task finished with error).*");

    /**
     * The most telling line of FFmpeg's error output: the first one that is not one of its general follow-up lines
     * (measured: "Cannot load libcuda.so.1", then "Error while opening encoder …", "Error while filtering …",
     * "Nothing was written …"). Without such a line the first line.
     */
    static String cause(String text, String fallback) {
        String first = null;
        for (String line : text.split("\\R")) {
            String t = line.trim().replaceAll("^\\[[^]]*@ 0x[0-9a-f]+] ", "");
            if (t.isEmpty()) continue;
            if (first == null) first = t;
            if (!GENERIC.matcher(t).matches()) return shorten(t);
        }
        return first == null ? fallback : shorten(first);
    }

    private static String shorten(String s) {
        return s.length() > 200 ? s.substring(0, 200) + "…" : s;
    }
}

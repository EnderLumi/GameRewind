package dev.gamerewind.export;

import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Why the video export runs on the processor although the PC has a graphics card with a video encoder, and what
 * helps (0.9.1, client: "eine Anzeige …, dass der Export so langsam ist, weil deine Grafikkarte nicht genutzt wird,
 * mach dies und das" – shown during the export, not in the dialog). Decided from the graphics card OpenGL reports
 * (vendor, renderer) and FFmpeg's own error of the failed test encode ({@link Ffmpeg#choose}).
 *
 * <p>The client's case (log 10 Dec): GTX 1080, driver 582.28, FFmpeg git build of 7 Dec – "Driver does not support
 * the required nvenc API version. Required: 13.1 Found: 13.0". NVIDIA's drivers from branch 590 on no longer
 * support the GTX 9xx/10xx cards, so for them a newer driver is no way out: an FFmpeg built for the older interface
 * is (e.g. FFmpeg 7.1.1). The mod tests the encoders at every export, so trying it is safe. Minecraft-independent,
 * tested.
 */
public final class GpuHint {
    private GpuHint() {}

    public enum Kind {
        /** NVIDIA, driver older than this FFmpeg needs, card still gets new drivers: update the driver. */
        NVIDIA_UPDATE_DRIVER,
        /** NVIDIA GTX 7xx/9xx/10xx (no drivers after branch 580): use an older FFmpeg. */
        NVIDIA_OLDER_FFMPEG,
        /** This FFmpeg was built without the encoder of this card: use a build with it (gyan.dev essentials). */
        NOT_IN_FFMPEG,
        /** AMD: the driver's encoder library is missing or old: update the AMD driver. */
        AMD_DRIVER,
        /** Intel: update the Intel graphics driver. */
        INTEL_DRIVER,
        /** Any other error of the card's encoder: FFmpeg's message. */
        OTHER
    }

    /**
     * {@code card}: what to call the card (the renderer without OpenGL's suffixes); {@code required}/{@code found}:
     * NVENC interface versions from FFmpeg's message, if it said; {@code error}: FFmpeg's message (short).
     */
    public record Hint(Kind kind, String card, String required, String found, String error) {}

    private static final Pattern NVENC_VERSION = Pattern.compile("Required: (\\S+) Found: (\\S+)");
    private static final Pattern LEGACY_NVIDIA = Pattern.compile("\\b(GTX|GT) ?(7\\d\\d|9\\d\\d|10\\d\\d)\\b|TITAN X|TITAN V",
        Pattern.CASE_INSENSITIVE);

    /**
     * The hint, or null when there is nothing to tell: a hardware encoder works, the user chose a software encoder
     * himself ({@code chosenByUser}), or the card is unknown.
     */
    public static Hint of(String glVendor, String glRenderer, Ffmpeg.Encoder used, boolean chosenByUser, List<String> skipped) {
        if (used == null || used.hardware || chosenByUser || glVendor == null) return null;
        String vendor = glVendor.toLowerCase(Locale.ROOT);
        Ffmpeg.Encoder theirs;
        if (vendor.contains("nvidia")) theirs = Ffmpeg.Encoder.NVENC;
        else if (vendor.contains("amd") || vendor.contains("ati technologies")) theirs = Ffmpeg.Encoder.AMF;
        else if (vendor.contains("intel")) theirs = Ffmpeg.Encoder.QSV;
        else return null;
        String error = null;
        for (String s : skipped) {
            if (s.startsWith(theirs.ffmpegName + ": ")) error = s.substring(theirs.ffmpegName.length() + 2);
        }
        if (error == null) return null; // not tried (another encoder was preferred) – nothing known
        String card = card(glRenderer);
        if (error.startsWith("not in this FFmpeg")) return new Hint(Kind.NOT_IN_FFMPEG, card, null, null, error);
        String clean = error.replaceAll("\\[[^\\]]*@ [0-9a-fA-Fx]+\\] ?", "").trim(); // "[h264_nvenc @ 0000…] "
        switch (theirs) {
            case NVENC -> {
                Matcher m = NVENC_VERSION.matcher(clean);
                boolean versions = m.find();
                if (!versions && !clean.contains("minimum required Nvidia driver")) {
                    return new Hint(Kind.OTHER, card, null, null, clean);
                }
                String required = versions ? m.group(1) : null, found = versions ? m.group(2) : null;
                boolean legacy = glRenderer != null && LEGACY_NVIDIA.matcher(glRenderer).find();
                return new Hint(legacy ? Kind.NVIDIA_OLDER_FFMPEG : Kind.NVIDIA_UPDATE_DRIVER, card, required, found, clean);
            }
            case AMF -> {
                return new Hint(clean.contains("amfrt") || clean.contains("DLL") ? Kind.AMD_DRIVER : Kind.OTHER, card, null,
                    null, clean);
            }
            default -> {
                return new Hint(clean.contains("MFX") ? Kind.INTEL_DRIVER : Kind.OTHER, card, null, null, clean);
            }
        }
    }

    /** "NVIDIA GeForce GTX 1080/PCIe/SSE2" → "NVIDIA GeForce GTX 1080". */
    static String card(String renderer) {
        if (renderer == null || renderer.isBlank()) return "?";
        int slash = renderer.indexOf('/');
        return (slash > 0 ? renderer.substring(0, slash) : renderer).trim();
    }
}

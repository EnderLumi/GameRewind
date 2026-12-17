package dev.gamerewind.export;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class GpuHintTest {
    /** The client's export of 10 Dec (log 09:19:58): GTX 1080, FFmpeg git build of 7 Dec. */
    private static final List<String> CLIENT = List.of(
        "h264_nvenc: [h264_nvenc @ 0000022bd4d91dc0] Driver does not support the required nvenc API version. Required: 13.1 Found: 13.0",
        "h264_amf: [AMF @ 000001a5015f9bc0] DLL amfrt64.dll failed to open",
        "h264_qsv: [h264_qsv @ 000001cc3d3f1100] Error creating a MFX session: -9.");

    @Test
    void gtx1080NeedsAnOlderFfmpeg() {
        GpuHint.Hint h = GpuHint.of("NVIDIA Corporation", "NVIDIA GeForce GTX 1080/PCIe/SSE2", Ffmpeg.Encoder.X264, false, CLIENT);
        assertNotNull(h);
        assertEquals(GpuHint.Kind.NVIDIA_OLDER_FFMPEG, h.kind());
        assertEquals("NVIDIA GeForce GTX 1080", h.card());
        assertEquals("13.1", h.required());
        assertEquals("13.0", h.found());
        assertFalse(h.error().contains("@ 0000"), h.error());
    }

    @Test
    void newerNvidiaCardsUpdateTheDriver() {
        GpuHint.Hint h = GpuHint.of("NVIDIA Corporation", "NVIDIA GeForce RTX 3070/PCIe/SSE2", Ffmpeg.Encoder.X264, false, CLIENT);
        assertEquals(GpuHint.Kind.NVIDIA_UPDATE_DRIVER, h.kind());
        h = GpuHint.of("NVIDIA Corporation", "NVIDIA GeForce GTX 1660 SUPER/PCIe/SSE2", Ffmpeg.Encoder.X264, false, CLIENT);
        assertEquals(GpuHint.Kind.NVIDIA_UPDATE_DRIVER, h.kind()); // Turing: still gets drivers
    }

    @Test
    void otherCardsAndCases() {
        assertEquals(GpuHint.Kind.AMD_DRIVER,
            GpuHint.of("ATI Technologies Inc.", "AMD Radeon RX 6600", Ffmpeg.Encoder.X264, false, CLIENT).kind());
        assertEquals(GpuHint.Kind.INTEL_DRIVER,
            GpuHint.of("Intel", "Intel(R) UHD Graphics 630", Ffmpeg.Encoder.X264, false, CLIENT).kind());
        assertEquals(GpuHint.Kind.NOT_IN_FFMPEG, GpuHint.of("NVIDIA Corporation", "NVIDIA GeForce RTX 4060",
            Ffmpeg.Encoder.X264, false, List.of("h264_nvenc: not in this FFmpeg")).kind());
        // nothing to tell: the card's encoder works, x264 was chosen by hand, unknown card
        assertNull(GpuHint.of("NVIDIA Corporation", "GTX 1080", Ffmpeg.Encoder.NVENC, false, List.of()));
        assertNull(GpuHint.of("NVIDIA Corporation", "GTX 1080", Ffmpeg.Encoder.X264, true, CLIENT));
        assertNull(GpuHint.of("Mesa", "llvmpipe", Ffmpeg.Encoder.X264, false, CLIENT));
        assertNull(GpuHint.of(null, null, Ffmpeg.Encoder.X264, false, CLIENT));
    }
}

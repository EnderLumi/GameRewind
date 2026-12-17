package dev.gamerewind.ui

import dev.gamerewind.export.Ffmpeg

/** Choices of the video export (settings "Export" and the export dialog, M8). Labels are the English fallback. */
enum class EncoderChoice(val label: String, val key: String, val encoder: Ffmpeg.Encoder?) {
    AUTO("Automatic", "encoder.auto", null),
    NVIDIA("NVIDIA graphics card", "encoder.nvidia", Ffmpeg.Encoder.NVENC),
    AMD("AMD graphics card", "encoder.amd", Ffmpeg.Encoder.AMF),
    INTEL("Intel graphics", "encoder.intel", Ffmpeg.Encoder.QSV),
    SOFTWARE("Processor (x264)", "encoder.software", Ffmpeg.Encoder.X264),
}

enum class VideoResolution(val label: String, val key: String, val width: Int, val height: Int) {
    WINDOW("Window size", "resolution.window", 0, 0),
    P720("720p (1280 × 720)", "resolution.720", 1280, 720),
    P1080("1080p (1920 × 1080)", "resolution.1080", 1920, 1080),
    P1440("1440p (2560 × 1440)", "resolution.1440", 2560, 1440),
}

enum class VideoFps(val label: String, val key: String, val fps: Int) {
    FPS30("30 fps", "fps.30", 30),
    FPS60("60 fps", "fps.60", 60),
}

enum class VideoQuality(val label: String, val key: String, val quality: Ffmpeg.Quality) {
    LOW("Low (small file)", "quality.low", Ffmpeg.Quality.LOW),
    MEDIUM("Medium", "quality.medium", Ffmpeg.Quality.MEDIUM),
    HIGH("High (big file)", "quality.high", Ffmpeg.Quality.HIGH),
}

/** Size of Minecraft's HUD in the video (0.9.4). Auto: the same share of the picture as in your game window. */
enum class VideoGuiScale(val label: String, val key: String, val scale: Int) {
    AUTO("Auto (as in your game)", "guiScale.auto", 0),
    X1("1×", "guiScale.1", 1),
    X2("2×", "guiScale.2", 2),
    X3("3×", "guiScale.3", 3),
    X4("4×", "guiScale.4", 4),
    X5("5×", "guiScale.5", 5),
    X6("6×", "guiScale.6", 6),
}

package dev.gamerewind.ui

import dev.gamerewind.Exports
import dev.gamerewind.Library
import dev.gamerewind.Replays
import dev.gamerewind.Sessions
import org.polyfrost.oneconfig.api.config.v1.Config
import org.polyfrost.oneconfig.api.config.v1.KtConfig
import org.polyfrost.oneconfig.api.platform.v1.Platform
import org.polyfrost.oneconfig.api.ui.v1.keybind.KeybindHelper
import java.util.Locale

/** File name of the config in the OneConfig profile folder; also groups our HUDs under the mod. */
const val GAMEREWIND_CONFIG_ID: String = "gamerewind.json"

/**
 * The mod's page in the OneConfig menu (Right Shift). Every text has a translation key (see [Lang]); the plain
 * English text is the fallback. Options are added milestone by milestone (full list: specification 9.8).
 */
object GameRewindConfig : KtConfig(GAMEREWIND_CONFIG_ID, "GameRewind", Config.Category.OTHER, "/assets/gamerewind/icon.svg") {
    private const val RECORDINGS = "Recordings"
    private const val GAMES = "Game Recordings"
    private const val CLIPS = "Clips"
    private const val VIEWER = "Viewer"
    private const val EXPORT = "Export"
    private const val ADVANCED = "Advanced"
    private val recordingsKey = Lang.key("category.recordings")
    private val gamesKey = Lang.key("category.games")
    private val clipsKey = Lang.key("category.clips")
    private val viewerKey = Lang.key("category.viewer")
    private val exportKey = Lang.key("category.export")
    private val advancedKey = Lang.key("category.advanced")

    // OneConfig uses SDL scancodes on 1.8.9; the numbers are fallbacks if the lookup fails
    private fun key(lookup: () -> Int, fallback: Int): Int = runCatching(lookup).getOrDefault(fallback)
    private val keys get() = Platform.compatibility().keys()

    // SDL scancodes = physical key positions (OneConfig has no names for these keys)
    private const val SC_MINUS = 45
    private const val SC_EQUALS = 46
    private const val SC_RIGHT_BRACKET = 48
    private const val SC_COMMA = 54
    private const val SC_PERIOD = 55
    private const val SC_SLASH = 56
    /** On German keyboards "+" sits where US keyboards have "]" and "-" where they have "/". */
    private val germanKeyboard = Locale.getDefault().language == "de"
    private val plusKey = if (germanKeyboard) SC_RIGHT_BRACKET else SC_EQUALS
    private val minusKey = if (germanKeyboard) SC_SLASH else SC_MINUS

    // ------------------------------------------------------------------ recordings

    var recorderEnabled by switch(
        "Recording buffer active", true,
        nameKey = Lang.key("option.buffer"),
        description = "Records the network data in the background (needed for recordings and clips).",
        descriptionKey = Lang.key("option.buffer.desc"),
        category = RECORDINGS, categoryKey = recordingsKey,
    )

    val recordKey by keybind(
        "Start/stop recording",
        KeybindHelper.builder().key(key({ keys.keyF9 }, 66)).action(Runnable { Sessions.toggleRecording() }).register(),
        nameKey = Lang.key("option.recordKey"),
        description = "Starts a recording (with a few seconds of lead-in) or stops and saves it.",
        descriptionKey = Lang.key("option.recordKey.desc"),
        category = RECORDINGS, categoryKey = recordingsKey,
    )

    val openFolder by button(
        "Recordings folder",
        nameKey = Lang.key("option.openFolder"),
        description = "Opens the folder with your recordings (.grw).",
        descriptionKey = Lang.key("option.openFolder.desc"),
        category = RECORDINGS, categoryKey = recordingsKey,
        text = "Open", textKey = Lang.key("button.open"),
    ) { Library.openRecordingsFolder() }

    val checkLatest by button(
        "Check latest recording",
        nameKey = Lang.key("option.check"),
        description = "Decodes every packet of the newest recording with Minecraft's own code. " +
            "Details in logs/gamerewind-check.txt.",
        descriptionKey = Lang.key("option.check.desc"),
        category = RECORDINGS, categoryKey = recordingsKey,
        text = "Check", textKey = Lang.key("button.check"),
    ) { Library.verifyLatest() }

    var bufferMaxMiB by slider(
        "Max. memory for the buffer", 256f,
        nameKey = Lang.key("option.bufferMax"),
        description = "Upper limit for recording data kept in RAM. Applies from the next connection.",
        descriptionKey = Lang.key("option.bufferMax.desc"),
        category = RECORDINGS, categoryKey = recordingsKey,
        unit = "MiB", min = 64f, max = 1024f, step = 32f,
    )

    var compressionLevel by slider(
        "Compression level", 3f,
        nameKey = Lang.key("option.compression"),
        description = "1 = fastest, 9 = smallest files. Recommended: 3 (measured: smaller than 1 at the same speed).",
        descriptionKey = Lang.key("option.compression.desc"),
        category = RECORDINGS, categoryKey = recordingsKey,
        min = 1f, max = 9f, step = 1f,
    )

    var keepRecordings by slider(
        "Recordings to keep", 12f,
        nameKey = Lang.key("option.keepRecordings"),
        description = "When a new recording is saved, older ones beyond this number are deleted. Clips are never deleted automatically.",
        descriptionKey = Lang.key("option.keepRecordings.desc"),
        category = RECORDINGS, categoryKey = recordingsKey,
        min = 1f, max = 100f, step = 1f,
    )

    // ------------------------------------------------------------------ game recordings (M6, own tab since 0.6.1)

    var autoRecordGames by switch(
        "Record games automatically", true,
        nameKey = Lang.key("option.autoRecord"),
        description = "Starts a recording when a game starts and saves it when the game is over (Hypixel, Minemen Club, servers in your own rules). Only reads chat, titles and the Hypixel location – nothing is sent.",
        descriptionKey = Lang.key("option.autoRecord.desc"),
        category = GAMES, categoryKey = gamesKey,
    )

    var recordHypixel by switch(
        "… on Hypixel", true,
        nameKey = Lang.key("option.recordHypixel"),
        description = "Every game on Hypixel (from the Hypixel Mod API location: a game server, not a lobby; not SkyBlock, Housing, Pit).",
        descriptionKey = Lang.key("option.recordHypixel.desc"),
        category = GAMES, categoryKey = gamesKey,
    )

    var recordMinemen by switch(
        "… on Minemen Club", true,
        nameKey = Lang.key("option.recordMinemen"),
        description = "Every duel on Minemen Club (from \"Unranked/Ranked Match\" to the result) and every event you join (from joining until you are out).",
        descriptionKey = Lang.key("option.recordMinemen.desc"),
        category = GAMES, categoryKey = gamesKey,
    )

    var recordEveryWorld by switch(
        "Other servers: record every world", false,
        nameKey = Lang.key("option.recordEveryWorld"),
        description = "On servers without rules, every world (also every server switch) becomes a recording. Off: no automatic recording there.",
        descriptionKey = Lang.key("option.recordEveryWorld.desc"),
        category = GAMES, categoryKey = gamesKey,
    )

    var popupSeconds by slider(
        "Popup after a game (seconds)", 10f,
        nameKey = Lang.key("option.popupSeconds"),
        description = "How long the notification with \"Watch replay\" stays after a recorded game. 0 = no popup.",
        descriptionKey = Lang.key("option.popupSeconds.desc"),
        category = GAMES, categoryKey = gamesKey,
        unit = "s", min = 0f, max = 30f, step = 1f,
    )

    var detectDebug by switch(
        "Detection debug log", false,
        nameKey = Lang.key("option.detectDebug"),
        description = "Writes every chat line, title, sidebar line, world change and detection decision with the time to logs/gamerewind-detect.log – to find the rules for a server.",
        descriptionKey = Lang.key("option.detectDebug.desc"),
        category = GAMES, categoryKey = gamesKey,
    )

    // ------------------------------------------------------------------ clips

    val clipKey by keybind(
        "Save clip",
        KeybindHelper.builder().key(key({ keys.keyF8 }, 65)).action(Runnable { Sessions.saveClip() }).register(),
        nameKey = Lang.key("option.clipKey"),
        description = "Saves the last seconds as a replay file right away.",
        descriptionKey = Lang.key("option.clipKey.desc"),
        category = CLIPS, categoryKey = clipsKey,
    )

    var clipLengthSeconds by slider(
        "Clip length", 30f,
        nameKey = Lang.key("option.clipLength"),
        description = "How many seconds a clip contains.",
        descriptionKey = Lang.key("option.clipLength.desc"),
        category = CLIPS, categoryKey = clipsKey,
        unit = "s", min = 5f, max = 300f, step = 5f,
    )

    var clipFolder by file(
        "Clip folder", "",
        nameKey = Lang.key("option.clipFolder"),
        description = "Where clips are saved. Empty = .minecraft/gamerewind/clips. Clips are never deleted automatically.",
        descriptionKey = Lang.key("option.clipFolder.desc"),
        category = CLIPS, categoryKey = clipsKey,
        directory = true,
    )

    var clipsAsVideo by switch(
        "Also render clips as video", false,
        nameKey = Lang.key("option.clipsAsVideo"),
        description = "A clip is saved as a replay file at once. A video needs the game world, so it is made later: when you are in the main menu (with a notification you can cancel) or with the button below. Settings of the \"Export\" tab, your view with HUD.",
        descriptionKey = Lang.key("option.clipsAsVideo.desc"),
        category = CLIPS, categoryKey = clipsKey,
    )

    val renderClipsNow by button(
        "Render waiting clips now",
        nameKey = Lang.key("option.renderClipsNow"),
        description = "Makes the videos of the clips that are still waiting. Only from the main menu (a replay is opened for each clip).",
        descriptionKey = Lang.key("option.renderClipsNow.desc"),
        category = CLIPS, categoryKey = clipsKey,
        text = "Start", textKey = Lang.key("button.start"),
    ) { Exports.renderQueueNow() }

    // ------------------------------------------------------------------ viewer

    val viewRecordings by button(
        "View recordings",
        nameKey = Lang.key("option.viewRecordings"),
        description = "Overview of your last recordings and all clips.",
        descriptionKey = Lang.key("option.viewRecordings.desc"),
        category = VIEWER, categoryKey = viewerKey,
        text = "Open", textKey = Lang.key("button.open"),
    ) { Library.openOverview() }

    val viewLast by button(
        "View last recording",
        nameKey = Lang.key("option.viewLast"),
        description = "Opens the newest recording. An open world/server is left first (after asking).",
        descriptionKey = Lang.key("option.viewLast.desc"),
        category = VIEWER, categoryKey = viewerKey,
        text = "Watch", textKey = Lang.key("button.watch"),
    ) { Replays.openLatest() }

    var returnAfterReplay by switch(
        "Back to the world/server afterwards", true,
        nameKey = Lang.key("option.returnAfterReplay"),
        description = "If you open a replay from a world or server, leaving the replay (Esc → Disconnect) takes you back there.",
        descriptionKey = Lang.key("option.returnAfterReplay.desc"),
        category = VIEWER, categoryKey = viewerKey,
    )

    var movingLines by switch(
        "Long lines in the overview move", true,
        nameKey = Lang.key("option.movingLines"),
        description = "Recordings overview: a line too long for its row moves slowly to its end and back, so all of it can be read. Off: it is cut off.",
        descriptionKey = Lang.key("option.movingLines.desc"),
        category = VIEWER, categoryKey = viewerKey,
    )

    var hideControlsAfter by slider(
        "Hide the controls after (seconds)", 3f,
        nameKey = Lang.key("option.hideAfter"),
        description = "While the replay plays, the controls disappear after this many seconds without moving the mouse. 0 = never.",
        descriptionKey = Lang.key("option.hideAfter.desc"),
        category = VIEWER, categoryKey = viewerKey,
        min = 0f, max = 15f, step = 1f,
    )

    var hudMovesUp by switch(
        "Hotbar moves up above the controls", false,
        nameKey = Lang.key("option.hudMovesUp"),
        description = "In a player view: when the controls appear, the hotbar, hearts and armor move up above them. Off: they stay at the bottom and the controls lie over them.",
        descriptionKey = Lang.key("option.hudMovesUp.desc"),
        category = VIEWER, categoryKey = viewerKey,
    )

    var hideOwnInfo by switch(
        "Hide your chat and titles in other players' views", true,
        nameKey = Lang.key("option.hideOwnInfo"),
        description = "Chat, titles, action bar text and the sidebar scoreboard are what you saw – the other player saw their own, which was never sent to you. In their view these are hidden; your view and the free camera show them.",
        descriptionKey = Lang.key("option.hideOwnInfo.desc"),
        category = VIEWER, categoryKey = viewerKey,
    )

    var showOtherHuds by switch(
        "Show other HUDs in the replay", false,
        nameKey = Lang.key("option.showOtherHuds"),
        description = "Other OneClient HUDs (keystrokes, CPS …) would show your live inputs, not the recorded ones, so they are hidden in a replay by default.",
        descriptionKey = Lang.key("option.showOtherHuds.desc"),
        category = VIEWER, categoryKey = viewerKey,
    )

    var farSounds by switch(
        "Add sounds of far-away players", true,
        nameKey = Lang.key("option.farSounds"),
        description = "In a real game you only hear what happens within about 16 blocks of you – the server doesn't even send you sounds from farther away, so the recording has none. On: when you watch from the free camera or another player's view, GameRewind adds the missing sounds of the players there (being hit, bow and fishing rod, breaking and placing blocks, TNT, eating, throwing, picking up items and more), so it sounds as if you were there. Off: you only hear what was really recorded. Your own view always sounds exactly as you heard it.",
        descriptionKey = Lang.key("option.farSounds.desc"),
        category = VIEWER, categoryKey = viewerKey,
    )

    var cameraFollowDistance by slider(
        "Camera follows from (blocks)", 256f,
        nameKey = Lang.key("option.cameraFollow"),
        description = "Free camera only. If your recorded self is teleported farther than this (e.g. into a match), the camera goes along; a respawn nearby leaves it where it is. After jumping in time the camera stays where it is unless it is now farther away than this.",
        descriptionKey = Lang.key("option.cameraFollow.desc"),
        category = VIEWER, categoryKey = viewerKey,
        min = 32f, max = 1024f, step = 32f,
    )

    val playPauseKey by keybind(
        "Play / pause",
        KeybindHelper.builder().key(key({ keys.keyK }, 14)).inScreens().action(Runnable { Replays.togglePause() }).register(),
        nameKey = Lang.key("option.playPause"),
        description = "Only active in a replay.",
        descriptionKey = Lang.key("option.replayOnly.desc"),
        category = VIEWER, categoryKey = viewerKey,
    )

    val skipKey by keybind(
        "Skip 5 seconds",
        KeybindHelper.builder().key(key({ keys.keyL }, 15)).inScreens().action(Runnable { Replays.skipForward() }).register(),
        nameKey = Lang.key("option.skip"),
        description = "Only active in a replay.",
        descriptionKey = Lang.key("option.replayOnly.desc"),
        category = VIEWER, categoryKey = viewerKey,
    )

    val skipBackKey by keybind(
        "Back 5 seconds",
        KeybindHelper.builder().key(key({ keys.keyJ }, 13)).inScreens().action(Runnable { Replays.skipBack() }).register(),
        nameKey = Lang.key("option.skipBack"),
        description = "Only active in a replay.",
        descriptionKey = Lang.key("option.replayOnly.desc"),
        category = VIEWER, categoryKey = viewerKey,
    )

    val viewSelectKey by keybind(
        "Choose view",
        KeybindHelper.builder().key(key({ keys.keyV }, 25)).inScreens().action(Runnable { Replays.openViewSelection() }).register(),
        nameKey = Lang.key("option.viewSelect"),
        description = "List of views: free camera, your own view and every player. Only active in a replay.",
        descriptionKey = Lang.key("option.viewSelect.desc"),
        category = VIEWER, categoryKey = viewerKey,
    )

    val viewFreecamKey by keybind(
        "Free camera",
        KeybindHelper.builder().key(key({ keys.keyF }, 9)).inScreens().action(Runnable { Replays.viewFreecam() }).register(),
        nameKey = Lang.key("option.viewFreecam"),
        description = "Back to the free camera (it stays where you are). Only active in a replay.",
        descriptionKey = Lang.key("option.viewFreecam.desc"),
        category = VIEWER, categoryKey = viewerKey,
    )

    val viewSelfKey by keybind(
        "My view",
        KeybindHelper.builder().key(key({ keys.keyP }, 19)).inScreens().action(Runnable { Replays.viewSelf() }).register(),
        nameKey = Lang.key("option.viewSelf"),
        description = "Exactly what you saw: your eyes, hotbar, hearts, hunger, armor, XP. E shows your inventory. Only active in a replay.",
        descriptionKey = Lang.key("option.viewSelf.desc"),
        category = VIEWER, categoryKey = viewerKey,
    )

    val markStartKey by keybind(
        "Export: start here",
        KeybindHelper.builder().key(key({ keys.keyI }, 12)).inScreens().action(Runnable { Exports.markStart() }).register(),
        nameKey = Lang.key("option.markStart"),
        description = "Sets the start of the part to export at the current moment (shown on the timeline). Pressed again at the same moment: removed. Only active in a replay.",
        descriptionKey = Lang.key("option.markStart.desc"),
        category = VIEWER, categoryKey = viewerKey,
    )

    val markEndKey by keybind(
        "Export: end here",
        KeybindHelper.builder().key(key({ keys.keyO }, 18)).inScreens().action(Runnable { Exports.markEnd() }).register(),
        nameKey = Lang.key("option.markEnd"),
        description = "Sets the end of the part to export at the current moment. Pressed again at the same moment: removed. Only active in a replay.",
        descriptionKey = Lang.key("option.markEnd.desc"),
        category = VIEWER, categoryKey = viewerKey,
    )

    val tickForwardKey by keybind(
        "One tick forward",
        KeybindHelper.builder().key(SC_PERIOD).inScreens().action(Runnable { Replays.tickForward() }).register(),
        nameKey = Lang.key("option.tickForward"),
        description = "Pauses and moves one game tick (1/20 s) forward. Only active in a replay.",
        descriptionKey = Lang.key("option.tickForward.desc"),
        category = VIEWER, categoryKey = viewerKey,
    )

    val tickBackKey by keybind(
        "One tick back",
        KeybindHelper.builder().key(SC_COMMA).inScreens().action(Runnable { Replays.tickBack() }).register(),
        nameKey = Lang.key("option.tickBack"),
        description = "Pauses and moves one game tick (1/20 s) back. Only active in a replay.",
        descriptionKey = Lang.key("option.tickBack.desc"),
        category = VIEWER, categoryKey = viewerKey,
    )

    val fasterKey by keybind(
        "Play faster",
        KeybindHelper.builder().key(plusKey).inScreens().action(Runnable { Replays.faster() }).register(),
        nameKey = Lang.key("option.faster"),
        description = "Next replay speed (0.25× … 4×). Only active in a replay. The camera speed is changed with the mouse wheel.",
        descriptionKey = Lang.key("option.faster.desc"),
        category = VIEWER, categoryKey = viewerKey,
    )

    val slowerKey by keybind(
        "Play slower",
        KeybindHelper.builder().key(minusKey).inScreens().action(Runnable { Replays.slower() }).register(),
        nameKey = Lang.key("option.slower"),
        description = "Previous replay speed (0.25× … 4×). Only active in a replay. The camera speed is changed with the mouse wheel.",
        descriptionKey = Lang.key("option.slower.desc"),
        category = VIEWER, categoryKey = viewerKey,
    )

    // ------------------------------------------------------------------ export (M8)

    var exportFolder by file(
        "Export folder", "",
        nameKey = Lang.key("option.exportFolder"),
        description = "Where videos and exported replay files are saved. Empty = .minecraft/gamerewind/exports.",
        descriptionKey = Lang.key("option.exportFolder.desc"),
        category = EXPORT, categoryKey = exportKey,
        directory = true,
    )

    val openExportFolder by button(
        "Exported videos",
        nameKey = Lang.key("option.openExportFolder"),
        description = "Opens the export folder.",
        descriptionKey = Lang.key("option.openExportFolder.desc"),
        category = EXPORT, categoryKey = exportKey,
        text = "Open", textKey = Lang.key("button.open"),
    ) { Exports.openFolder() }

    var ffmpegPath by file(
        "FFmpeg", "",
        nameKey = Lang.key("option.ffmpeg"),
        description = "FFmpeg makes the video (free, ffmpeg.org). The program (ffmpeg.exe) or its folder; empty = search .minecraft/gamerewind/ffmpeg, the system PATH and the usual install folders.",
        descriptionKey = Lang.key("option.ffmpeg.desc"),
        category = EXPORT, categoryKey = exportKey,
    )

    val openFfmpegFolder by button(
        "Folder for FFmpeg",
        nameKey = Lang.key("option.ffmpegFolder"),
        description = "Opens .minecraft/gamerewind/ffmpeg: unpack the FFmpeg download there and GameRewind finds it.",
        descriptionKey = Lang.key("option.ffmpegFolder.desc"),
        category = EXPORT, categoryKey = exportKey,
        text = "Open", textKey = Lang.key("button.open"),
    ) { Exports.openFfmpegFolder() }

    var videoEncoder by dropdown(
        "Video encoder", EncoderChoice.AUTO, EncoderChoice.entries.toTypedArray(),
        nameKey = Lang.key("option.encoder"),
        description = "Automatic: the graphics card's video encoder (NVIDIA, AMD, Intel) if it really works on this PC (tested with a short video), otherwise the processor (x264).",
        descriptionKey = Lang.key("option.encoder.desc"),
        category = EXPORT, categoryKey = exportKey,
        optionKeys = EncoderChoice.entries.map { Lang.key(it.key) }.toTypedArray(),
        stringTransformer = { it.label },
    )

    var videoResolution by dropdown(
        "Video size", VideoResolution.P1080, VideoResolution.entries.toTypedArray(),
        nameKey = Lang.key("option.resolution"),
        description = "Size of the video. Window size: as big as the game window is now. The export dialog starts with this; you can still change it there for a single export.",
        descriptionKey = Lang.key("option.resolution.desc"),
        category = EXPORT, categoryKey = exportKey,
        optionKeys = VideoResolution.entries.map { Lang.key(it.key) }.toTypedArray(),
        stringTransformer = { it.label },
    )

    var videoFps by dropdown(
        "Frame rate", VideoFps.FPS60, VideoFps.entries.toTypedArray(),
        nameKey = Lang.key("option.fps"),
        description = "Pictures per second of the video. The export dialog starts with this; you can still change it there for a single export.",
        descriptionKey = Lang.key("option.fps.desc"),
        category = EXPORT, categoryKey = exportKey,
        optionKeys = VideoFps.entries.map { Lang.key(it.key) }.toTypedArray(),
        stringTransformer = { it.label },
    )

    var videoQuality by dropdown(
        "Quality", VideoQuality.MEDIUM, VideoQuality.entries.toTypedArray(),
        nameKey = Lang.key("option.quality"),
        description = "Higher = sharper picture, bigger file. The export dialog starts with this; you can still change it there for a single export.",
        descriptionKey = Lang.key("option.quality.desc"),
        category = EXPORT, categoryKey = exportKey,
        optionKeys = VideoQuality.entries.map { Lang.key(it.key) }.toTypedArray(),
        stringTransformer = { it.label },
    )

    var videoHud by switch(
        "Minecraft HUD in player views", true,
        nameKey = Lang.key("option.videoHud"),
        description = "A video from your view or another player's view shows what Minecraft itself shows there: hotbar, hearts, armor, crosshair (like the replay without F1). Off: only the world, like F1. HUDs added by mods (OneClient HUDs, Keystrokes, CPS …) are never in the video – for other players the replay doesn't even know them. The free camera never shows it.",
        descriptionKey = Lang.key("option.videoHud.desc"),
        category = EXPORT, categoryKey = exportKey,
    )

    var videoGuiScale by dropdown(
        "GUI size in the video", VideoGuiScale.AUTO, VideoGuiScale.entries.toTypedArray(),
        nameKey = Lang.key("option.videoGuiScale"),
        description = "How big the hotbar, hearts and crosshair are in the video. Auto: as big in the picture as in your game window (a 1440p video from a 1080p window gets a bigger GUI scale). Minecraft makes it smaller if the video is too small for it.",
        descriptionKey = Lang.key("option.videoGuiScale.desc"),
        category = EXPORT, categoryKey = exportKey,
        optionKeys = VideoGuiScale.entries.map { Lang.key(it.key) }.toTypedArray(),
        stringTransformer = { it.label },
    )

    var videoSound by switch(
        "Sound in the video", true,
        nameKey = Lang.key("option.videoSound"),
        description = "The video gets exactly the sounds you hear in the replay – from the chosen view, with your volume sliders (Minecraft's background music is left out).",
        descriptionKey = Lang.key("option.videoSound.desc"),
        category = EXPORT, categoryKey = exportKey,
    )

    // ------------------------------------------------------------------ advanced

    var keyframeIntervalSeconds by slider(
        "Keyframe interval", 30f,
        nameKey = Lang.key("option.keyframeInterval"),
        description = "How often the full game state is saved (default 30 s). Shorter = faster jumping back and shorter clip lead-in, but bigger files. Applies from the next connection.",
        descriptionKey = Lang.key("option.keyframeInterval.desc"),
        category = ADVANCED, categoryKey = advancedKey,
        unit = "s", min = 10f, max = 60f, step = 5f,
    )

    var performanceOverlay by switch(
        "Performance overlay", false,
        nameKey = Lang.key("option.perfOverlay"),
        description = "HUD with GameRewind's internal numbers (packets/s, memory, CPU). Contains no game information.",
        descriptionKey = Lang.key("option.perfOverlay.desc"),
        category = ADVANCED, categoryKey = advancedKey,
    )
}

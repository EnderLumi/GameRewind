package dev.gamerewind

import dev.gamerewind.core.Log
import dev.gamerewind.export.ExportNames
import dev.gamerewind.export.Ffmpeg
import dev.gamerewind.export.GrwTrim
import dev.gamerewind.export.RenderQueue
import dev.gamerewind.export.VideoEncoder
import dev.gamerewind.mc.VideoExport
import dev.gamerewind.replay.CameraViews
import dev.gamerewind.replay.ReplayPlayer
import dev.gamerewind.replay.ViewerMath
import dev.gamerewind.ui.GameRewindConfig
import dev.gamerewind.ui.Lang
import dev.gamerewind.ui.Notify
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.screen.menu.TitleScreen
import org.polyfrost.oneconfig.api.notifications.v1.Notification
import org.polyfrost.oneconfig.api.notifications.v1.NotificationType
import org.polyfrost.oneconfig.api.notifications.v1.Notifications
import org.polyfrost.oneconfig.api.platform.v1.DesktopHelper
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import kotlin.io.path.name

/**
 * Export (spec 9.5, 11, 12.2 – M8): what the export dialog starts, the progress notification, the export folder,
 * FFmpeg's status for the dialog, the start/end marks (I/O) of the open replay, and the clips waiting for a video.
 * Client thread unless noted.
 */
object Exports {
    val folder: Path
        get() {
            val custom = GameRewindConfig.exportFolder.trim()
            return if (custom.isEmpty()) Library.root.resolve("exports") else runCatching { Path.of(custom) }.getOrElse { Library.root.resolve("exports") }
        }

    val ffmpegFolder: Path get() = Library.root.resolve("ffmpeg")

    private val queue: RenderQueue get() = RenderQueue(Library.root.resolve("render-queue.json"))

    fun openFolder() = open(folder)

    fun openFfmpegFolder() = open(ffmpegFolder)

    private fun open(dir: Path) {
        try {
            Files.createDirectories(dir)
            DesktopHelper.open(dir.toFile())
        } catch (t: Throwable) {
            Log.warn("Could not open $dir", t)
        }
    }

    private fun openFile(file: Path) {
        try {
            DesktopHelper.open(file.toFile())
        } catch (t: Throwable) {
            Log.warn("Could not open $file", t)
        }
    }

    // ------------------------------------------------------------------ marks I/O (spec 9.5)

    /** Start and end of the part to export, as positions on the timeline (µs); -1 = not set. */
    @JvmStatic
    var markIn = -1L
        private set

    @JvmStatic
    var markOut = -1L
        private set

    /** A new replay starts without marks. */
    fun resetMarks() {
        markIn = -1
        markOut = -1
    }

    fun markStart() = mark(true)

    fun markEnd() = mark(false)

    private fun mark(start: Boolean) {
        val p = Replays.current() ?: return
        if (Minecraft.getInstance().screen != null || VideoExport.running()) return
        val at = p.positionUs()
        val near = 25_000L // the same moment (one tick): pressed again = removed
        if (start) markIn = if (markIn >= 0 && Math.abs(markIn - at) <= near) -1 else at
        else markOut = if (markOut >= 0 && Math.abs(markOut - at) <= near) -1 else at
        if (markIn >= 0 && markOut >= 0 && markOut < markIn) {
            val t = markIn
            markIn = markOut
            markOut = t
        }
        val text = when {
            markIn < 0 && markOut < 0 -> Lang.t("notify.marks.none")
            else -> Lang.t("notify.marks.range", ViewerMath.clock(if (markIn < 0) 0 else markIn),
                ViewerMath.clock(if (markOut < 0) p.durationUs() else markOut))
        }
        Notify.info(Lang.t("notify.marks.title"), text)
    }

    /** The marked part, or null if nothing is marked. */
    @JvmStatic
    fun markedRange(p: ReplayPlayer): LongArray? {
        if (markIn < 0 && markOut < 0) return null
        val from = if (markIn < 0) 0 else markIn
        val to = if (markOut < 0) p.durationUs() else markOut
        return if (to > from) longArrayOf(from, to) else null
    }

    // ------------------------------------------------------------------ FFmpeg status for the dialog

    /** What the dialog shows about FFmpeg; [checking] while the test encode runs. */
    data class FfmpegStatus(val path: Path?, val version: String?, val encoder: Ffmpeg.Encoder?, val skipped: List<String>,
                            val checking: Boolean)

    private val statuses = ConcurrentHashMap<String, FfmpegStatus>()

    /** FFmpeg and the encoder for these settings; starts the check in the background the first time. */
    @JvmStatic
    fun ffmpegStatus(width: Int, height: Int, fps: Int, quality: Ffmpeg.Quality): FfmpegStatus {
        val preferred = GameRewindConfig.videoEncoder.encoder
        val key = "${GameRewindConfig.ffmpegPath}|$preferred|$quality|${width}x$height@$fps"
        statuses[key]?.let { return it }
        val checking = FfmpegStatus(null, null, null, emptyList(), true)
        statuses[key] = checking
        val t = Thread({
            val path = Ffmpeg.find(GameRewindConfig.ffmpegPath, Library.root)
            val result = if (path == null) FfmpegStatus(null, null, null, emptyList(), false) else {
                val version = Ffmpeg.version(path)
                if (version == null) FfmpegStatus(path, null, null, emptyList(), false)
                else {
                    val c = Ffmpeg.choose(path, preferred, quality, width, height, fps, null)
                    FfmpegStatus(path, version, c.encoder(), c.skipped(), false)
                }
            }
            statuses[key] = result
        }, "GameRewind-ffmpeg-check")
        t.isDaemon = true
        t.start()
        return checking
    }

    /** The next check looks again (e.g. after FFmpeg was unpacked). */
    @JvmStatic
    fun forgetFfmpegStatus() = statuses.clear()

    // ------------------------------------------------------------------ starting an export

    /** What the dialog asks for. Times are timeline positions (µs). */
    data class Choice(val video: Boolean, val fromUs: Long, val toUs: Long, val view: VideoExport.View, val hud: Boolean,
                      val sound: Boolean, val width: Int, val height: Int, val fps: Int, val quality: Ffmpeg.Quality)

    /** The dialog's "Export" in an open replay. */
    @JvmStatic
    fun start(p: ReplayPlayer, choice: Choice) {
        if (!choice.video) {
            val range = if (choice.fromUs <= 0 && choice.toUs >= p.durationUs()) null
            else longArrayOf(p.originUs() + choice.fromUs, p.originUs() + choice.toUs)
            exportReplayFile(p.file(), range)
            return
        }
        startVideo(p, choice, null)
    }

    private var progressNote: Notification? = null
    private var lastNoteUpdateMs = 0L
    private var queueJob: Path? = null

    private fun startVideo(p: ReplayPlayer, choice: Choice, clip: Path?) {
        if (VideoExport.running()) return
        val viewName = when (choice.view.kind()!!) {
            CameraViews.Kind.FREECAM -> "Freecam"
            CameraViews.Kind.SELF -> "self"
            CameraViews.Kind.PLAYER -> choice.view.name() ?: "player"
        }
        val mc = Minecraft.getInstance()
        val w = if (choice.width > 0) choice.width else mc.width and 1.inv()
        val h = if (choice.height > 0) choice.height else mc.height and 1.inv()
        val out = ExportNames.unique(folder, ExportNames.video(p.file(), viewName, w, h, choice.fps))
        val request = VideoExport.Request(choice.fromUs, choice.toUs, choice.width, choice.height, choice.fps, choice.quality,
            choice.view, choice.hud, choice.sound, out, GameRewindConfig.videoEncoder.encoder, GameRewindConfig.ffmpegPath,
            Library.root, GameRewindConfig.videoGuiScale.scale)
        queueJob = clip
        lastNoteUpdateMs = 0
        progressNote = note(Lang.t("export.note.title"), Lang.t("export.note.preparing"))
        VideoExport.start(mc, p, request, listener)
    }

    private fun note(title: String, text: String): Notification? = try {
        Notifications.builder(title, text)
            .type(NotificationType.PROGRESS)
            .persistent()
            .progress(Callable { VideoExport.current()?.progress() ?: 0f })
            .action(Lang.t("export.cancel")) { Minecraft.getInstance().executeTask { VideoExport.current()?.cancel() } }
            .send()
    } catch (t: Throwable) {
        Log.warn("Could not show the export progress", t)
        null
    }

    private fun dismissNote() {
        try {
            progressNote?.dismiss()
        } catch (t: Throwable) {
            Log.warn("Could not close the export progress", t)
        }
        progressNote = null
    }

    private val listener = object : VideoExport.Listener {
        override fun started(export: VideoExport) {
            update(export)
            gpuHint(export)
        }

        /**
         * The export runs on the processor although the graphics card could do it: into the log. Since 0.9.3 the player
         * is told before the export, on the dialog's second page (ExportCheckScreen) – the client did not like the
         * notification during the export.
         */
        private fun gpuHint(export: VideoExport) {
            val hint = try {
                export.gpuHint()
            } catch (t: Throwable) {
                Log.warn("Graphics card hint failed", t)
                null
            } ?: return
            Log.info("Video export: graphics card not used – ${hint.kind()} (${hint.card()}: ${hint.error()})")
        }

        override fun progress(export: VideoExport) {
            val now = System.currentTimeMillis()
            if (now - lastNoteUpdateMs < 500) return
            lastNoteUpdateMs = now
            update(export)
        }

        private fun update(export: VideoExport) {
            val left = export.secondsLeft()
            val text = when {
                export.preparing() -> Lang.t("export.note.warmup", export.width(), export.height(), export.encoderName())
                left < 0 -> Lang.t("export.note.frames", export.frame(), export.frames())
                else -> Lang.t("export.note.framesLeft", export.frame(), export.frames(), ViewerMath.clock(left * 1_000_000L))
            }
            try {
                progressNote?.update(Lang.t("export.note.title"), text + "  ·  " + Lang.t("export.note.esc"),
                    NotificationType.PROGRESS, export.progress())
            } catch (t: Throwable) {
                // older OneConfig: the bar still moves
            }
        }

        override fun finishing(export: VideoExport) {
            try {
                progressNote?.update(Lang.t("export.note.title"),
                    Lang.t(if (export.request().sound()) "export.note.finishingSound" else "export.note.finishing"),
                    NotificationType.PROGRESS, 1f)
            } catch (t: Throwable) {
                // older OneConfig: the full bar stays until it is done
            }
        }

        override fun finished(export: VideoExport, result: VideoEncoder.Result, soundProblem: String?) {
            dismissNote()
            val file = export.request().output()
            val size = "%.1f".format(result.fileBytes() / 1e6)
            Notify.success(
                Lang.t("export.done.title"),
                if (soundProblem == null) Lang.t("export.done.text", file.name, size)
                else Lang.t("export.done.noSound", file.name, size, soundProblem),
                Lang.t("export.action.play") to Runnable { openFile(file) },
                Lang.t("notify.action.openFolder") to Runnable { openFolder() },
            )
            queueJobDone(true)
        }

        override fun failed(export: VideoExport, error: String, noFfmpeg: Boolean) {
            dismissNote()
            if (noFfmpeg) {
                Notify.actions(
                    Lang.t("export.noFfmpeg.title"),
                    Lang.t("export.noFfmpeg.text"),
                    Lang.t("export.action.ffmpegFolder") to Runnable { openFfmpegFolder() },
                )
            } else {
                Notify.error(Lang.t("export.failed.title"), error)
            }
            if (noFfmpeg && queueJob != null) queueStopped = true // every clip would fail the same way
            queueJobDone(false)
        }

        override fun cancelled(export: VideoExport) {
            dismissNote()
            Notify.info(Lang.t("export.cancelled.title"), Lang.t("export.cancelled.text"))
            if (queueJob != null) queueStopped = true // cancelling a clip video stops the clip queue for now
            queueJobDone(false)
        }
    }

    /** Esc during an export (Replays.handlePause): the first press asks, the second cancels. */
    @JvmStatic
    fun escape(): Boolean = VideoExport.escape { Notify.info(Lang.t("export.note.title"), Lang.t("export.escAgain")) }

    // ------------------------------------------------------------------ replay file

    /** Copies the recording (or the part [range], session µs) into the export folder, on the IO thread. */
    fun exportReplayFile(file: Path, range: LongArray?) {
        val target = ExportNames.unique(folder, ExportNames.replay(file, range != null))
        GameRewind.io.execute {
            try {
                val r = if (range == null) GrwTrim.copy(file, target, Long.MIN_VALUE, Long.MAX_VALUE)
                else GrwTrim.copy(file, target, range[0], range[1])
                Log.info("Replay file exported: ${target.name} (${r.segments()} segments, ${r.bytes()} bytes)")
                Notify.success(
                    Lang.t("export.file.done.title"),
                    Lang.t("export.file.done.text", target.name, "%.1f".format(r.bytes() / 1e6)),
                    Lang.t("notify.action.openFolder") to Runnable { openFolder() },
                )
            } catch (t: Throwable) {
                Log.error("Could not export ${file.name}", t)
                Notify.error(Lang.t("export.failed.title"), t.message ?: t.toString())
            }
        }
    }

    // ------------------------------------------------------------------ video of a file (overview, clip queue)

    private var pendingChoice: Choice? = null
    private var pendingFile: Path? = null
    private var pendingTicks = 0

    /** "Export → Video" in the overview: opens the replay, then the export starts by itself. */
    @JvmStatic
    fun videoOfFile(file: Path, choice: Choice) {
        pendingFile = file
        pendingChoice = choice
        pendingTicks = 0
        Replays.open(file, true)
    }

    /** Client thread, every tick. */
    fun onClientTick() {
        val choice = pendingChoice
        val file = pendingFile
        if (choice != null && file != null) {
            val p = Replays.current()
            if (p != null && p.file() == file && p.isStarted()) {
                // a second to settle (first chunks, views) before the export takes over
                if (++pendingTicks >= 20) {
                    pendingChoice = null
                    pendingFile = null
                    val whole = choice.copy(fromUs = 0, toUs = p.durationUs())
                    startVideo(p, whole, if (queueRunning) file else null)
                }
            } else if (p == null && Minecraft.getInstance().world == null && pendingTicks++ > 400) {
                pendingChoice = null // the replay did not open
                pendingFile = null
                if (queueRunning) queueJobDone(false)
            }
        }
        tickQueue()
    }

    // ------------------------------------------------------------------ clips waiting for a video (spec 12.2)

    private var queueRunning = false
    private var queueStopped = false
    private var titleSinceMs = 0L
    private var announcedMs = 0L
    private val failedThisSession = HashSet<Path>()

    /** A clip was saved: with the setting on it waits for its video. IO thread. */
    fun clipSaved(file: Path) {
        if (!GameRewindConfig.clipsAsVideo) return
        try {
            queue.add(file)
        } catch (t: Throwable) {
            Log.warn("Could not put the clip into the video queue", t)
        }
    }

    private fun waiting(): List<Path> = queue.list().filter { it.toAbsolutePath().normalize() !in failedThisSession }

    /** Button "Render waiting clips now". */
    fun renderQueueNow() {
        val mc = Minecraft.getInstance()
        if (mc.world != null || Replays.isActive) {
            Notify.info(Lang.t("export.queue.title"), Lang.t("export.queue.onlyMenu"))
            return
        }
        if (waiting().isEmpty()) {
            Notify.info(Lang.t("export.queue.title"), Lang.t("export.queue.empty"))
            return
        }
        queueStopped = false
        queueRunning = true
        nextQueueJob()
    }

    private var loggedMenu: String? = null

    /**
     * The main menu: no world, no replay, and the title screen – vanilla's or a mod's own main menu (OneClient has
     * PolyPlus' main menu; its class is not known here, so a name with "mainmenu"/"title" counts too, and the class
     * is logged once).
     */
    private fun inMainMenu(mc: Minecraft): Boolean {
        if (mc.world != null || Replays.isActive) return false
        val screen = mc.screen ?: return false
        if (screen is TitleScreen) return true
        val name = screen.javaClass.name
        val n = name.lowercase()
        val menu = "mainmenu" in n || "titlescreen" in n || "title" in n && "menu" in n
        if (loggedMenu != name && GameRewindConfig.clipsAsVideo) {
            loggedMenu = name
            Log.info("Clip videos: screen without a world is $name – ${if (menu) "counts as the main menu" else "not the main menu"}")
        }
        return menu
    }

    /** Between two clip videos: no world, no replay, not connecting anywhere. */
    private fun betweenClips(mc: Minecraft): Boolean {
        if (mc.world != null || Replays.isActive) return false
        val n = mc.screen?.javaClass?.simpleName?.lowercase() ?: return true
        return "connect" !in n && "progress" !in n && "downloading" !in n
    }

    private fun tickQueue() {
        val mc = Minecraft.getInstance()
        if (queueRunning) {
            // between two clips the game passes the main menu; anything else (a server, a world) stops the run
            val between = betweenClips(mc)
            if (mc.world != null && !Replays.isActive) {
                queueRunning = false
                Log.info("Clip videos: stopped, the game left the main menu")
            } else if (between && queueJob == null && pendingFile == null && titleSinceMs != 0L &&
                System.currentTimeMillis() - titleSinceMs > 2000) {
                nextQueueJob()
            }
            if (between && titleSinceMs == 0L) titleSinceMs = System.currentTimeMillis()
            if (!between) titleSinceMs = 0
            return
        }
        val inMenu = inMainMenu(mc)
        if (!inMenu || queueStopped || !GameRewindConfig.clipsAsVideo) {
            titleSinceMs = 0
            return
        }
        if (titleSinceMs == 0L) titleSinceMs = System.currentTimeMillis()
        val waited = System.currentTimeMillis() - titleSinceMs
        if (waited < 5_000) return
        val clips = waiting()
        if (clips.isEmpty()) return
        if (announcedMs == 0L) {
            announcedMs = System.currentTimeMillis()
            Notify.actions(
                Lang.t("export.queue.title"),
                Lang.t("export.queue.soon", clips.size),
                Lang.t("export.queue.notNow") to Runnable { queueStopped = true },
            )
            return
        }
        if (System.currentTimeMillis() - announcedMs < 6_000) return
        announcedMs = 0
        queueRunning = true
        nextQueueJob()
    }

    private fun nextQueueJob() {
        val clip = waiting().firstOrNull()
        if (clip == null) {
            queueRunning = false
            Notify.success(Lang.t("export.queue.title"), Lang.t("export.queue.done"))
            return
        }
        titleSinceMs = 0
        Log.info("Clip videos: ${clip.name} (${waiting().size} waiting)")
        val res = GameRewindConfig.videoResolution
        videoOfFile(clip, Choice(true, 0, Long.MAX_VALUE, VideoExport.View(CameraViews.Kind.SELF, null, null),
            GameRewindConfig.videoHud, GameRewindConfig.videoSound, res.width, res.height, GameRewindConfig.videoFps.fps,
            GameRewindConfig.videoQuality.quality))
        queueJob = clip
    }

    private fun queueJobDone(ok: Boolean) {
        val clip = queueJob ?: return
        queueJob = null
        if (ok) runCatching { queue.remove(clip) }.onFailure { Log.warn("Could not update the clip queue", it) }
        else failedThisSession.add(clip.toAbsolutePath().normalize())
        if (!queueRunning) return
        if (queueStopped) queueRunning = false
        Replays.leave() // back to the main menu; the next clip follows from there
    }
}

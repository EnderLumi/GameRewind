package dev.gamerewind

import dev.gamerewind.core.Json
import dev.gamerewind.core.Log
import dev.gamerewind.format.GrwRecovery
import dev.gamerewind.format.GrwWriter
import dev.gamerewind.library.LibraryFiles
import dev.gamerewind.library.LibraryIndex
import dev.gamerewind.mc.RecordingVerifier
import dev.gamerewind.mc.screen.LibraryScreen
import dev.gamerewind.ui.GameRewindConfig
import dev.gamerewind.ui.Lang
import dev.gamerewind.ui.Notify
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.client.Minecraft
import org.polyfrost.oneconfig.api.platform.v1.DesktopHelper
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.io.path.extension
import kotlin.io.path.getLastModifiedTime
import kotlin.io.path.isRegularFile
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name

/**
 * Where recordings live and the file-level actions on them: folders, new file names, repair after a crash,
 * the rotation that keeps the newest recordings (spec F6/9.7) and the overview screen ([LibraryScreen]).
 */
object Library {
    private val stamp: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss")

    val root: Path get() = FabricLoader.getInstance().gameDir.resolve("gamerewind")
    val recordings: Path get() = root.resolve("recordings")

    /** Recordings you saved ("Save" in the overview, 0.6.1): never deleted automatically. */
    val saves: Path get() = root.resolve("saves")

    /** Clip folder from the settings, or the default. Clips are never deleted automatically. */
    val clips: Path
        get() {
            val custom = GameRewindConfig.clipFolder.trim()
            return if (custom.isNotEmpty()) runCatching { Path.of(custom) }.getOrDefault(root.resolve("clips"))
            else root.resolve("clips")
        }

    /** e.g. {@code recordings/2026-12-08_21-05-33_mc.hypixel.net.grw} (never overwrites). */
    fun newRecordingPath(server: String): Path {
        Files.createDirectories(recordings)
        val safe = server.replace(Regex("[^A-Za-z0-9._-]"), "_").take(40).ifEmpty { "server" }
        val base = "${LocalDateTime.now().format(stamp)}_$safe"
        var p = recordings.resolve("$base.grw")
        var i = 2
        while (Files.exists(p) || Files.exists(p.resolveSibling(p.name + ".part"))) p = recordings.resolve("${base}_${i++}.grw")
        return p
    }

    /** e.g. {@code Clip_mc.hypixel.net_2026-12-08_21-05-33.grw} (spec 12.1). */
    fun newClipPath(server: String): Path {
        Files.createDirectories(clips)
        val safe = server.replace(Regex("[^A-Za-z0-9._-]"), "_").take(40).ifEmpty { "server" }
        val base = "Clip_${safe}_${LocalDateTime.now().format(stamp)}"
        var p = clips.resolve("$base.grw")
        var i = 2
        while (Files.exists(p) || Files.exists(p.resolveSibling(p.name + ".part"))) p = clips.resolve("${base}_${i++}.grw")
        return p
    }

    /** Repairs recordings that were cut off (crash, game killed) – spec 6.3. Runs on the IO thread. */
    fun recoverUnfinished() {
        GameRewind.io.execute {
            val dir = recordings
            if (!Files.isDirectory(dir)) return@execute
            for (part in dir.listDirectoryEntries("*.grw.part")) {
                val target = part.resolveSibling(part.name.removeSuffix(".part"))
                try {
                    val res = GrwRecovery.recover(part) { info ->
                        Json.obj().put("mod", "GameRewind").put("modVersion", GameRewind.version)
                            .put("recovered", true).put("durationMs", (info.lastEndUs - info.firstStartUs) / 1000)
                            .put("segments", info.segments)
                            .put("flags", Json.obj().put("damaged", true).put("clip", false)).toBytes()
                    }
                    if (res.recovered && res.info.segments > 0) {
                        GrwWriter.moveIntoPlace(part, target)
                        Log.info("Recovered unfinished recording ${target.name} (${res.info.segments} segments)")
                        Notify.info(Lang.t("notify.repaired.title"), Lang.t("notify.repaired.text", target.name))
                    } else {
                        Files.deleteIfExists(part)
                        Log.info("Removed empty/unreadable unfinished recording ${part.name}")
                    }
                } catch (t: Throwable) {
                    Log.warn("Could not recover ${part.name}", t)
                }
            }
        }
    }

    fun openRecordingsFolder() = openFolder(recordings)

    fun openClipsFolder() = openFolder(clips)

    fun openSavesFolder() = openFolder(saves)

    private fun openFolder(dir: Path) {
        try {
            Files.createDirectories(dir)
            DesktopHelper.open(dir.toFile())
        } catch (t: Throwable) {
            Log.warn("Could not open $dir", t)
        }
    }

    /**
     * "View recordings": the overview with the kept recordings, the clips and the saved recordings (three tabs). Opened on the next
     * tick, so the screen that triggered it (pause menu, OneConfig) can finish its click first; "Done"
     * returns to that screen.
     */
    fun openOverview() {
        val mc = Minecraft.getInstance()
        mc.executeTask(Runnable {
            try {
                mc.openScreen(LibraryScreen(mc.screen))
            } catch (t: Throwable) {
                Log.error("Could not open the recordings overview", t)
            }
        })
    }

    /**
     * Keeps the newest N recordings (setting, default 12) and deletes older ones without asking – only in the
     * recordings folder, never clips or saved recordings, never the file open in the viewer. Called after a
     * recording was saved (IO thread).
     */
    fun rotate() {
        val keep = GameRewindConfig.keepRecordings.toInt().coerceIn(1, 100)
        val deleted = LibraryFiles.rotate(recordings, keep) { p -> Replays.current()?.file() == p }
        for (p in deleted) LibraryIndex.forget(p)
    }

    /** The newest finished recording, or null. */
    fun latestRecording(): Path? =
        if (Files.isDirectory(recordings)) {
            recordings.listDirectoryEntries()
                .filter { it.isRegularFile() && it.extension == "grw" }
                .maxByOrNull { it.getLastModifiedTime() }
        } else {
            null
        }

    /** M1 check: decode every packet of the newest recording with Minecraft's own decoder. */
    fun verifyLatest() {
        Notify.info(Lang.t("notify.check.running"), "")
        GameRewind.io.execute {
            val latest = latestRecording()
            if (latest == null) {
                Notify.warn(Lang.t("notify.notFound.title"), Lang.t("notify.notFound.text"))
                return@execute
            }
            try {
                val report = RecordingVerifier.verify(latest)
                val out = FabricLoader.getInstance().gameDir.resolve("logs").resolve("gamerewind-check.txt")
                RecordingVerifier.writeText(report, out)
                val msg = Lang.t("notify.check.summary", "%,d".format(report.packets), report.failures,
                    "%.0f".format(report.durationMs / 1000.0), report.keyframes)
                if (report.ok()) Notify.success(Lang.t("notify.check.ok.title"), msg)
                else Notify.error(Lang.t("notify.check.failed.title"), msg)
                Log.info("Check of ${latest.name}: ${if (report.ok()) "OK" else "FAILED"} - $msg (details in $out)")
            } catch (t: Throwable) {
                Log.error("Check of ${latest.name} failed", t)
                Notify.error(Lang.t("notify.check.error.title"), t.toString())
            }
        }
    }
}

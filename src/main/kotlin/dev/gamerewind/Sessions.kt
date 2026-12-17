package dev.gamerewind

import dev.gamerewind.core.Json
import dev.gamerewind.core.Log
import dev.gamerewind.detect.GameDetector
import dev.gamerewind.detect.GameInfo
import dev.gamerewind.library.ReplayInfo
import dev.gamerewind.format.DeflateCodec
import dev.gamerewind.format.GrwFormat
import dev.gamerewind.format.MarkerKind
import dev.gamerewind.format.RecordType
import dev.gamerewind.mc.CaptureHandler
import dev.gamerewind.mc.SelfRecorder
import dev.gamerewind.record.DiskSpool
import dev.gamerewind.record.RecorderSettings
import dev.gamerewind.record.RecordingSession
import dev.gamerewind.ui.GameRewindConfig
import dev.gamerewind.ui.Lang
import dev.gamerewind.ui.Notify
import io.netty.channel.Channel
import io.netty.channel.embedded.EmbeddedChannel
import net.minecraft.client.Minecraft
import java.time.Instant

/**
 * Owns the recording session of the current connection (one per server connection).
 * [onPlayStarted] runs on the Netty thread, [onClientTick] and the hotkey on the client thread.
 */
object Sessions {
    /** What we know about the connection, for the metadata of recordings. */
    class Info(val server: String, val singleplayer: Boolean, val playerName: String, val playerUuid: String,
               val world: String?)

    class Live(val session: RecordingSession, val info: Info, val keyframeIntervalS: Long) {
        val self = SelfRecorder()
        /** "manual" (F9) or "game" (detected, M6). */
        @Volatile var recordingReason: String = "manual"
        /** The detected game being recorded, or null. */
        @Volatile var game: GameInfo? = null
    }

    @Volatile
    var current: Live? = null
        private set

    /** Client-thread cost of our per-tick work, for the performance overlay (nanoseconds). */
    @Volatile var tickNanosAvg: Long = 0
        private set
    @Volatile var tickNanosMax: Long = 0
        private set
    private var tickSum = 0L
    private var tickCount = 0
    private var tickMaxWindow = 0L
    private var tickWindowStart = 0L

    /** Netty thread, right after the connection entered the PLAY state. */
    @JvmStatic
    fun onPlayStarted(channel: Channel, local: Boolean) {
        // the replay viewer uses a fake connection: never record a replay
        if (channel is EmbeddedChannel || Replays.isActive) return
        if (!GameRewindConfig.recorderEnabled) return
        try {
            current?.let { close(it, "new connection") }
            val mc = Minecraft.getInstance()
            val entry = mc.currentServerEntry
            val server = when {
                local -> "Singleplayer"
                entry != null -> entry.ip ?: "unbekannt"
                else -> "unbekannt"
            }
            val user = mc.session
            val world = if (local) runCatching { mc.server?.worldName }.getOrNull() else null
            val info = Info(server, local, user?.username ?: "?", user?.uuid ?: "", world)
            val level = GameRewindConfig.compressionLevel.toInt().coerceIn(1, 9)
            val cfg = settings()
            val session = RecordingSession(cfg, DeflateCodec(level), GameRewind.io)
            val live = Live(session, info, cfg.recorder().keyframeIntervalUs() / 1_000_000L)
            val before = if (channel.pipeline().get("decoder") != null) "decoder" else "packet_handler"
            if (channel.pipeline().get(CaptureHandler.NAME) != null) channel.pipeline().remove(CaptureHandler.NAME)
            channel.pipeline().addBefore(before, CaptureHandler.NAME, CaptureHandler(session.networkRing()) { onClosed(live) })
            current = live
            Log.info("Recording buffer started for $server (handler before '$before')")
            Detection.onConnect(live)
        } catch (t: Throwable) {
            Log.error("Could not start the recording buffer; the game is not affected", t)
        }
    }

    private fun keyframeIntervalS(): Long = GameRewindConfig.keyframeIntervalSeconds.toLong().coerceIn(10, 60)

    private fun settings(): RecordingSession.Settings {
        val d = RecordingSession.Settings.defaults()
        val maxBytes = GameRewindConfig.bufferMaxMiB.toLong().coerceIn(32, 4096) shl 20
        val clipUs = GameRewindConfig.clipLengthSeconds.toLong().coerceIn(5, 300) * 1_000_000L
        val keyframeUs = keyframeIntervalS() * 1_000_000L
        return RecordingSession.Settings(d.networkRingBytes, d.mainRingBytes, maxBytes, clipUs,
            RecorderSettings.defaults().withKeyframeInterval(keyframeUs))
    }

    private fun onClosed(live: Live) {
        if (current === live) current = null
        Detection.onDisconnect(live)
        close(live, "disconnected")
    }

    private fun close(live: Live, reason: String) {
        val wasRecording = live.session.isRecording
        val facts = facts(live)
        val game = live.game
        live.session.close({ stats -> metadata(live, stats, reason, facts) }) { result ->
            if (wasRecording) { if (game != null) announceGame(result, game, facts.startUs) else announce(result, facts.startUs) }
        }
    }

    // ------------------------------------------------------------------ detected games (M6)

    /** Client thread: [Detection] found the start of a game – record it (a manual recording is left alone). */
    fun startGameRecording(live: Live, info: GameInfo, cause: String) {
        if (current !== live || live.session.isClosed) return
        if (live.session.isRecording) {
            if (live.recordingReason != "game") {
                Log.info("Game detected ($cause), but your own recording (F9) is running – it continues")
                return
            }
            live.game?.let { stopGameRecording(live, it, "the next game started") }
        }
        val target = Library.newRecordingPath(live.info.server)
        if (live.session.startRecording(target)) {
            live.recordingReason = "game"
            live.game = info
            Log.info("Game recording started: ${info.server()} – $cause")
        }
    }

    /** Client thread: the detected game is over – finish its recording and show the popup (spec 9.6). */
    fun stopGameRecording(live: Live, info: GameInfo, reason: String) {
        if (current !== live || !live.session.isRecording || live.recordingReason != "game" || live.game !== info) return
        val facts = facts(live) // now: the next game may start a new recording in this very tick
        live.session.stopRecording({ stats -> metadata(live, stats, reason, facts) }) { announceGame(it, info, facts.startUs) }
        live.game = null
        live.recordingReason = "manual"
        Log.info("Game recording finished: $info ($reason)")
    }

    /**
     * Client thread: the detected match never began (the opponent left during the countdown, you queued again, you
     * left a Hypixel waiting room, a game shorter than 9 s (0.9.7; Sumo at any length) – [GameDetector.SHORT_GAME_MS],
     * [GameDetector.NEVER_BEGAN_WITHIN_MS]): its recording is thrown away, no popup, no rotation. Otherwise a few
     * dodged matches in a row would push the real games out of the kept recordings (M7: 16 in 2 minutes once).
     */
    fun cancelGameRecording(live: Live, info: GameInfo, reason: String) {
        if (current !== live || !live.session.isRecording || live.recordingReason != "game" || live.game !== info) return
        live.session.cancelRecording()
        live.game = null
        live.recordingReason = "manual"
        Log.info("Game recording thrown away, the match never began or was shorter than ${GameDetector.SHORT_GAME_MS / 1000} s: $info ($reason)")
    }

    /** Client thread: a timeline marker (game start, kill, death …) into the stream. */
    fun marker(live: Live, type: String, label: String) {
        if (current !== live || live.session.isClosed) return
        val text = label.toByteArray(Charsets.UTF_8)
        val n = minOf(text.size, 200)
        val payload = ByteArray(1 + n)
        payload[0] = MarkerKind.of(type)
        System.arraycopy(text, 0, payload, 1, n)
        live.session.mainRing().tryWrite(RecordType.MARKER, 0.toByte(), System.nanoTime(), payload, 0, payload.size)
    }

    /**
     * IO thread: the recording of a detected game is complete. The popup's length is the one the overview shows –
     * from the game's start ([viewStartUs]) to the end. 0.9.9 (client: "unten rechts die Meldung, dass das Game
     * aufgenommen wurde, zeigt irgendwie eine falsche Zeit an … im Recording-Viewer ist alles richtig"): until 0.9.8 it
     * was the whole file, with the lead-in from the buffer before the game (≈ 10 s, e.g. 0:21 for a Sumo round of 0:10).
     */
    private fun announceGame(result: DiskSpool.Result, game: GameInfo, viewStartUs: Long) {
        if (!result.ok) {
            Notify.error(Lang.t("notify.recording.failed.title"), result.error?.message ?: "?")
            return
        }
        try {
            Library.rotate()
        } catch (t: Throwable) {
            Log.warn("Rotation of old recordings failed", t)
        }
        val popupSeconds = GameRewindConfig.popupSeconds.toLong()
        if (popupSeconds <= 0) return // 0 = no popup (0.8.0, client's wish)
        val from = ReplayInfo.usableViewStart(viewStartUs, result.firstStartUs, result.lastEndUs)
        val seconds = (result.lastEndUs - from) / 1_000_000
        val file = result.file
        val result = resultWord(game.result())
        Notify.game(
            Lang.t("notify.game.saved.title"),
            (if (result != null) "$result \u00B7 " else "") +
                game.summary(Lang.t("word.map"), Lang.t("word.vs")) + " \u00B7 %d:%02d".format(seconds / 60, seconds % 60),
            popupSeconds.coerceAtMost(60) * 1000L,
            Lang.t("notify.action.watch") to Runnable { Replays.open(file) },
            Lang.t("notify.action.later") to Runnable { },
        )
    }

    /** "Gewonnen" / "Verloren" / "Unentschieden" for a result of the detection rules, or null. */
    @JvmStatic
    fun resultWord(result: String?): String? = when (result?.uppercase()) {
        "WIN" -> Lang.t("result.win")
        "LOSS" -> Lang.t("result.loss")
        "DRAW" -> Lang.t("result.draw")
        else -> null
    }

    /**
     * Something your own game made only for you (own sounds, block breaking, cracks – see OwnEffects): into the
     * recording as an OWN_EFFECT record. Client thread only.
     */
    @JvmStatic
    fun recordOwnEffect(packet: net.minecraft.network.packet.Packet<*>) {
        val live = current ?: return
        if (live.session.isClosed) return
        live.self.emitOwn(live.session.mainRing(), packet)
    }

    /** Client thread, end of every tick. */
    fun onClientTick() {
        dev.gamerewind.mc.OwnEffects.tickEnd()
        val live = current ?: return
        if (live.session.isClosed) return
        val player = Minecraft.getInstance().player ?: return
        val t0 = System.nanoTime()
        live.self.tick(live.session.mainRing(), player)
        val dt = System.nanoTime() - t0
        tickSum += dt
        tickCount++
        if (dt > tickMaxWindow) tickMaxWindow = dt
        if (t0 - tickWindowStart > 1_000_000_000L) {
            tickNanosAvg = if (tickCount == 0) 0 else tickSum / tickCount
            tickNanosMax = tickMaxWindow
            tickSum = 0
            tickCount = 0
            tickMaxWindow = 0
            tickWindowStart = t0
        }
    }

    /** True while connected and the buffer runs (clip/record buttons are usable). */
    val isLive: Boolean get() = current?.session?.isClosed == false

    val isRecording: Boolean get() = current?.session?.isRecording == true

    /** Seconds of the running recording, or -1. */
    fun recordingSeconds(): Long {
        val s = current?.session ?: return -1
        if (!s.isRecording) return -1
        return (System.currentTimeMillis() - s.recordingStartWallMs()) / 1000
    }

    private fun live(): Live? {
        val live = current
        if (live == null || live.session.isClosed) {
            Notify.warn(Lang.t("notify.noConnection.title"), Lang.t("notify.noConnection.text"))
            return null
        }
        return live
    }

    /** Hotkey / button: start or stop a manual recording (client thread). */
    fun toggleRecording() {
        val live = live() ?: return
        if (live.session.isRecording) {
            val facts = facts(live)
            live.game = null
            live.recordingReason = "manual"
            live.session.stopRecording({ stats -> metadata(live, stats, "stopped", facts) }) { announce(it, facts.startUs) }
            Notify.info(Lang.t("notify.recording.saving.title"), "")
        } else {
            val target = Library.newRecordingPath(live.info.server)
            if (live.session.startRecording(target)) {
                live.recordingReason = "manual"
                Notify.info(Lang.t("notify.recording.started.title"), Lang.t("notify.recording.started.text"))
            }
        }
    }

    /** Hotkey (F8) / button: save the last X seconds as a clip (spec 12). */
    fun saveClip() {
        val live = live() ?: return
        val seconds = GameRewindConfig.clipLengthSeconds.toLong().coerceIn(5, 300)
        val target = Library.newClipPath(live.info.server)
        live.session.saveClip(seconds * 1_000_000L, target, { viewStart ->
            clipMetadata(live, viewStart, seconds)
        }, { result -> announceClip(result, seconds) }, GameRewind.io)
    }

    private fun announceClip(result: RecordingSession.ClipResult, seconds: Long) {
        if (result.ok) {
            Exports.clipSaved(result.file) // setting "Also render clips as video" (M8)
            val text = if (result.shortened) Lang.t("notify.clip.shortened") else "%.1f MB".format(result.bytes / 1e6)
            Notify.success(
                Lang.t("notify.clip.saved.title", seconds),
                text,
                Lang.t("notify.action.overview") to Runnable { Library.openOverview() },
                Lang.t("notify.action.openFolder") to Runnable { Library.openClipsFolder() },
            )
        } else {
            Notify.error(Lang.t("notify.clip.failed.title"), result.error ?: "")
        }
    }

    /** IO thread: a recording is complete; its length as the overview shows it (0.9.9, see [announceGame]). */
    private fun announce(result: DiskSpool.Result, viewStartUs: Long) {
        if (result.ok) {
            try {
                Library.rotate() // keep the newest N recordings (spec F6); runs on the IO thread like this callback
            } catch (t: Throwable) {
                Log.warn("Rotation of old recordings failed", t)
            }
            val from = ReplayInfo.usableViewStart(viewStartUs, result.firstStartUs, result.lastEndUs)
            val seconds = (result.lastEndUs - from) / 1_000_000
            Notify.success(
                Lang.t("notify.recording.saved.title"),
                "%d:%02d min · %.1f MB".format(seconds / 60, seconds % 60, result.bytes / 1e6),
                Lang.t("notify.action.overview") to Runnable { Library.openOverview() },
                Lang.t("notify.action.openFolder") to Runnable { Library.openRecordingsFolder() },
            )
        } else {
            Notify.error(Lang.t("notify.recording.failed.title"), result.error?.message ?: "?")
        }
    }

    private fun clipMetadata(live: Live, viewStartUs: Long, seconds: Long): ByteArray = Json.obj()
        .put("mod", "GameRewind")
        .put("modVersion", GameRewind.version)
        .put("formatVersion", GrwFormat.FORMAT_VERSION.toInt())
        .put("protocol", GrwFormat.PROTOCOL_VERSION.toInt())
        .put("server", live.info.server)
        .put("singleplayer", live.info.singleplayer)
        .put("world", live.info.world)
        .put("player", Json.obj().put("name", live.info.playerName).put("uuid", live.info.playerUuid))
        .put("type", "clip")
        .put("recordedAt", Instant.now().toString())
        .put("viewStartUs", viewStartUs)
        .put("clipLengthS", seconds)
        .put("ownEffects", 1)
        .put("keyframeIntervalS", live.keyframeIntervalS)
        .put("droppedPackets", live.session.metrics().droppedRecords)
        .put("flags", Json.obj().put("damaged", live.session.metrics().droppedRecords > 0).put("clip", true))
        .toBytes()

    /**
     * What belongs to the recording being stopped, taken when it is stopped. The metadata is written later on the
     * recorder thread – by then the next recording may have started (a new game right after the last one) and the
     * session would answer with the new start. 0.6.0 read it there: the file of the earlier game got the start of
     * the next one as its view start = its own end → "0 seconds", nothing to watch.
     */
    private class Facts(val type: String, val game: GameInfo?, val startUs: Long, val startWallMs: Long)

    private fun facts(live: Live) =
        Facts(live.recordingReason, live.game, live.session.recordingStartUs(), live.session.recordingStartWallMs())

    private fun metadata(live: Live, stats: DiskSpool.Stats, endReason: String, facts: Facts): ByteArray {
        val m = live.session.metrics()
        val type = facts.type
        val game = facts.game
        val details = Json.obj()
        game?.details()?.forEach { (k, v) -> details.put(k, v) }
        return Json.obj()
            .put("mod", "GameRewind")
            .put("modVersion", GameRewind.version)
            .put("formatVersion", GrwFormat.FORMAT_VERSION.toInt())
            .put("protocol", GrwFormat.PROTOCOL_VERSION.toInt())
            .put("server", live.info.server)
            .put("singleplayer", live.info.singleplayer)
            .put("world", live.info.world)
            .put("player", Json.obj().put("name", live.info.playerName).put("uuid", live.info.playerUuid))
            .put("type", type)
            .put("mode", game?.modeLabel()?.takeIf { it.isNotEmpty() })
            .put("map", game?.get("map"))
            .put("opponent", game?.get("opponent"))
            .put("result", game?.result()?.lowercase())
            .put("game", if (game == null) null else Json.obj().put("server", game.server()).put("details", details))
            .put("recordedAt", Instant.ofEpochMilli(facts.startWallMs).toString())
            .put("viewStartUs", facts.startUs)
            .put("endedAt", Instant.now().toString())
            .put("endReason", endReason)
            .put("durationMs", stats.durationMs())
            .put("segments", stats.segments())
            .put("keyframeIntervalS", live.keyframeIntervalS)
            .put("ownEffects", 1)
            .put("droppedPackets", m.droppedRecords)
            .put("flags", Json.obj().put("damaged", m.droppedRecords > 0).put("clip", false))
            .toBytes()
    }
}

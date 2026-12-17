package dev.gamerewind.ui

import dev.gamerewind.Sessions
import dev.gamerewind.core.Log
import org.polyfrost.oneconfig.api.hud.v1.Hud
import org.polyfrost.oneconfig.api.hud.v1.HudManager
import org.polyfrost.oneconfig.api.hud.v1.TextHud

/**
 * Optional overlay with GameRewind's own numbers only (spec 10.3): packet rate, data rate before/after
 * compression, RAM buffer, dropped packets, recorder CPU, the client-thread cost per tick and keyframes
 * (count, size, time, cached chunks/entities).
 */
class PerformanceHud : TextHud("gamerewind_perf.yml", Lang.t("hud.perf.title"), Hud.Category.INFO, "") {
    @Transient private var lastNanos = 0L
    @Transient private var lastRecords = 0L
    @Transient private var lastRaw = 0L
    @Transient private var lastCompressed = 0L
    @Transient private var text = ""

    override fun updateFrequency(): Long = 500_000_000L

    override fun getText(): String {
        val live = Sessions.current
        if (live == null) {
            text = Lang.t("hud.perf.noConnection")
            lastNanos = 0
            return text
        }
        val s = live.session
        val m = s.metrics()
        val now = System.nanoTime()
        val records = m.records
        val raw = m.rawBytes
        val compressed = m.compressedBytes
        if (lastNanos != 0L && now - lastNanos > 0) {
            val sec = (now - lastNanos) / 1e9
            val state = if (s.isRecording) {
                val t = (System.currentTimeMillis() - s.recordingStartWallMs()) / 1000
                Lang.t("hud.perf.recording", "%d:%02d".format(t / 60, t % 60))
            } else {
                Lang.t("hud.perf.buffering")
            }
            text = listOf(
                "GameRewind · $state",
                Lang.t("hud.perf.rates", "%.0f".format((records - lastRecords) / sec),
                    "%.1f".format((raw - lastRaw) / sec / 1024), "%.1f".format((compressed - lastCompressed) / sec / 1024)),
                Lang.t("hud.perf.buffer", "%.1f".format(s.bufferBytes() / 1e6), m.droppedRecords),
                Lang.t("hud.perf.recorder", "%.2f".format(m.cpuPercent), "%.1f".format(m.lastSealMicros / 1000.0),
                    "%.1f".format(m.maxSealMicros / 1000.0)),
                Lang.t("hud.perf.client", "%.3f".format(Sessions.tickNanosAvg / 1e6), "%.3f".format(Sessions.tickNanosMax / 1e6)),
                Lang.t("hud.perf.keyframes", m.keyframes, "%.1f".format(m.lastKeyframeBytes / 1e6),
                    "%.1f".format(m.lastKeyframeMicros / 1000.0), m.keyframeChunks, m.keyframeEntities,
                    "%.1f".format(m.keyframeCacheBytes / 1e6)),
            ).joinToString("\n")
        }
        lastNanos = now
        lastRecords = records
        lastRaw = raw
        lastCompressed = compressed
        return text
    }

    override fun shouldShow(): Boolean = GameRewindConfig.performanceOverlay

    override fun showByDefault(): Boolean = true

    override fun multipleInstancesAllowed(): Boolean = false
}

/**
 * Keeps the switch "Performance overlay" (GameRewind → Advanced) and the HUD in OneConfig's HUD editor in
 * step, in both directions: switching it in one place switches it in the other. At the first run after
 * starting the game the switch decides (default off, spec 10.3: only visible when explicitly enabled).
 */
object PerformanceOverlaySync {
    private var lastSwitch: Boolean? = null
    private var lastHud: Boolean? = null
    private var failed = false

    private fun instances(): List<PerformanceHud> = HudManager.getHudsOfType(PerformanceHud::class.java)

    private fun shownInEditor(huds: List<PerformanceHud>): Boolean = huds.any { it.hudEnabled && !it.hidden }

    private fun applyToHuds(huds: List<PerformanceHud>, on: Boolean) {
        for (h in huds) {
            h.hudEnabled = on
            if (on) h.hidden = false
        }
    }

    /** Client thread, a few times per second. */
    fun tick() {
        if (failed) return
        try {
            val huds = instances()
            val switch = GameRewindConfig.performanceOverlay
            when {
                lastSwitch == null -> applyToHuds(huds, switch)       // game start: the switch decides
                switch != lastSwitch -> applyToHuds(huds, switch)     // switch changed in GameRewind's page
                huds.isNotEmpty() && shownInEditor(huds) != lastHud -> // changed in the HUD editor
                    GameRewindConfig.performanceOverlay = shownInEditor(huds)
            }
            if (GameRewindConfig.performanceOverlay && huds.isEmpty() && lastSwitch == false) {
                Notify.info(Lang.t("notify.perf.missing.title"), Lang.t("notify.perf.missing.text"))
            }
            lastSwitch = GameRewindConfig.performanceOverlay
            lastHud = shownInEditor(instances())
        } catch (t: Throwable) {
            failed = true // OneConfig internals changed: the switch alone still controls visibility (shouldShow)
            Log.warn("Could not keep the performance overlay switch and the HUD editor in step", t)
        }
    }
}

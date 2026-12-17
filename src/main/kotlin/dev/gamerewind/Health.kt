package dev.gamerewind

import dev.gamerewind.core.CostStats
import dev.gamerewind.core.Log
import dev.gamerewind.mc.Lwjgl
import net.minecraft.client.Minecraft
import java.lang.management.BufferPoolMXBean
import java.lang.management.ManagementFactory
import java.util.concurrent.atomic.AtomicLong
import javax.management.NotificationEmitter
import javax.management.openmbean.CompositeData

/**
 * Measurements for performance questions ("it lagged for half an hour"), written to the normal log:
 * - every 5 minutes in a world one line: Java memory, garbage collection pauses, freezes of the game and
 *   GameRewind's own numbers (recorder CPU, buffer, cached chunks, cost per tick),
 * - right away when the game froze for more than a second while you were playing (no menu open), with how much
 *   of that time the Java garbage collector took.
 * So a log shows whether lag came from memory (GC), from the game/other mods, or not from the client at all
 * (no freezes = server or connection). Costs nothing measurable; switches itself off on any error.
 *
 * <p>M9 (performance report, spec 10.1/10.3): GameRewind's work on the client thread is measured per tick over the
 * whole 5 minutes – mean, 99 % and the longest tick (own player + game detection, chat lines included) – and the
 * recorder's CPU as the average of the 5 minutes (a one-second sample only shows 0 or 1.56 % on Windows).
 */
object Health {
    private const val SUMMARY_NS = 5 * 60 * 1_000_000_000L
    private const val STALL_NS = 1_000_000_000L
    private const val STALL_LOG_GAP_NS = 30 * 1_000_000_000L

    private var failed = false
    private var installed = false
    private var lastTickNs = 0L
    private var lastInGame = false
    private var windowStartNs = 0L
    private var lastStallLogNs = 0L

    // per summary window
    private var stalls = 0
    private var stallMaxMs = 0L
    private var gcCount0 = 0L
    private var gcPauseMs0 = 0L

    // GameRewind's client-thread work per tick while recording (M9)
    private val tickWork = CostStats()
    private var pendingChatNs = 0L

    // recorder CPU average over the window: baseline of the session seen at the window start
    private var cpuSession: Any? = null
    private var cpuBaseNs = 0L
    private var cpuBaseWallNs = 0L

    /** End of a client tick: what GameRewind did in it (own player, detection), while a session runs. */
    fun tickWork(nanos: Long) {
        if (failed) return
        val live = Sessions.current
        if (live == null || live.session.isClosed) {
            pendingChatNs = 0
            return
        }
        tickWork.add(nanos + pendingChatNs)
        pendingChatNs = 0
    }

    /** A chat line or title went through the game detection (counted into the tick it came in). */
    fun chatWork(nanos: Long) {
        pendingChatNs += nanos
    }

    // filled by the JVM's GC notification thread
    private val gcCount = AtomicLong()
    private val gcPauseMs = AtomicLong()
    private val gcMaxMs = AtomicLong()

    /** Client thread, start of every tick. */
    fun onTick() {
        if (failed) return
        try {
            val now = System.nanoTime()
            if (!installed) install(now)
            val mc = Minecraft.getInstance()
            val inGame = mc.world != null && mc.screen == null && Lwjgl.windowActive()
            val gap = now - lastTickNs
            val gcNow = gcPauseMs.get()
            if (lastTickNs != 0L && inGame && lastInGame && gap > STALL_NS) stall(now, gap, gcNow - gcPauseAtLastTick)
            lastTickNs = now
            lastInGame = inGame
            gcPauseAtLastTick = gcNow
            if (now - windowStartNs >= SUMMARY_NS) {
                if (mc.world != null) summary()
                windowStartNs = now
                stalls = 0
                stallMaxMs = 0
                gcCount0 = gcCount.get()
                gcPauseMs0 = gcPauseMs.get()
                gcMaxMs.set(0)
                tickWork.reset()
                cpuSession = null // a new baseline below
            }
            val live = Sessions.current
            if (live != null && !live.session.isClosed && cpuSession !== live.session) {
                cpuSession = live.session
                cpuBaseNs = live.session.metrics().cpuNanosTotal
                cpuBaseWallNs = now
            }
        } catch (t: Throwable) {
            failed = true
            Log.warn("Health measurements switched off", t)
        }
    }

    private fun install(now: Long) {
        installed = true
        windowStartNs = now
        for (gc in ManagementFactory.getGarbageCollectorMXBeans()) {
            val emitter = gc as? NotificationEmitter ?: continue
            emitter.addNotificationListener({ n, _ ->
                if (n.type != "com.sun.management.gc.notification") return@addNotificationListener
                val info = (n.userData as? CompositeData)?.get("gcInfo") as? CompositeData ?: return@addNotificationListener
                val ms = (info.get("duration") as? Long) ?: return@addNotificationListener
                gcCount.incrementAndGet()
                gcPauseMs.addAndGet(ms)
                gcMaxMs.accumulateAndGet(ms) { a, b -> maxOf(a, b) }
            }, null, null)
        }
    }

    private var gcPauseAtLastTick = 0L

    private fun stall(now: Long, gapNs: Long, gcInStall: Long) {
        val ms = gapNs / 1_000_000
        stalls++
        if (ms > stallMaxMs) stallMaxMs = ms
        if (now - lastStallLogNs < STALL_LOG_GAP_NS) return
        lastStallLogNs = now
        val rt = Runtime.getRuntime()
        Log.warn("Game froze for $ms ms (garbage collection meanwhile: about $gcInStall ms; Java memory " +
            "${mb(rt.totalMemory() - rt.freeMemory())} of ${mb(rt.maxMemory())} MB)")
    }

    private fun summary() {
        val rt = Runtime.getRuntime()
        val direct = ManagementFactory.getPlatformMXBeans(BufferPoolMXBean::class.java)
            .firstOrNull { it.name == "direct" }?.memoryUsed ?: -1
        val sb = StringBuilder("Health (5 min): Java memory ${mb(rt.totalMemory() - rt.freeMemory())}/${mb(rt.maxMemory())} MB")
        sb.append(", GC ${gcCount.get() - gcCount0}× ${gcPauseMs.get() - gcPauseMs0} ms (longest ${gcMaxMs.get()} ms)")
        sb.append(", direct memory ${mb(direct)} MB, freezes >1 s: $stalls")
        if (stalls > 0) sb.append(" (longest $stallMaxMs ms)")
        val live = Sessions.current
        if (live != null && !live.session.isClosed) {
            val m = live.session.metrics()
            val wall = System.nanoTime() - cpuBaseWallNs
            val cpu = if (cpuSession === live.session && wall > 0) 100.0 * (m.cpuNanosTotal - cpuBaseNs) / wall else m.cpuPercent
            sb.append((" | GameRewind: recorder CPU %.3f %%, buffer %.1f MB, chunks %d (%.1f MB), entities %d, client thread per tick " +
                "%.3f ms (99 %% %.3f ms, longest %.2f ms, %d ticks), dropped %d")
                .format(cpu, live.session.bufferBytes() / 1e6, m.keyframeChunks, m.keyframeCacheBytes / 1e6, m.keyframeEntities,
                    tickWork.meanNanos() / 1e6, tickWork.quantileNanos(0.99) / 1e6, tickWork.maxNanos() / 1e6,
                    tickWork.count(), m.droppedRecords))
        } else if (Replays.isActive) {
            sb.append(" | GameRewind: replay open")
        } else {
            sb.append(" | GameRewind: buffer off")
        }
        Log.info(sb.toString())
    }

    private fun mb(bytes: Long): Long = if (bytes < 0) -1 else bytes / (1024 * 1024)
}

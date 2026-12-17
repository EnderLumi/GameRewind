package dev.gamerewind

import dev.gamerewind.core.Log
import dev.gamerewind.detect.GameDetector
import dev.gamerewind.detect.GameInfo
import dev.gamerewind.detect.RuleSet
import dev.gamerewind.detect.ServerRules
import dev.gamerewind.ui.GameRewindConfig
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.client.Minecraft
import net.minecraft.scoreboard.team.Team
import org.polyfrost.oneconfig.api.event.v1.events.HypixelLocationEvent
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/**
 * Game detection for the live connection (M6, spec 7): feeds a [GameDetector] with what the game decoded anyway
 * (chat, titles, sidebar, world changes – mixin on the network handler – and the Hypixel location from OneConfig)
 * and turns games into recordings ([Sessions.startGameRecording]). Purely passive: nothing is sent, no commands.
 * Never active in a replay. Client thread, except [onConnect]/[onDisconnect]/[onHypixelLocation].
 *
 * Rules: `config/gamerewind/rules.json` if the user wrote one, otherwise the shipped rules (also written to
 * `config/gamerewind/rules.default.json` as an example); plus one file per server in `config/gamerewind/servers/`
 * (0.9.4, added in front – a server there replaces a shipped one of the same name). Debug log:
 * `logs/gamerewind-detect.log` (setting).
 */
object Detection {
    private var live: Sessions.Live? = null
    private var detector: GameDetector? = null
    private var rules: ServerRules? = null
    private var ticks = 0
    private var sidebar: Set<String> = emptySet()
    private val debugLines = StringBuilder()
    private val time: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss.SSS")

    private val configDir: Path get() = FabricLoader.getInstance().configDir.resolve("gamerewind")
    private val debugFile: Path get() = FabricLoader.getInstance().gameDir.resolve("logs").resolve("gamerewind-detect.log")

    /** Netty thread: a new live connection (its recording buffer runs). */
    fun onConnect(live: Sessions.Live) {
        Minecraft.getInstance().executeTask { start(live) }
    }

    /** Netty thread: the connection closed (the session finishes a running recording itself). */
    fun onDisconnect(live: Sessions.Live) {
        Minecraft.getInstance().executeTask {
            if (this.live !== live) return@executeTask
            detector?.disconnect(System.currentTimeMillis())
            debug("disconnected")
            flushDebug()
            this.live = null
            detector = null
            rules = null
        }
    }

    /** OneConfig event (any thread): Hypixel's Mod API told where we are now. */
    fun onHypixelLocation(event: HypixelLocationEvent) {
        val loc = event.location
        // read here, while the packet is there (getters on an empty location would ask Hypixel again)
        val location = GameDetector.HypixelLocation(
            loc.serverName.orElse(null),
            loc.serverType.map { it.name() }.orElse(null),
            loc.lobbyName.orElse(null),
            loc.mode.orElse(null),
            loc.mapName.orElse(null),
        )
        Minecraft.getInstance().executeTask {
            if (!active()) return@executeTask
            detector?.hypixel(location, System.currentTimeMillis())
        }
    }

    private fun start(live: Sessions.Live) {
        if (Sessions.current !== live) return
        detector?.disconnect(System.currentTimeMillis())
        flushDebug()
        this.live = live
        val set = loadRules()
        val server = if (live.info.singleplayer) null else set.forAddress(live.info.server)
        rules = server
        val fallback = if (server == null && !live.info.singleplayer && GameRewindConfig.recordEveryWorld)
            GameDetector.Fallback.EVERY_WORLD else GameDetector.Fallback.NONE
        detector = GameDetector(server?.forPlayer(live.info.playerName), fallback, listener(live)) { debug("→ $it") }
        sidebar = emptySet()
        Log.info("Game detection for ${live.info.server}: " + (server?.name ?: "no rules") +
            (if (fallback == GameDetector.Fallback.EVERY_WORLD) " (every world is a recording)" else ""))
        if (GameRewindConfig.detectDebug) {
            debug("=== connected to ${live.info.server} as ${live.info.playerName}; rules: ${server?.name ?: "none"}")
        }
    }

    private fun listener(live: Sessions.Live) = object : GameDetector.Listener {
        override fun gameStarted(info: GameInfo, cause: String) {
            if (!enabledFor(rules)) {
                debug("(not recorded: automatic recording is switched off for this server)")
                return
            }
            Sessions.startGameRecording(live, info, cause)
        }

        override fun gameEnded(info: GameInfo, reason: String) = Sessions.stopGameRecording(live, info, reason)

        override fun gameCancelled(info: GameInfo, reason: String) = Sessions.cancelGameRecording(live, info, reason)

        override fun marker(type: String, label: String) = Sessions.marker(live, type, label)
    }

    /** Settings: automatic recording on, and on for this server. */
    private fun enabledFor(server: ServerRules?): Boolean {
        if (!GameRewindConfig.autoRecordGames) return false
        return when (server?.name) {
            "Hypixel" -> GameRewindConfig.recordHypixel
            "Minemen Club" -> GameRewindConfig.recordMinemen
            else -> true // own rules, or "every world" on other servers
        }
    }

    private fun active(): Boolean {
        val l = live ?: return false
        return Sessions.current === l && !Replays.isActive
    }

    // ------------------------------------------------------------------ input (client thread, from the mixin)

    @JvmStatic
    fun chat(raw: String, type: Byte) {
        if (!active()) return
        val actionBar = type.toInt() == 2
        val t0 = System.nanoTime()
        if (GameRewindConfig.detectDebug) debug((if (actionBar) "actionbar: " else "chat: ") + oneLine(raw))
        detector?.chat(raw, actionBar, System.currentTimeMillis())
        Health.chatWork(System.nanoTime() - t0)
    }

    @JvmStatic
    fun title(raw: String, subtitle: Boolean) {
        if (!active()) return
        val t0 = System.nanoTime()
        if (GameRewindConfig.detectDebug) debug((if (subtitle) "subtitle: " else "title: ") + oneLine(raw))
        detector?.title(raw, subtitle, System.currentTimeMillis())
        Health.chatWork(System.nanoTime() - t0)
    }

    @JvmStatic
    fun worldChange(what: String) {
        if (!active()) return
        debug("world change ($what)")
        detector?.worldChange(System.currentTimeMillis())
    }

    /** End of every client tick. */
    fun tick() {
        val d = detector ?: return
        if (!active()) return
        d.tick(System.currentTimeMillis())
        if (++ticks % 20 != 0) return
        if (GameRewindConfig.detectDebug || rules?.uses(dev.gamerewind.detect.DetectSource.SIDEBAR) == true) checkSidebar(d)
        flushDebug()
    }

    /** Lines of the sidebar scoreboard that are new since the last look (once a second). */
    private fun checkSidebar(d: GameDetector) {
        val world = Minecraft.getInstance().world ?: return
        val board = world.scoreboard
        val objective = board.getDisplayObjective(1)
        val lines = LinkedHashSet<String>()
        if (objective != null) {
            lines.add(objective.displayName)
            for (score in board.getScores(objective)) {
                if (score.owner.startsWith("#")) continue
                lines.add(Team.getMemberDisplayName(board.getTeamOfMember(score.owner), score.owner))
            }
        }
        if (lines == sidebar) return
        val now = System.currentTimeMillis()
        for (line in lines) {
            if (line in sidebar) continue
            if (GameRewindConfig.detectDebug) debug("sidebar: " + oneLine(line))
            d.sidebar(line, now)
        }
        sidebar = lines
    }

    // ------------------------------------------------------------------ rules and debug log

    private fun loadRules(): RuleSet {
        val defaults = RuleSet.defaultJson()
        val own = configDir.resolve("rules.json")
        val serversDir = configDir.resolve("servers")
        GameRewind.io.execute { // an up-to-date example next to the user's file
            try {
                Files.createDirectories(serversDir)
                Files.writeString(configDir.resolve("rules.default.json"), defaults, StandardCharsets.UTF_8)
            } catch (e: Exception) {
                Log.warn("Could not write rules.default.json", e)
            }
        }
        val base = try {
            if (Files.isRegularFile(own)) RuleSet.parse(Files.readString(own, StandardCharsets.UTF_8)) else RuleSet.parse(defaults)
        } catch (e: Exception) {
            Log.warn("Could not read $own – using the shipped rules", e)
            RuleSet.parse(defaults)
        }
        for (p in base.problems()) Log.warn("Detection rules: $p")
        if (Files.isRegularFile(own)) Log.info("Detection rules from $own (${base.servers().size} servers)")
        val added = ArrayList<RuleSet>()
        try {
            if (Files.isDirectory(serversDir)) {
                Files.list(serversDir).use { files ->
                    for (file in files.filter { it.fileName.toString().endsWith(".json") }.sorted().toList()) {
                        val set = RuleSet.parse(Files.readString(file, StandardCharsets.UTF_8))
                        for (p in set.problems()) Log.warn("Detection rules (${file.fileName}): $p")
                        if (set.servers().isNotEmpty()) {
                            Log.info("Detection rules from ${file.fileName}: " + set.servers().joinToString { it.name() })
                        }
                        added.add(set)
                    }
                }
            }
        } catch (e: Exception) {
            Log.warn("Could not read the server rules in $serversDir", e)
        }
        if (added.isEmpty()) return base
        val set = RuleSet.merge(added, base)
        for (p in set.problems()) Log.warn("Detection rules: $p")
        return set
    }

    private fun oneLine(s: String) = GameDetector.plain(s).replace("\n", " ⏎ ")

    private fun debug(line: String) {
        if (!GameRewindConfig.detectDebug) return
        debugLines.append(LocalTime.now().format(time)).append("  ").append(line).append('\n')
        if (debugLines.length > 64 * 1024) flushDebug()
    }

    /** Hands the collected debug lines to the IO thread (once a second, at the end of a connection). */
    private fun flushDebug() {
        if (debugLines.isEmpty()) return
        val text = debugLines.toString()
        debugLines.setLength(0)
        val file = debugFile
        GameRewind.io.execute {
            try {
                Files.createDirectories(file.parent)
                if (Files.isRegularFile(file) && Files.size(file) > 20L * 1024 * 1024) { // keep it small enough to send
                    Files.move(file, file.resolveSibling("gamerewind-detect.old.log"), StandardCopyOption.REPLACE_EXISTING)
                }
                Files.writeString(file, text, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND)
            } catch (e: Exception) {
                Log.warn("Could not write the detection log", e)
            }
        }
    }
}

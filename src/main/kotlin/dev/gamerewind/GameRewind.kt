package dev.gamerewind

import dev.gamerewind.core.Log
import dev.gamerewind.mc.PacketIds
import dev.gamerewind.record.IoWorker
import dev.gamerewind.ui.GAMEREWIND_CONFIG_ID
import dev.gamerewind.ui.GameRewindConfig
import dev.gamerewind.ui.PerformanceHud
import dev.gamerewind.ui.PerformanceOverlaySync
import dev.gamerewind.ui.ReplayHud
import dev.gamerewind.ui.ClipButtonHud
import dev.gamerewind.ui.RecordButtonHud
import dev.gamerewind.ui.LibraryButtonHud
import net.fabricmc.api.ClientModInitializer
import net.fabricmc.loader.api.FabricLoader
import org.apache.logging.log4j.LogManager
import org.polyfrost.oneconfig.api.event.v1.EventManager
import net.hypixel.modapi.HypixelModAPI
import net.hypixel.modapi.packet.impl.clientbound.event.ClientboundLocationPacket
import org.polyfrost.oneconfig.api.event.v1.events.HypixelLocationEvent
import org.polyfrost.oneconfig.api.event.v1.events.TickEvent
import org.polyfrost.oneconfig.api.hud.v1.HudManager

/** Entry point (Fabric/Ornithe "client" entrypoint, loaded through Fabric Language Kotlin). */
object GameRewind : ClientModInitializer {
    const val MOD_ID: String = "gamerewind"
    private val LOGGER = LogManager.getLogger("GameRewind")

    /** The single background thread for all file work (recordings, clips, checks, repairs). */
    val io: IoWorker by lazy { IoWorker("GameRewind-IO") }
    private var clientTicks = 0

    val version: String by lazy {
        FabricLoader.getInstance().getModContainer(MOD_ID).map { it.metadata.version.friendlyString }.orElse("?")
    }

    override fun onInitializeClient() {
        Log.install(object : Log.Sink {
            override fun info(msg: String) = LOGGER.info(msg)
            override fun warn(msg: String, t: Throwable?) = if (t == null) LOGGER.warn(msg) else LOGGER.warn(msg, t)
            override fun error(msg: String, t: Throwable?) = if (t == null) LOGGER.error(msg) else LOGGER.error(msg, t)
        })
        LOGGER.info("GameRewind $version is starting (milestone M9: polish, sounds of far players, performance report)")
        // every step is isolated: a problem in GameRewind must never stop the game from starting
        step("packet id check") { PacketIds.verify() }
        step("config") { GameRewindConfig.preload() }
        step("HUDs") {
            HudManager.registerLater(GAMEREWIND_CONFIG_ID) { PerformanceHud() }
            HudManager.registerLater(GAMEREWIND_CONFIG_ID) { ReplayHud() }
            HudManager.registerLater(GAMEREWIND_CONFIG_ID) { ClipButtonHud() }
            HudManager.registerLater(GAMEREWIND_CONFIG_ID) { RecordButtonHud() }
            HudManager.registerLater(GAMEREWIND_CONFIG_ID) { LibraryButtonHud() }
        }
        step("tick hooks") {
            EventManager.register(TickEvent.Start::class.java, Runnable {
                Health.onTick()
                Replays.onTickStart()
            })
            EventManager.register(TickEvent.End::class.java, Runnable {
                Replays.onTickEnd()
                val t0 = System.nanoTime()
                Sessions.onClientTick()
                Detection.tick()
                Health.tickWork(System.nanoTime() - t0)
                try {
                    Exports.onClientTick()
                } catch (t: Throwable) {
                    LOGGER.error("Export queue failed", t)
                }
                if (++clientTicks % 5 == 0) PerformanceOverlaySync.tick()
            })
        }
        step("game detection") {
            EventManager.register(HypixelLocationEvent::class.java, java.util.function.Consumer { Detection.onHypixelLocation(it) })
            // Hypixel sends the location only to mods that asked for it once (Mod API event, sent by the Mod API
            // itself when you join Hypixel – no requests, no commands). OneConfig does not ask for it itself.
            HypixelModAPI.getInstance().subscribeToEventPacket(ClientboundLocationPacket::class.java)
        }
        step("recovery") { Library.recoverUnfinished() }
    }

    private inline fun step(name: String, block: () -> Unit) {
        try {
            block()
        } catch (t: Throwable) {
            LOGGER.error("GameRewind: '$name' failed during startup", t)
        }
    }
}

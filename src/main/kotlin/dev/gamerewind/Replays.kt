package dev.gamerewind

import dev.gamerewind.core.Log
import dev.gamerewind.mc.BlurCompat
import dev.gamerewind.mc.Lwjgl
import dev.gamerewind.mc.ToastMouse
import dev.gamerewind.mc.VideoExport
import dev.gamerewind.mc.screen.RecordedInventoryScreen
import dev.gamerewind.mc.screen.ViewSelectScreen
import dev.gamerewind.mc.screen.ViewerOverlay
import dev.gamerewind.replay.CameraViews
import dev.gamerewind.replay.ReplayPlayer
import dev.gamerewind.replay.ViewerMath
import dev.gamerewind.ui.OtherHuds
import dev.gamerewind.ui.GameRewindConfig
import dev.gamerewind.ui.Lang
import dev.gamerewind.ui.Notify
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.screen.menu.TitleScreen
import net.minecraft.client.gui.screen.menu.multiplayer.ConnectScreen
import net.minecraft.client.gui.screen.menu.multiplayer.MultiplayerScreen
import net.minecraft.client.options.ServerListEntry
import net.minecraft.entity.Entity
import net.minecraft.resource.Identifier
import net.minecraft.server.integrated.IntegratedServer
import java.nio.file.Path
import java.util.UUID
import kotlin.io.path.name

/**
 * Opens and controls the replay viewer (client thread only).
 *
 * If a replay is opened from a world or server, that place is remembered and – after leaving the replay
 * (Esc → Disconnect) – you are put back there: the server is joined again, a singleplayer world is loaded
 * again once the game has finished saving it (setting "Return after the replay", default on).
 */
object Replays {
    @Volatile
    private var player: ReplayPlayer? = null
    private var pendingOpen: Path? = null
    /** The controls of the running replay (part of the HUD, not a screen – see ViewerOverlay). */
    private var overlay: ViewerOverlay? = null
    private var cursorWarned = false
    private var ticks = 0

    /** Where you were before the replay. */
    private sealed interface Origin {
        class Server(val entry: ServerListEntry) : Origin
        class World(val folder: String, val name: String, val server: IntegratedServer?) : Origin
    }

    private var origin: Origin? = null
    private var returning: Origin? = null
    private var returningSince = 0L
    private const val SAVE_WAIT_MS = 20_000L

    @JvmStatic
    val isActive: Boolean get() = player != null

    fun current(): ReplayPlayer? = player

    /** Used by the spectator mixin: is this entity the replay camera? */
    @JvmStatic
    fun isCamera(entity: Any): Boolean = player != null && entity === Minecraft.getInstance().player

    // ------------------------------------------------------------------ views (M5), also asked by the mixins

    /** The body of the player we look through is not drawn. */
    @JvmStatic
    fun isHiddenEntity(entity: Entity): Boolean = player?.views()?.isHidden(entity) == true

    /** A video of the replay is being exported (invisible armor stands are not drawn then, 0.9.7). */
    @JvmStatic
    fun exportingVideo(): Boolean = player != null && VideoExport.running()

    /** In a player view the first-person hand is drawn although the camera is a spectator. */
    @JvmStatic
    fun showsHand(): Boolean = player?.views()?.showsHand() == true

    /** In another player's view: hide what only you saw (chat, titles, sidebar) – setting, default on. */
    @JvmStatic
    fun hidesOwnInfo(): Boolean =
        player?.views()?.kind() == CameraViews.Kind.PLAYER && GameRewindConfig.hideOwnInfo

    // ------------------------------------------------------------------ slow motion (0.9.1), asked by the mixins

    /** This game tick the replay's world stands still: [entity] in [world] is not ticked (not the camera). */
    @JvmStatic
    fun freezesEntity(world: Any, entity: Entity): Boolean {
        val p = player ?: return false
        val mc = Minecraft.getInstance()
        return world === mc.world && entity !== mc.player && p.freezesWorld()
    }

    @JvmStatic
    fun freezesWorld(): Boolean = player?.freezesWorld() == true

    /** Partial tick for the replay's world (particles); Minecraft's unless in slow motion. */
    @JvmStatic
    fun worldPartial(partial: Float): Float = player?.worldPartial(partial) ?: partial

    /** Partial tick to draw [entity] with: the world's, but the camera and the viewed body move with the camera. */
    @JvmStatic
    fun entityPartial(entity: Entity, partial: Float): Float {
        val p = player ?: return partial
        if (!p.slowMotion() || entity === Minecraft.getInstance().player || p.views().isViewed(entity)) return partial
        p.countSlowDraw()
        return p.worldPartial(partial)
    }

    /** Like [entityPartial], for what is drawn around an entity (the hover frame) – not counted. */
    @JvmStatic
    fun framePartial(entity: Entity, partial: Float): Float {
        val p = player ?: return partial
        if (!p.slowMotion() || entity === Minecraft.getInstance().player || p.views().isViewed(entity)) return partial
        return p.worldPartial(partial)
    }

    /** In a replay the first-person hand sways with the camera's interpolated turn (0.9.4, see the mixin). */
    @JvmStatic
    fun smoothHandSway(): Boolean = player != null

    /**
     * First-person eating, bow and the hurt tilt in a player view: the viewed player's pace (Minecraft counts them in
     * whole ticks). The swing is not drawn with it since 0.9.6 – it is set per game tick (`CameraViews.slowSwing`).
     */
    @JvmStatic
    fun handPartial(partial: Float): Float {
        val p = player ?: return partial
        if (!p.slowMotion() || p.views().isFreecam) return partial
        return p.worldPartial(partial)
    }

    /**
     * A sound Minecraft plays for a player in the replay (see Mixin_PlayerEntity): your recorded player in recordings
     * before 0.5.3, other players when the recording does not have it (M9, far players).
     */
    @JvmStatic
    fun playerSound(entity: Entity, name: String?, volume: Float, pitch: Float) {
        if (name.isNullOrEmpty()) return
        player?.playerSound(entity, name, volume, pitch)
    }

    /** A sound Minecraft plays for another entity on the client (Mixin_Entity): arrows hitting blocks (0.9.3). */
    @JvmStatic
    fun entitySound(entity: Entity, name: String?, volume: Float, pitch: Float) {
        if (name.isNullOrEmpty()) return
        player?.entitySound(entity, name, volume, pitch)
    }

    @JvmStatic
    fun viewedSkin(): Identifier? = player?.views()?.skin()

    @JvmStatic
    fun viewedModel(): String? = player?.views()?.model()


    private var otherViewHintShown = false

    fun viewFreecam() {
        if (keysAllowed()) player?.views()?.freecam("Freecam key")
    }

    fun viewSelf() {
        if (keysAllowed()) player?.views()?.self("my-view key")
    }

    /** Switches to another player's view; the first time per game start with a short note about its accuracy. */
    fun viewPlayer(uuid: UUID, name: String, cause: String) {
        val views = player?.views() ?: return
        views.player(uuid, name, cause)
        if (!otherViewHintShown) {
            otherViewHintShown = true
            Notify.info(Lang.t("notify.otherView.title"), Lang.t("notify.otherView.text"))
        }
    }

    /** Export dialog (the "Export" button of the replay controls). */
    fun openExport() {
        if (!keysAllowed()) return
        val p = player ?: return
        Minecraft.getInstance().openScreen(dev.gamerewind.mc.screen.ExportScreen(p, p.file(), null))
    }

    /** View selection (key V / the "View" button). */
    fun openViewSelection() {
        if (!keysAllowed()) return
        val p = player ?: return
        Minecraft.getInstance().openScreen(ViewSelectScreen(p))
    }

    // ------------------------------------------------------------------ controls without a screen (mixins)

    /** Every frame, before the world is drawn: the controls read mouse and keyboard. */
    @JvmStatic
    fun onFrame() {
        val o = overlay ?: return
        val mc = Minecraft.getInstance()
        try { // OneConfig's notifications clickable with the free cursor (0.9.4), also while exporting
            ToastMouse.frame(mc, mc.screen == null && !mc.focused && !o.isCursorHidden)
        } catch (t: Throwable) {
            Log.warn("Notification pointer failed", t)
        }
        if (VideoExport.running()) return // the export decides what the camera does
        try {
            o.onFrame()
        } catch (t: Throwable) {
            Log.error("Replay controls failed", t)
        }
    }

    /** After the HUD was drawn (not with F1). */
    @JvmStatic
    fun renderOverlay(tickDelta: Float) {
        val o = overlay ?: return
        try {
            if (VideoExport.hidesHuds()) { // video: no controls, in a player view with HUD only that HUD
                if (VideoExport.showsPlayerHud()) o.renderForVideo()
                return
            }
            o.render(tickDelta)
        } catch (t: Throwable) {
            Log.error("Drawing the replay controls failed", t)
        }
    }

    /**
     * Minecraft wants to grab the mouse (a click into the game, a screen was closed): in the replay only to look
     * around. Without LWJGL's cursor functions the controls cannot work – then the mouse is grabbed as usual.
     */
    @JvmStatic
    fun blocksMouseLock(): Boolean {
        val o = overlay ?: return false
        if (VideoExport.running()) return true
        if (player == null || !Lwjgl.cursorAvailable()) return false
        return !o.allowsMouseLock()
    }

    /**
     * Minecraft wants to open the pause menu. Not when the window just lost the focus (the replay keeps running
     * like a video); Esc in a player view goes back to the free camera (spec 8.5).
     */
    @JvmStatic
    fun handlePause(): Boolean {
        val p = player ?: return false
        if (VideoExport.running()) return Exports.escape() // Esc twice cancels the export
        if (!Lwjgl.windowActive()) return true
        if (!p.views().isFreecam) {
            p.views().freecam("Esc")
            return true
        }
        return false
    }

    /** E in the replay: your recorded inventory instead of the camera's. */
    @JvmStatic
    fun openRecordedInventory(): Boolean {
        val p = player ?: return false
        Minecraft.getInstance().openScreen(RecordedInventoryScreen(p))
        return true
    }

    /** Client thread, end of every tick. */
    fun onTickEnd() {
        val p = player ?: return
        try {
            p.tickEnd()
        } catch (t: Throwable) {
            Log.error("Replay view failed; back to the free camera", t)
            p.views().freecam("error, see above")
        }
    }

    @JvmOverloads
    fun openLatest(confirmed: Boolean = false) {
        val file = Library.latestRecording()
        if (file == null) {
            Notify.warn(Lang.t("notify.notFound.title"), Lang.t("notify.notFound.text"))
            return
        }
        open(file, confirmed)
    }

    /** [confirmed]: the user already agreed to leave the current world. */
    @JvmOverloads
    fun open(file: Path, confirmed: Boolean = false) {
        val mc = Minecraft.getInstance()
        returning = null // the user decided to watch something instead of going back
        if (player != null) {
            // another replay: leave this one, the new one starts on the next tick; the origin stays
            pendingOpen = file
            leaveWorld(mc)
            return
        }
        if (mc.world != null) {
            val leave = Runnable {
                pendingOpen = file
                origin = originOf(mc)
                leaveWorld(mc)
            }
            // spec 8.1: the viewer only runs without a server connection – ask before leaving
            if (confirmed) leave.run()
            else Notify.actions(
                Lang.t("notify.replay.leave.title"),
                Lang.t("notify.replay.leave.text"),
                Lang.t("notify.action.leaveAndWatch") to leave,
            )
            return
        }
        origin = null // opened from the menu: nothing to go back to
        startNow(mc, file)
    }

    private fun originOf(mc: Minecraft): Origin? = try {
        val server = mc.server
        val entry = mc.currentServerEntry
        when {
            mc.isIntegratedServerRunning && server != null -> Origin.World(server.worldSaveName, server.worldName, server)
            entry != null -> Origin.Server(entry)
            else -> null
        }
    } catch (t: Throwable) {
        Log.warn("Could not remember the world/server before the replay", t)
        null
    }

    private fun leaveWorld(mc: Minecraft) {
        try {
            mc.world?.disconnect()
            mc.setWorld(null)
            mc.openScreen(TitleScreen())
        } catch (t: Throwable) {
            Log.error("Could not leave the world to open a replay", t)
        }
    }

    private fun startNow(mc: Minecraft, file: Path) {
        try {
            val p = ReplayPlayer.start(mc, file)
            player = p
            Exports.resetMarks()
            overlay = ViewerOverlay(mc, p)
            // the replay's own menus: the replay behind them stays sharp too (the controls are no screen at all)
            BlurCompat.exclude(ViewSelectScreen::class.java)
            BlurCompat.exclude(RecordedInventoryScreen::class.java)
            BlurCompat.exclude(dev.gamerewind.mc.screen.ExportScreen::class.java)
            if (!Lwjgl.cursorAvailable() && !cursorWarned) {
                cursorWarned = true
                Log.warn("LWJGL input functions missing: the replay controls cannot be used with the mouse")
            }
            Log.info("Replay opened: ${file.name}")
        } catch (t: Throwable) {
            Log.error("Could not open replay ${file.name}", t)
            Notify.error(Lang.t("notify.replay.openFailed.title"), t.message ?: t.toString())
            replayEnded(mc)
        }
    }

    /** Client thread, start of every tick. */
    fun onTickStart() {
        val mc = Minecraft.getInstance()
        val p = player
        if (p != null) {
            p.setFollowRange(GameRewindConfig.cameraFollowDistance.toDouble())
            p.setFarSounds(GameRewindConfig.farSounds)
            val alive = try {
                p.tick()
            } catch (t: Throwable) {
                Log.error("Replay crashed; closing it", t)
                p.close()
                false
            }
            if (!alive) {
                player = null
                overlay?.release()
                overlay = null
                ToastMouse.reset()
                replayEnded(mc)
            }
        }
        overlay?.let {
            try {
                it.tick()
            } catch (t: Throwable) {
                Log.error("Replay control action failed", t)
            }
        }
        OtherHuds.refresh(player != null) // cheap, every tick: hidden from the first frame of the replay
        if (++ticks % 20 == 0) OtherHuds.update(player != null)
        if (player == null) {
            pendingOpen?.let {
                if (mc.world == null) {
                    pendingOpen = null
                    startNow(mc, it)
                }
            }
        }
        if (player == null && pendingOpen == null) tickReturn(mc)
    }

    /** "Leave replay" button: like Esc → Disconnect (and then back to where you came from). */
    fun leave() {
        val mc = Minecraft.getInstance()
        if (player == null) return
        try {
            mc.world?.disconnect()
            mc.setWorld(null)
            mc.openScreen(TitleScreen())
        } catch (t: Throwable) {
            Log.error("Could not leave the replay", t)
        }
    }

    /** The replay was left (or could not be opened). */
    private fun replayEnded(mc: Minecraft) {
        OtherHuds.update(false)
        if (pendingOpen != null) return // switching to another replay
        val target = origin
        origin = null
        if (target != null && GameRewindConfig.returnAfterReplay && mc.world == null) {
            returning = target
            returningSince = System.currentTimeMillis()
        } else if (mc.world == null && mc.screen == null) {
            mc.openScreen(TitleScreen()) // never leave the game without world and without screen
        }
    }

    private fun tickReturn(mc: Minecraft) {
        val target = returning ?: return
        if (mc.world != null) {
            returning = null // the user went somewhere else meanwhile
            return
        }
        try {
            when (target) {
                is Origin.Server -> {
                    returning = null
                    Log.info("Back to the server ${target.entry.ip} after the replay")
                    mc.openScreen(ConnectScreen(MultiplayerScreen(TitleScreen()), mc, target.entry))
                }
                is Origin.World -> {
                    // the world we left is saved in the background; loading it before that is finished could
                    // make the old save fail ("accessed from another location")
                    val saving = target.server?.let { !it.hasStopped() } ?: false
                    if (saving && System.currentTimeMillis() - returningSince < SAVE_WAIT_MS) return
                    returning = null
                    if (saving) Log.warn("World ${target.folder} still saving after ${SAVE_WAIT_MS / 1000} s; not reloading it")
                    else {
                        Log.info("Back to the world ${target.folder} after the replay")
                        mc.startGame(target.folder, target.name, null)
                    }
                }
            }
        } catch (t: Throwable) {
            returning = null
            Log.error("Could not go back to the world/server after the replay", t)
            if (mc.world == null && mc.screen == null) mc.openScreen(TitleScreen())
        }
    }

    /** Viewer keybinds (OneConfig, also active in screens) only act in the game (the controls are no screen). */
    private fun keysAllowed(): Boolean {
        if (Minecraft.getInstance().screen != null || VideoExport.running()) return false
        lastViewerKeyMs = System.currentTimeMillis()
        return true
    }

    private var lastViewerKeyMs = 0L

    /**
     * A viewer key was just pressed and Minecraft wants to open the chat: the same key is also Minecraft's chat or
     * command key (on German keyboards "-" is Minecraft's "/") – the viewer key wins, no chat.
     */
    @JvmStatic
    fun blocksChatScreen(): Boolean = player != null && System.currentTimeMillis() - lastViewerKeyMs < 250

    /** Jump of the ±5 s buttons and keys (same everywhere, decision 2026-12-09). */
    const val SKIP_US = 5_000_000L

    fun togglePause() {
        if (keysAllowed()) player?.togglePause()
    }

    fun skipForward() = jump { it.seekRelative(SKIP_US) }

    fun skipBack() = jump { it.seekRelative(-SKIP_US) }

    fun tickForward() = jump { it.stepTick(1) }

    fun tickBack() = jump { it.stepTick(-1) }

    fun faster() {
        if (keysAllowed()) player?.let { it.setSpeed(ViewerMath.step(ViewerMath.PLAYBACK_SPEEDS, it.speed(), 1)) }
    }

    fun slower() {
        if (keysAllowed()) player?.let { it.setSpeed(ViewerMath.step(ViewerMath.PLAYBACK_SPEEDS, it.speed(), -1)) }
    }

    private inline fun jump(action: (ReplayPlayer) -> Unit) {
        if (!keysAllowed()) return
        val p = player ?: return
        try {
            action(p)
        } catch (t: Throwable) {
            Log.error("Jump in the replay failed; closing it", t)
            p.close()
        }
    }
}

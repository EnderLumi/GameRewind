package dev.gamerewind.ui

import dev.gamerewind.Library
import dev.gamerewind.Replays
import dev.gamerewind.Sessions
import dev.gamerewind.core.Log
import dev.gamerewind.mixin.ScreenAccessor
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.screen.Screen
import net.minecraft.client.gui.screen.menu.GameMenuScreen
import net.minecraft.client.gui.widget.ButtonWidget

/**
 * GameRewind controls in the pause (Esc) menu:
 * - OneClient's own pause menu: three movable OneConfig HUD widgets ([PauseHuds]).
 * - Vanilla pause menu: three plain buttons on the left side (added by `Mixin_GameMenuScreen`).
 * The vanilla menu is recognised by its own "Back to Game" button; any other pause screen counts as OneClient's.
 */
object PauseMenus {
    enum class Kind { NONE, VANILLA, ONECLIENT }

    private const val BACK_TO_GAME = 4
    private const val DISCONNECT = 1
    const val ID_CLIP = 7101
    const val ID_RECORD = 7102
    const val ID_LIBRARY = 7103
    private val logged = HashSet<String>()

    fun kind(): Kind {
        val mc = Minecraft.getInstance()
        val screen = mc.screen ?: return Kind.NONE
        if (mc.world == null) return Kind.NONE
        val kind = when {
            screen is GameMenuScreen && hasVanillaButtons(screen) -> Kind.VANILLA
            screen is GameMenuScreen -> Kind.ONECLIENT
            screen.javaClass.name.contains("pause", ignoreCase = true) -> Kind.ONECLIENT
            else -> Kind.NONE
        }
        if (kind != Kind.NONE && logged.add(screen.javaClass.name)) {
            Log.info("Pause screen ${screen.javaClass.name} detected as $kind")
        }
        return kind
    }

    private fun hasVanillaButtons(screen: Screen): Boolean =
        (screen as ScreenAccessor).`gamerewind$getButtons`().any { it.id == BACK_TO_GAME && it.visible }

    // ------------------------------------------------------------------ vanilla buttons (called by the mixin)

    @JvmStatic
    fun addVanillaButtons(screen: Screen, buttons: MutableList<ButtonWidget>) {
        if (buttons.none { it.id == BACK_TO_GAME }) return // not the vanilla layout
        if (Replays.isActive) {
            // in the viewer "Disconnect" leaves the replay (and goes back to the world/server you came from)
            buttons.firstOrNull { it.id == DISCONNECT }?.message =
                Lang.t(if (GameRewindConfig.returnAfterReplay) "pause.leaveReplay.back" else "pause.leaveReplay")
        }
        val x = 8
        val w = 150
        var y = screen.height / 4 + 8
        buttons.add(ButtonWidget(ID_CLIP, x, y, w, 20, clipLabel()))
        y += 24
        buttons.add(ButtonWidget(ID_RECORD, x, y, w, 20, recordLabel()))
        y += 24
        buttons.add(ButtonWidget(ID_LIBRARY, x, y, w, 20, Lang.t("pause.library")))
        updateVanillaButtons(buttons)
    }

    @JvmStatic
    fun updateVanillaButtons(buttons: List<ButtonWidget>) {
        for (b in buttons) {
            when (b.id) {
                ID_CLIP -> {
                    b.message = clipLabel()
                    b.active = Sessions.isLive
                }
                ID_RECORD -> {
                    b.message = recordLabel()
                    b.active = Sessions.isLive
                }
            }
        }
    }

    /** Returns true if the click was ours. */
    @JvmStatic
    fun onVanillaButton(id: Int): Boolean = when (id) {
        ID_CLIP -> { clip(); true }
        ID_RECORD -> { record(); true }
        ID_LIBRARY -> { library(); true }
        else -> false
    }

    // ------------------------------------------------------------------ shared labels and actions

    fun clipLabel(): String = Lang.t("pause.clip", GameRewindConfig.clipLengthSeconds.toInt())

    fun recordLabel(): String {
        val s = Sessions.recordingSeconds()
        return if (s < 0) Lang.t("pause.record.start")
        else Lang.t("pause.record.stop", "%02d:%02d:%02d".format(s / 3600, (s / 60) % 60, s % 60))
    }

    fun clip() = Sessions.saveClip()

    fun record() = Sessions.toggleRecording()

    fun library() = Library.openOverview()
}

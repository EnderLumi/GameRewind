package dev.gamerewind.ui

import dev.gamerewind.Sessions
import org.polyfrost.oneconfig.api.hud.v1.Hud
import org.polyfrost.oneconfig.api.hud.v1.TextHud
import org.polyfrost.oneconfig.api.hud.v1.clickRegion

/**
 * A clickable text widget that is only visible in OneClient's pause menu (like its weather widget).
 * Movable and stylable in the HUD editor like every OneConfig HUD.
 */
abstract class PauseButtonHud(id: String, title: String, private val defaultX: Float, private val defaultY: Float) :
    TextHud(id, title, Hud.Category.INFO, "") {

    /** Text to show, or null to hide the widget right now. */
    protected abstract fun label(): String?

    protected abstract fun onClick()

    override fun getText(): String = label() ?: ""

    override fun update(): Boolean {
        val changed = super.update()
        val scale = effectiveScale
        if (scale > 0f && shouldShow()) {
            clickRegion("button", 0f, 0f, scaledWidth / scale, scaledHeight / scale, anyScreen = true) { onClick() }
        }
        return changed
    }

    override fun shouldShow(): Boolean = PauseMenus.kind() == PauseMenus.Kind.ONECLIENT && label() != null

    override fun defaultPosition(): Pair<Float, Float> = defaultX to defaultY

    override fun showByDefault(): Boolean = true

    override fun multipleInstancesAllowed(): Boolean = false
}

class ClipButtonHud : PauseButtonHud("gamerewind_pause_clip.yml", Lang.t("hud.pause.clip.title"), 10f, 60f) {
    override fun label(): String? = if (Sessions.isLive) "✂ " + PauseMenus.clipLabel() else null
    override fun onClick() = PauseMenus.clip()
}

class RecordButtonHud : PauseButtonHud("gamerewind_pause_record.yml", Lang.t("hud.pause.record.title"), 10f, 80f) {
    override fun label(): String? =
        if (!Sessions.isLive) null else (if (Sessions.isRecording) "■ " else "● ") + PauseMenus.recordLabel()
    override fun onClick() = PauseMenus.record()
}

class LibraryButtonHud : PauseButtonHud("gamerewind_pause_library.yml", Lang.t("hud.pause.library.title"), 10f, 100f) {
    override fun label(): String = "▶ " + Lang.t("pause.library")
    override fun onClick() = PauseMenus.library()
}

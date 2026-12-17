package dev.gamerewind.ui

import dev.gamerewind.Replays
import dev.gamerewind.mc.screen.ViewerOverlay
import org.polyfrost.oneconfig.api.hud.v1.Hud
import org.polyfrost.oneconfig.api.hud.v1.TextHud

/**
 * Small OneConfig HUD shown only in a replay: the current view (Freecam, My view or the player's name).
 * The viewer's controls themselves are drawn by ViewerOverlay. This HUD also owns the temporary hiding of other
 * HUDs ([OtherHuds]), so it has to stay visible while the replay's menus (views, inventory) are open.
 */
class ReplayHud : TextHud("gamerewind_replay.yml", Lang.t("hud.replay.title"), Hud.Category.INFO, "") {
    override fun updateFrequency(): Long = 250_000_000L

    override fun getText(): String {
        val p = Replays.current() ?: return ""
        return Lang.t("hud.replay.view", ViewerOverlay.viewName(p))
    }

    override fun update(): Boolean {
        if (Replays.isActive && !showInScreens) showInScreens = true
        return super.update()
    }

    override fun shouldShow(): Boolean = Replays.isActive

    override fun showByDefault(): Boolean = true

    override fun multipleInstancesAllowed(): Boolean = false
}

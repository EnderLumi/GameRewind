package dev.gamerewind.ui

import dev.gamerewind.core.Log
import org.polyfrost.oneconfig.api.hud.v1.HudManager
import org.polyfrost.oneconfig.api.hud.v1.Hud
import org.polyfrost.oneconfig.api.hud.v1.suppress

/**
 * Hides the other OneClient HUDs (keystrokes, CPS, …) while a replay is open – they would show your live
 * inputs, not the recorded ones (spec 9.1). Two ways, both temporary and never changing your HUD settings:
 * OneConfig's `isSuppressed` answers "yes" during a replay (Mixin_HudManager, 0.6.1), and OneConfig's own
 * suppression owned by GameRewind's replay HUD (works only while that HUD is in the layout and shown). Setting
 * "Show other HUDs in the replay" (default off) switches this off.
 */
object OtherHuds {
    private val suppressed = HashMap<String, AutoCloseable>()
    private var failed = false
    private var ownerMissingLogged = false

    /** Read by [dev.gamerewind.mixin.Mixin_HudManager] while OneConfig draws (client thread). */
    @Volatile
    private var hiding = false

    /** True for every HUD that is not GameRewind's while a replay is open and other HUDs are hidden. */
    @JvmStatic
    fun hides(hud: Hud?): Boolean =
        hud != null && (dev.gamerewind.mc.VideoExport.hidesHuds() || hiding && !hud.javaClass.name.startsWith("dev.gamerewind."))

    /** Client thread, every tick. */
    fun refresh(replayOpen: Boolean) {
        hiding = replayOpen && !GameRewindConfig.showOtherHuds
    }

    /** Client thread, about once per second (new HUDs may be added any time). */
    fun update(replayOpen: Boolean) {
        refresh(replayOpen)
        if (!replayOpen) ownerMissingLogged = false
        if (failed) return
        try {
            if (!replayOpen || GameRewindConfig.showOtherHuds) {
                release()
                return
            }
            val owner = HudManager.getHudsOfType(ReplayHud::class.java).firstOrNull()
            if (owner == null) {
                if (!ownerMissingLogged) {
                    ownerMissingLogged = true
                    Log.info("GameRewind's replay HUD is not in the HUD layout – other HUDs are hidden through the isSuppressed hook only")
                }
                return
            }
            for (hud: Hud in ArrayList(HudManager.activeInstances)) {
                if (hud.javaClass.name.startsWith("dev.gamerewind.")) continue
                val id = hud.id
                if (id.isNullOrEmpty() || suppressed.containsKey(id)) continue
                suppressed[id] = owner.suppress(id, "GameRewind replay")
            }
        } catch (t: Throwable) {
            failed = true
            release()
            Log.warn("Could not hide other HUDs during the replay (OneConfig changed?)", t)
        }
    }

    private fun release() {
        if (suppressed.isEmpty()) return
        for (s in suppressed.values) runCatching { s.close() }
        suppressed.clear()
    }
}

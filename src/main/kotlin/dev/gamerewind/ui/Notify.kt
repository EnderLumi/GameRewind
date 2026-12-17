package dev.gamerewind.ui

import dev.gamerewind.core.Log
import net.minecraft.client.Minecraft
import org.polyfrost.oneconfig.api.notifications.v1.NotificationAction
import org.polyfrost.oneconfig.api.notifications.v1.NotificationType
import org.polyfrost.oneconfig.api.notifications.v1.Notifications

/** OneConfig notifications, always posted from the client thread (callers may be on any thread). */
object Notify {
    fun info(title: String, message: String) = send(title, message, NotificationType.INFO)

    fun warn(title: String, message: String) = send(title, message, NotificationType.WARNING)

    fun error(title: String, message: String) = send(title, message, NotificationType.ERROR, 8000L)

    fun success(title: String, message: String, vararg actions: Pair<String, Runnable>) =
        send(title, message, NotificationType.SUCCESS, 6000L, *actions)

    /** A question with buttons (stays 12 s). */
    fun actions(title: String, message: String, vararg actions: Pair<String, Runnable>) =
        send(title, message, NotificationType.INFO, 12000L, *actions)

    /**
     * After a detected game (spec 9.6): the first action is the primary one ("Watch replay"), shown for
     * [millis] (setting "Popup duration").
     */
    fun game(title: String, message: String, millis: Long, vararg actions: Pair<String, Runnable>) =
        send(title, message, NotificationType.SUCCESS, millis, *actions, primaryFirst = true)

    private fun send(title: String, message: String, type: NotificationType, millis: Long = 4000L,
                     vararg actions: Pair<String, Runnable>, primaryFirst: Boolean = false) {
        val task = Runnable {
            try {
                Notifications.send(
                    title,
                    message,
                    type,
                    durationMillis = millis,
                    actions = actions.mapIndexed { i, (label, action) ->
                        NotificationAction(label, primaryFirst && i == 0, action)
                    },
                )
            } catch (t: Throwable) {
                Log.warn("Could not show notification '$title'", t)
            }
        }
        val mc = Minecraft.getInstance()
        if (mc != null && mc.isOnSameThread) task.run() else mc?.executeTask(task)
    }
}

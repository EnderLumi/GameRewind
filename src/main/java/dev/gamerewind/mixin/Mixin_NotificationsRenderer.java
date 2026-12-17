package dev.gamerewind.mixin;

import dev.gamerewind.mc.ToastMouse;
import org.polyfrost.oneconfig.api.platform.v1.ScreenPlatform;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * OneConfig's notifications can be clicked in a replay without a screen (0.9.4, see {@link ToastMouse}): where its
 * renderer asks whether a screen is open – before it looks for the notification under the pointer
 * ({@code handleInput}: hover, {@code hitNow}: the click) – the answer is "yes" while {@link ToastMouse#clickable()}.
 * Both only compare the screen with null. {@code @Pseudo}, {@code require = 0}: if OneConfig changes, notifications
 * just need the chat again (measured in OneConfig 1.11.1's {@code NotificationsRenderer}).
 */
@Pseudo
@Mixin(targets = "org.polyfrost.oneconfig.api.notifications.v1.NotificationsRenderer", remap = false)
public abstract class Mixin_NotificationsRenderer {
    @Redirect(method = {"handleInput", "hitNow$notifications"}, at = @At(value = "INVOKE",
        target = "Lorg/polyfrost/oneconfig/api/platform/v1/ScreenPlatform;current()Ljava/lang/Object;", remap = false),
        remap = false, require = 0)
    private Object gamerewind$screenForToasts(ScreenPlatform platform) {
        Object screen = platform.current();
        if (screen == null && ToastMouse.clickable()) return Boolean.TRUE; // only compared with null
        return screen;
    }
}

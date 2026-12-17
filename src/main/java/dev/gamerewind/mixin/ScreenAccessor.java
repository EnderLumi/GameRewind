package dev.gamerewind.mixin;

import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.List;

/** Read access to a screen's buttons (to tell the vanilla pause menu from OneClient's). */
@Mixin(Screen.class)
public interface ScreenAccessor {
    @Accessor("buttons")
    List<ButtonWidget> gamerewind$getButtons();
}

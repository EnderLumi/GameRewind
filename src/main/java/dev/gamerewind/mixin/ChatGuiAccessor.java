package dev.gamerewind.mixin;

import net.minecraft.client.gui.ChatMessage;
import net.minecraft.client.gui.chat.ChatGui;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.List;

/** The chat lines Minecraft draws (hidden in other players' views, 0.5.4). */
@Mixin(ChatGui.class)
public interface ChatGuiAccessor {
    @Accessor("trimmedMessages")
    List<ChatMessage> gamerewind$trimmedMessages();
}

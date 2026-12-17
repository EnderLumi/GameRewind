package dev.gamerewind.mixin;

import dev.gamerewind.Detection;
import net.minecraft.client.Minecraft;
import net.minecraft.client.network.handler.ClientPlayNetworkHandler;
import net.minecraft.network.packet.s2c.play.ChatMessageS2CPacket;
import net.minecraft.network.packet.s2c.play.LoginS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerRespawnS2CPacket;
import net.minecraft.network.packet.s2c.play.TitlesS2CPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Game detection (M6, spec 7.3) reads what the game decodes anyway: chat, titles and world changes – right after
 * Minecraft moved the packet onto the client thread ({@code PacketUtils.ensureOnSameThread}), before it is shown.
 * Nothing is changed or sent. In a replay {@link Detection} ignores everything (no live connection).
 */
@Mixin(ClientPlayNetworkHandler.class)
public abstract class Mixin_ClientPlayNetworkHandler {
    private static final String ON_THREAD =
        "Lnet/minecraft/network/PacketUtils;ensureOnSameThread(Lnet/minecraft/network/packet/Packet;Lnet/minecraft/network/handler/PacketHandler;Lnet/minecraft/util/BlockableEventLoop;)V";

    @Inject(method = "handleChatMessage", require = 0, at = @At(value = "INVOKE", target = ON_THREAD, shift = At.Shift.AFTER))
    private void gamerewind$chat(ChatMessageS2CPacket packet, CallbackInfo ci) {
        if (packet.getMessage() != null) Detection.chat(packet.getMessage().getFormattedString(), packet.getType());
    }

    @Inject(method = "handleTitles", require = 0, at = @At(value = "INVOKE", target = ON_THREAD, shift = At.Shift.AFTER))
    private void gamerewind$title(TitlesS2CPacket packet, CallbackInfo ci) {
        if (packet.getText() == null) return;
        if (packet.getType() == TitlesS2CPacket.Type.TITLE) Detection.title(packet.getText().getFormattedString(), false);
        else if (packet.getType() == TitlesS2CPacket.Type.SUBTITLE) Detection.title(packet.getText().getFormattedString(), true);
    }

    @Inject(method = "handleLogin", require = 0, at = @At(value = "INVOKE", target = ON_THREAD, shift = At.Shift.AFTER))
    private void gamerewind$join(LoginS2CPacket packet, CallbackInfo ci) {
        Detection.worldChange("join game");
    }

    @Inject(method = "handlePlayerRespawn", require = 0, at = @At(value = "INVOKE", target = ON_THREAD, shift = At.Shift.AFTER))
    private void gamerewind$respawn(PlayerRespawnS2CPacket packet, CallbackInfo ci) {
        var player = Minecraft.getInstance().player;
        if (player == null || packet.getDimension() != player.dimension) Detection.worldChange("respawn into dimension " + packet.getDimension());
    }
}

package dev.gamerewind.mixin;

import dev.gamerewind.Sessions;
import io.netty.channel.Channel;
import net.minecraft.network.Connection;
import net.minecraft.network.NetworkProtocol;
import net.minecraft.network.PacketFlow;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The only hook into the network code: when the client connection switches to PLAY (right after login,
 * on the Netty thread), GameRewind adds its read-only capture handler to the pipeline.
 */
@Mixin(Connection.class)
public abstract class Mixin_Connection {
    @Shadow
    private Channel channel;

    @Shadow
    @Final
    private PacketFlow flow;

    @Shadow
    public abstract boolean isLocal();

    @Inject(method = "setProtocol", at = @At("TAIL"))
    private void gamerewind$onSetProtocol(NetworkProtocol protocol, CallbackInfo ci) {
        if (protocol == NetworkProtocol.PLAY && flow == PacketFlow.CLIENTBOUND && channel != null) {
            Sessions.onPlayStarted(channel, isLocal());
        }
    }
}

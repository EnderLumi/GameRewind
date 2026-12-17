package dev.gamerewind.mc;

import dev.gamerewind.capture.SpscByteRing;
import dev.gamerewind.core.Log;
import dev.gamerewind.format.RecordType;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import net.minecraft.network.NetworkProtocol;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.PacketFlow;
import net.minecraft.network.packet.Packet;

import java.nio.ByteBuffer;

/**
 * Netty handler that copies every incoming PLAY packet into the network ring (spec 4.2).
 *
 * <p>Remote servers: sits right before {@code "decoder"}, so it sees the raw packet bytes after decryption,
 * frame splitting and decompression, but before decoding. It only copies (one memcpy into off-heap memory,
 * no allocation, reader index untouched) and always passes the message on unchanged and immediately.
 *
 * <p>Singleplayer / LAN host (integrated server): the local channel carries packet objects, which are
 * encoded here (needed for testing in singleplayer; the main path are remote servers).
 *
 * <p>It never sends anything and never delays or reorders the live connection (Hypixel rules, spec 2.3).
 */
public final class CaptureHandler extends ChannelInboundHandlerAdapter {
    public static final String NAME = "gamerewind_capture";
    /** KeepAlive and Disconnect are not recorded (spec 4.2); IDs checked at startup by {@link PacketIds}. */
    private static final int KEEP_ALIVE = 0x00;
    private static final int DISCONNECT = 0x40;

    private final SpscByteRing ring;
    private final Runnable onClosed;
    private ByteBuf encodeBuf;
    private PacketByteBuf encodeWriter;
    private volatile boolean active = true;
    private boolean errorLogged;
    private long errors;

    public CaptureHandler(SpscByteRing ring, Runnable onClosed) {
        this.ring = ring;
        this.onClosed = onClosed;
    }

    @Override
    public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
        if (active) {
            try {
                if (msg instanceof ByteBuf buf) {
                    captureBytes(buf);
                } else if (msg instanceof Packet<?> packet) {
                    captureObject(packet);
                }
            } catch (Throwable t) {
                errors++;
                if (!errorLogged) {
                    errorLogged = true;
                    Log.warn("Could not capture a packet (recording continues, connection unaffected)", t);
                }
            }
        }
        ctx.fireChannelRead(msg);
    }

    private void captureBytes(ByteBuf buf) {
        int start = buf.readerIndex();
        int n = buf.readableBytes();
        if (n <= 0) return;
        int id = peekVarInt(buf, start, n);
        if (id == KEEP_ALIVE || id == DISCONNECT) return;
        int i = ring.claim(n, RecordType.MC_PACKET, (byte) 0, System.nanoTime());
        if (i < 0) return; // ring full: dropped and counted, never block
        ByteBuffer view = ring.producerBuffer();
        view.limit(i + n);
        view.position(i);
        buf.getBytes(start, view);
        ring.commit();
    }

    private void captureObject(Packet<?> packet) throws Exception {
        Integer id = NetworkProtocol.PLAY.getPacketId(PacketFlow.CLIENTBOUND, packet);
        if (id == null || id == KEEP_ALIVE || id == DISCONNECT) return;
        if (encodeBuf == null) {
            encodeBuf = Unpooled.buffer(4096);
            encodeWriter = new PacketByteBuf(encodeBuf);
        }
        encodeBuf.clear();
        encodeWriter.writeVarInt(id);
        packet.write(encodeWriter);
        captureBytes(encodeBuf);
    }

    private static int peekVarInt(ByteBuf buf, int index, int len) {
        int value = 0;
        for (int k = 0; k < 5 && k < len; k++) {
            byte b = buf.getByte(index + k);
            value |= (b & 0x7F) << (7 * k);
            if ((b & 0x80) == 0) return value;
        }
        return -1;
    }

    @Override
    public void channelInactive(ChannelHandlerContext ctx) throws Exception {
        stop();
        super.channelInactive(ctx);
    }

    @Override
    public void handlerRemoved(ChannelHandlerContext ctx) throws Exception {
        stop();
        super.handlerRemoved(ctx);
    }

    private void stop() {
        if (!active) return;
        active = false;
        if (encodeBuf != null) encodeBuf.release();
        try {
            onClosed.run();
        } catch (Throwable t) {
            Log.error("Error while closing the recording session", t);
        }
    }

    public long errors() {
        return errors;
    }
}

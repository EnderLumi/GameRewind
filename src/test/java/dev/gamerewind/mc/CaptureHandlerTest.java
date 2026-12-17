package dev.gamerewind.mc;

import dev.gamerewind.format.DeflateCodec;
import dev.gamerewind.record.DiskSpool;
import dev.gamerewind.record.IoWorker;
import dev.gamerewind.record.RecorderSettings;
import dev.gamerewind.record.RecordingSession;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.network.NetworkProtocol;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.PacketFlow;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.s2c.play.ChatMessageS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityMoveS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityVelocityS2CPacket;
import net.minecraft.network.packet.s2c.play.KeepAliveS2CPacket;
import net.minecraft.network.packet.s2c.play.WorldTimeS2CPacket;
import net.minecraft.text.LiteralText;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Runs the real capture path with real Minecraft packet classes: Netty handler → ring → recorder →
 * file → verifier (which decodes every packet with Minecraft's own code).
 */
class CaptureHandlerTest {
    private static ByteBuf encode(Packet<?> p) throws Exception {
        ByteBuf buf = Unpooled.buffer();
        PacketByteBuf pb = new PacketByteBuf(buf);
        pb.writeVarInt(NetworkProtocol.PLAY.getPacketId(PacketFlow.CLIENTBOUND, p));
        p.write(pb);
        return buf;
    }

    private static Packet<?> sample(int i) {
        return switch (i % 4) {
            case 0 -> new ChatMessageS2CPacket(new LiteralText("Nachricht " + i + " äöü"));
            case 1 -> new EntityMoveS2CPacket.PositionAndAngles(i, (byte) 1, (byte) -2, (byte) 3, (byte) 40, (byte) 50, true);
            case 2 -> new EntityVelocityS2CPacket(i, 0.5, -0.25, 1.0);
            default -> new WorldTimeS2CPacket(1000L + i, 6000L, true);
        };
    }

    @Test
    void capturesRemoteBytesAndLocalObjectsUnchanged() throws Exception {
        Path target = Files.createTempDirectory("capture").resolve("capture.grw");
        try (IoWorker io = new IoWorker("t-io")) {
            RecordingSession.Settings settings = new RecordingSession.Settings(1 << 20, 1 << 16, 64L << 20,
                30_000_000L, new RecorderSettings(200_000, 1 << 20, 1_000_000, 200_000, 4096, 2_000_000_000L));
            RecordingSession session = new RecordingSession(settings, new DeflateCodec(1), io);
            session.startRecording(target);
            AtomicBoolean closed = new AtomicBoolean();
            EmbeddedChannel ch = new EmbeddedChannel(new CaptureHandler(session.networkRing(), () -> closed.set(true)));

            int expected = 0;
            for (int i = 0; i < 400; i++) {
                if (i % 50 == 0) {
                    ByteBuf ka = encode(new KeepAliveS2CPacket(i));
                    assertTrue(ch.writeInbound(ka));
                    assertSame(ka, ch.readInbound(), "keep-alive passes through, but is not recorded");
                }
                if (i % 2 == 0) {
                    ByteBuf buf = encode(sample(i));
                    int reader = buf.readerIndex();
                    int readable = buf.readableBytes();
                    assertTrue(ch.writeInbound(buf));
                    Object out = ch.readInbound();
                    assertSame(buf, out, "the very same ByteBuf must be passed on");
                    assertEquals(reader, buf.readerIndex(), "reader index untouched");
                    assertEquals(readable, buf.readableBytes());
                    buf.release();
                } else {
                    Packet<?> p = sample(i);
                    assertTrue(ch.writeInbound(p));
                    assertSame(p, ch.readInbound(), "local packet objects pass through unchanged");
                }
                expected++;
            }

            CountDownLatch done = new CountDownLatch(1);
            AtomicReference<DiskSpool.Result> result = new AtomicReference<>();
            Thread.sleep(150); // past the recorder's ordering lag
            session.stopRecording(stats -> "{}".getBytes(), r -> {
                result.set(r);
                done.countDown();
            });
            assertTrue(done.await(10, TimeUnit.SECONDS));
            assertTrue(result.get().ok(), String.valueOf(result.get()));

            RecordingVerifier.Report report = RecordingVerifier.verify(target);
            assertEquals(expected, report.packets(), report.toText());
            assertEquals(0, report.failures(), report.toText());
            assertTrue(report.ok(), report.toText());
            assertEquals(4, report.perPacket().size(), "chat, move, velocity, time (no keep-alive)");

            ch.finish(); // closes the channel and runs Netty's pending tasks (channelInactive)
            assertTrue(closed.get(), "closing the channel ends the session");
            session.close(stats -> new byte[0], r -> { });
        }
    }
}

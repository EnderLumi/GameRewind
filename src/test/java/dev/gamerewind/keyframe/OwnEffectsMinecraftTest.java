package dev.gamerewind.keyframe;

import dev.gamerewind.format.RecordType;
import dev.gamerewind.replay.SoundPerspective;
import io.netty.buffer.Unpooled;
import net.minecraft.network.NetworkProtocol;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.PacketFlow;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.s2c.play.BlockMiningProgressS2CPacket;
import net.minecraft.network.packet.s2c.play.SoundEventS2CPacket;
import net.minecraft.network.packet.s2c.play.WorldEventS2CPacket;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;

import static org.junit.jupiter.api.Assertions.*;

/** Own effects are written as ordinary Minecraft packets (OWN_EFFECT records); they must read back exactly. */
class OwnEffectsMinecraftTest {
    private static byte[] write(Packet<?> p) throws Exception {
        PacketByteBuf b = new PacketByteBuf(Unpooled.buffer());
        b.writeVarInt(NetworkProtocol.PLAY.getPacketId(PacketFlow.CLIENTBOUND, p));
        p.write(b);
        byte[] out = new byte[b.readableBytes()];
        b.readBytes(out);
        return out;
    }

    private static Packet<?> read(byte[] bytes) throws Exception {
        PacketByteBuf b = new PacketByteBuf(Unpooled.wrappedBuffer(bytes));
        Packet<?> p = NetworkProtocol.PLAY.createPacket(PacketFlow.CLIENTBOUND, b.readVarInt());
        p.read(b);
        assertEquals(0, b.readableBytes());
        return p;
    }

    @Test
    void ownSoundWorldEventAndCracksRoundTrip() throws Exception {
        byte[] sound = write(new SoundEventS2CPacket("step.grass", 10.5, 64, -3.25, 0.15f, 1f));
        assertEquals(0x29, sound[0]);
        assertEquals("step.grass", SoundPerspective.soundName(sound));
        SoundEventS2CPacket s = (SoundEventS2CPacket) read(sound);
        assertEquals("step.grass", s.getSound());
        assertEquals(10.5, s.getX(), 0.125);
        assertEquals(-3.25, s.getZ(), 0.125);

        byte[] brk = write(new WorldEventS2CPacket(2001, new BlockPos(1, 70, -5), 35, false));
        WorldEventS2CPacket w = (WorldEventS2CPacket) read(brk);
        assertEquals(2001, w.getEvent());
        assertEquals(new BlockPos(1, 70, -5), w.getPos());
        assertEquals(35, w.getData());

        byte[] crack = write(new BlockMiningProgressS2CPacket(77, new BlockPos(1, 70, -5), 4));
        BlockMiningProgressS2CPacket c = (BlockMiningProgressS2CPacket) read(crack);
        assertEquals(77, c.getPlayerId());
        assertEquals(4, c.getProgress());
    }

    @Test
    void ownEffectRecordsAreKnownButNotPartOfTheWorldState() {
        assertTrue(RecordType.isKnown(RecordType.OWN_EFFECT));
        WorldState s = new WorldState();
        byte[] join = Pk.joinGame(1, 0);
        s.accept(RecordType.MC_PACKET, 0, ByteBuffer.wrap(join), 0, join.length);
        byte[] snd = {0x29, 1, 'a', 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0};
        s.accept(RecordType.OWN_EFFECT, 1, ByteBuffer.wrap(snd), 0, snd.length);
        assertEquals(0, s.parseErrors());
    }
}

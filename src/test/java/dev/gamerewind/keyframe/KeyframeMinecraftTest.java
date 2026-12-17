package dev.gamerewind.keyframe;

import dev.gamerewind.format.RecordType;
import io.netty.buffer.Unpooled;
import net.minecraft.network.NetworkProtocol;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.PacketFlow;
import net.minecraft.network.packet.Packet;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Every packet a keyframe contains must be readable by Minecraft's own decoder, without leftover bytes.
 * (The same check runs offline against real recordings, see ARCHITECTURE.md "Keyframes".)
 */
class KeyframeMinecraftTest {
    /** NBT compound {@code {id:"Skull", Rot:3b, display:{Name:"Sword"}}}. */
    private static byte[] nbt() {
        Wr w = new Wr().u8(10).i16(0);
        w.u8(8).i16(2).bytes("id".getBytes()).i16(5).bytes("Skull".getBytes());
        w.u8(1).i16(3).bytes("Rot".getBytes()).u8(3);
        w.u8(10).i16(7).bytes("display".getBytes());
        w.u8(8).i16(4).bytes("Name".getBytes()).i16(5).bytes("Sword".getBytes());
        w.u8(0);
        w.u8(0);
        return Pk.bytes(w);
    }

    @Test
    void everyKeyframePacketDecodesWithMinecraft() throws Exception {
        WorldState s = new WorldState();
        long[] t = {0};
        java.util.function.Consumer<byte[]> feed = p -> {
            t[0] += 1000;
            s.accept(RecordType.MC_PACKET, t[0], ByteBuffer.wrap(p), 0, p.length);
        };
        feed.accept(Pk.joinGame(9, 0));
        feed.accept(Pk.bytes(Pk.w(0x05).i64(Proto.pos(1, 64, 1))));
        feed.accept(Pk.timeUpdate(5, 6));
        feed.accept(Pk.bytes(Pk.w(0x2B).u8(1).f32(0)));
        feed.accept(Pk.bytes(Pk.w(0x2B).u8(7).f32(0.5f)));
        feed.accept(Pk.bytes(Pk.w(0x2B).u8(8).f32(0.25f)));
        feed.accept(Pk.borderLerp(200, 100, 60_000));
        feed.accept(Pk.bytes(Pk.w(0x39).u8(6).f32(0.05f).f32(0.1f)));
        feed.accept(Pk.bytes(Pk.w(0x06).f32(17).varInt(18).f32(2)));
        feed.accept(Pk.bytes(Pk.w(0x1F).f32(0.5f).varInt(3).varInt(40)));
        feed.accept(Pk.bytes(Pk.w(0x09).u8(4)));
        Wr items = Pk.w(0x30).u8(0).i16(45);
        for (int i = 0; i < 45; i++) {
            if (i == 36) items.i16(276).u8(1).i16(0).bytes(nbt());
            else items.i16(-1);
        }
        feed.accept(Pk.bytes(items));
        feed.accept(Pk.bytes(Pk.w(0x2F).u8(0).i16(37).i16(1).u8(64).i16(0).u8(0)));
        feed.accept(Pk.tabAdd(1, 1, "Alice"));
        feed.accept(Pk.tabAdd(2, 2, "Npc"));
        feed.accept(Pk.bytes(Pk.w(0x38).varInt(3).varInt(1).i64(1).i64(1).bool(true).string("{\"text\":\"A\"}")));
        feed.accept(Pk.bytes(Pk.w(0x47).string("{\"text\":\"head\"}").string("{\"text\":\"foot\"}")));
        feed.accept(Pk.objective("side", 0, "Side"));
        feed.accept(Pk.score("Alice", "side", 7));
        feed.accept(Pk.display(1, "side"));
        feed.accept(Pk.teamCreate("red", "§c", "Alice"));
        feed.accept(Pk.map(4, 0, 0, 16, 16, (byte) 5));

        feed.accept(Pk.chunk(0, 0, 0b101, (byte) 0));
        feed.accept(Pk.bulk(1, 1, 2, 2));
        feed.accept(Pk.blockChange(3, 10, 3, 1));
        feed.accept(Pk.sign(4, 10, 4, "Hello"));
        feed.accept(Pk.bytes(Pk.w(0x35).i64(Proto.pos(5, 10, 5)).u8(4).bytes(nbt())));
        byte[] partial = new byte[8192 + 2048 + 2048];
        feed.accept(Pk.bytes(Pk.w(0x21).i32(0).i32(0).bool(false).i16(0b100).varInt(partial.length).bytes(partial)));

        feed.accept(Pk.spawnPlayer(10, 1, 1, 32, 64, 32));
        feed.accept(Pk.spawnPlayer(11, 2, 2, 0, 64, 0));
        feed.accept(Pk.tabRemove(2, 2));
        feed.accept(Pk.spawnMob(12, 54, 0, 0, 0, Pk.meta(Pk.metaByte(0, 0), Pk.metaString(2, "Zed"))));
        feed.accept(Pk.spawnObject(13, 0, 0, 0));
        Wr itemMeta = new Wr().u8(5 << 5 | 10).i16(264).u8(2).i16(0).bytes(nbt()).u8(0x7F);
        feed.accept(Pk.metadata(13, Pk.bytes(itemMeta)));
        feed.accept(Pk.bytes(Pk.w(0x0E).varInt(14).u8(60).i32(0).i32(0).i32(0).u8(0).u8(0).i32(0)));
        feed.accept(Pk.bytes(Pk.w(0x12).varInt(14).i16(100).i16(0).i16(-100)));
        feed.accept(Pk.bytes(Pk.w(0x10).varInt(15).string("Kebab").i64(Proto.pos(8, 65, 8)).u8(2)));
        feed.accept(Pk.bytes(Pk.w(0x11).varInt(16).i32(0).i32(0).i32(0).i16(7)));
        feed.accept(Pk.bytes(Pk.w(0x04).varInt(10).i16(0).i16(276).u8(1).i16(0).bytes(nbt())));
        feed.accept(Pk.effect(10, 1, 1, 200));
        feed.accept(Pk.properties(12, "generic.maxHealth", 20));
        feed.accept(Pk.headLook(10, 40));
        feed.accept(Pk.attach(10, 12, false));
        feed.accept(Pk.attach(12, 10, true));
        feed.accept(Pk.bytes(Pk.w(0x0A).varInt(11).i64(Proto.pos(0, 64, 0))));
        feed.accept(Pk.position(1, 65, 1));
        byte[] cam = Pk.selfCamera(1.5, 65, 1.5);
        s.accept(RecordType.SELF_CAMERA, t[0] + 1, ByteBuffer.wrap(cam), 0, cam.length);
        assertEquals(0, s.parseErrors());

        TreeSet<Integer> ids = new TreeSet<>();
        int[] count = {0};
        s.writeKeyframe(t[0] + 5_000_000, (type, d, off, len) -> {
            if (type != RecordType.MC_PACKET) return;
            byte[] b = Arrays.copyOfRange(d, off, off + len);
            PacketByteBuf buf = new PacketByteBuf(Unpooled.wrappedBuffer(b));
            int id = buf.readVarInt();
            try {
                Packet<?> p = NetworkProtocol.PLAY.createPacket(PacketFlow.CLIENTBOUND, id);
                assertNotNull(p, "known packet id " + id);
                p.read(buf);
            } catch (Exception e) {
                throw new AssertionError("Minecraft cannot read keyframe packet 0x" + Integer.toHexString(id), e);
            }
            assertEquals(0, buf.readableBytes(), "leftover bytes in 0x" + Integer.toHexString(id));
            ids.add(id);
            count[0]++;
        });
        // everything the state keeps shows up
        for (int id : new int[] {0x01, 0x03, 0x04, 0x05, 0x06, 0x08, 0x09, 0x0A, 0x0C, 0x0E, 0x0F, 0x10, 0x11, 0x12,
            0x19, 0x1B, 0x1C, 0x1D, 0x1F, 0x20, 0x21, 0x22, 0x26, 0x2B, 0x2F, 0x30, 0x33, 0x34, 0x35, 0x38, 0x39, 0x3B,
            0x3C, 0x3D, 0x3E, 0x44, 0x47}) {
            assertTrue(ids.contains(id), "keyframe contains 0x" + Integer.toHexString(id));
        }
        assertTrue(count[0] > 40);
    }

    @Test
    void protocolIdsMatchMinecraftsRegistry() throws Exception {
        // a few spot checks by class name: the registry of the running game decides
        assertEquals("WorldChunkS2CPacket", name(Proto.CHUNK_DATA));
        assertEquals("WorldChunksS2CPacket", name(Proto.MAP_CHUNK_BULK));
        assertEquals("PlayerInfoS2CPacket", name(Proto.PLAYER_LIST_ITEM));
        assertEquals("AddPlayerS2CPacket", name(Proto.SPAWN_PLAYER));
        assertEquals("AddMobS2CPacket", name(Proto.SPAWN_MOB));
        for (int id : Proto.ALL) assertNotNull(NetworkProtocol.PLAY.createPacket(PacketFlow.CLIENTBOUND, id));
    }

    private static String name(int id) throws Exception {
        return NetworkProtocol.PLAY.createPacket(PacketFlow.CLIENTBOUND, id).getClass().getSimpleName();
    }
}

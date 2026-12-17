package dev.gamerewind.keyframe;

import dev.gamerewind.replay.PlaybackFilter;
import io.netty.buffer.Unpooled;
import net.minecraft.network.NetworkProtocol;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.PacketFlow;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.s2c.play.BlockMiningProgressS2CPacket;
import net.minecraft.network.packet.s2c.play.DifficultyS2CPacket;
import net.minecraft.network.packet.s2c.play.GameEventS2CPacket;
import net.minecraft.network.packet.s2c.play.LoginS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerInfoS2CPacket;
import net.minecraft.network.packet.s2c.play.RemoveEntitiesS2CPacket;
import net.minecraft.network.packet.s2c.play.TitlesS2CPacket;
import net.minecraft.network.packet.s2c.play.WorldChunkS2CPacket;
import net.minecraft.network.packet.s2c.play.WorldChunksS2CPacket;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** The packets the replay makes itself (jumping back in place) must be read by Minecraft exactly as meant. */
class ResetPacketsMinecraftTest {
    private static Packet<?> read(byte[] b) throws Exception {
        PacketByteBuf buf = new PacketByteBuf(Unpooled.wrappedBuffer(b));
        int id = buf.readVarInt();
        Packet<?> p = NetworkProtocol.PLAY.createPacket(PacketFlow.CLIENTBOUND, id);
        assertNotNull(p, "known packet id " + id);
        p.read(buf);
        assertEquals(0, buf.readableBytes(), "leftover bytes in 0x" + Integer.toHexString(id));
        return p;
    }

    @Test
    void resetPacketsDecode() throws Exception {
        RemoveEntitiesS2CPacket destroy = (RemoveEntitiesS2CPacket) read(ResetPackets.destroyEntities(
            new int[] {5, 300, -1789}));
        assertArrayEquals(new Object[] {5, 300, -1789}, java.util.Arrays.stream(destroy.getIds()).boxed().toArray());

        UUID a = UUID.randomUUID(), b = new UUID(1, 2);
        PlayerInfoS2CPacket tab = (PlayerInfoS2CPacket) read(ResetPackets.tabRemove(List.of(a, b)));
        assertEquals(PlayerInfoS2CPacket.Action.REMOVE_PLAYER, tab.getAction());
        assertEquals(a, tab.getEntries().get(0).getProfile().getId());
        assertEquals(b, tab.getEntries().get(1).getProfile().getId());

        GameEventS2CPacket rain = (GameEventS2CPacket) read(ResetPackets.gameState(7, 0));
        assertEquals(7, rain.getEvent());
        assertEquals(0f, rain.getData(), 0);

        read(ResetPackets.defaultWorldBorder());
        assertEquals(TitlesS2CPacket.Type.CLEAR, ((TitlesS2CPacket) read(ResetPackets.clearTitle())).getType());
        assertEquals(2, ((DifficultyS2CPacket) read(ResetPackets.difficulty(2))).getDifficulty().getId());

        byte[] crack = ResetPackets.clearBlockBreaking(42);
        BlockMiningProgressS2CPacket mining = (BlockMiningProgressS2CPacket) read(crack);
        assertEquals(42, mining.getPlayerId());
        assertTrue(mining.getProgress() < 0 || mining.getProgress() > 9, "removes the cracks");
        assertEquals(42, ResetPackets.blockBreakerId(crack));
        assertEquals(Integer.MIN_VALUE, ResetPackets.blockBreakerId(Pk.timeUpdate(1, 1)));
    }

    @Test
    void chunkPacketsMadeForJumpingDecode() throws Exception {
        WorldChunkS2CPacket unload = (WorldChunkS2CPacket) read(ChunkTouch.unloadPacket(-3, 7));
        assertEquals(-3, unload.getChunkX());
        assertEquals(7, unload.getChunkZ());
        assertTrue(unload.isFull());
        assertEquals(0, unload.getSections()); // = unload for the 1.8 client

        byte[] bulk = Pk.bulk(1, 2, -7, 9);
        WorldChunksS2CPacket one = (WorldChunksS2CPacket) read(ChunkTouch.filterBulk(bulk,
            k -> k == ChunkTouch.key(-7, 9)));
        assertEquals(1, one.getChunkCount());
        assertEquals(-7, one.getChunkX(0));
        assertEquals(9, one.getChunkZ(0));
        assertEquals(Proto.chunkDataLength(1, true, true), one.getData(0).length);
    }

    @Test
    void joinGameKeepsHardcoreAndNamesItsWorld() throws Exception {
        // entity 9, survival + hardcore bit, the end, hard, 20 players, "flat"
        byte[] join = Pk.bytes(Pk.w(0x01).i32(9).u8(0x08).u8(1).u8(3).u8(20).string("FLAT").bool(true));
        assertEquals("1/flat/hardcore", PlaybackFilter.joinWorldKey(join, 1));
        assertEquals(9, PlaybackFilter.patchJoinGame(join, 1));
        LoginS2CPacket login = (LoginS2CPacket) read(join);
        assertTrue(login.getHardcore());
        assertEquals(3, login.getGameMode().getId()); // spectator camera
        assertEquals(PlaybackFilter.CAMERA_ENTITY_ID, login.getEntityId());
        assertFalse(login.getReducedDebugInfo());

        byte[] normal = Pk.joinGame(9, 0);
        assertEquals("0/default", PlaybackFilter.joinWorldKey(normal, 1));
        byte[] respawn = Pk.bytes(Pk.w(0x07).i32(-1).u8(2).u8(0).string("default"));
        assertEquals("-1/default/hardcore", PlaybackFilter.respawnWorldKey(respawn, 1, true));
        assertTrue(PlaybackFilter.isHardcoreKey("-1/default/hardcore"));
        assertFalse(PlaybackFilter.isHardcoreKey("0/default"));
    }
}

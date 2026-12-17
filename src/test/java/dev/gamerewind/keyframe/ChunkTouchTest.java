package dev.gamerewind.keyframe;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ChunkTouchTest {
    /** Records what a packet does as "c x,z" / "l x,z" / "u x,z". */
    private static List<String> scan(byte[] packet) {
        List<String> out = new ArrayList<>();
        ChunkTouch.scan(packet, 0, packet.length, new ChunkTouch.Sink() {
            @Override
            public void changed(int cx, int cz) {
                out.add("c " + cx + "," + cz);
            }

            @Override
            public void loaded(int cx, int cz) {
                out.add("l " + cx + "," + cz);
            }

            @Override
            public void unloaded(int cx, int cz) {
                out.add("u " + cx + "," + cz);
            }
        });
        return out;
    }

    @Test
    void chunkDataLoadsAndUnloads() {
        assertEquals(List.of("c 3,-4", "l 3,-4"), scan(Pk.chunk(3, -4, 1, (byte) 1)));
        assertEquals(List.of("c 3,-4", "u 3,-4"), scan(Pk.unloadChunk(3, -4)));
        assertEquals(List.of("c 3,-4", "u 3,-4"), scan(ChunkTouch.unloadPacket(3, -4)));
    }

    @Test
    void bulkLoadsEveryChunk() {
        assertEquals(List.of("c 1,2", "l 1,2", "c -7,9", "l -7,9"), scan(Pk.bulk(1, 2, -7, 9)));
    }

    @Test
    void blockPacketsTouchTheirChunk() {
        assertEquals(List.of("c -1,2"), scan(Pk.blockChange(-1, 64, 40, 1)));
        assertEquals(List.of("c 0,-1"), scan(Pk.blockChange(15, 64, -16, 1)));
        assertEquals(List.of("c 6,6"), scan(Pk.sign(100, 70, 100, "hi")));
        byte[] multi = Pk.bytes(Pk.w(0x22).i32(-3).i32(5).varInt(1).i16(0).varInt(1));
        assertEquals(List.of("c -3,5"), scan(multi));
        byte[] blockEntity = Pk.bytes(Pk.w(0x35).i64(Proto.pos(-17, 10, 31)).u8(1).u8(0));
        assertEquals(List.of("c -2,1"), scan(blockEntity));
        byte[] chestLid = Pk.bytes(Pk.w(0x24).i64(Proto.pos(-17, 10, 31)).u8(1).u8(1).varInt(54));
        assertEquals(List.of("c -2,1"), scan(chestLid));
    }

    @Test
    void explosionTouchesEveryChunkItDestroysBlocksIn() {
        // centre (15.5, 64, 0.5), blocks at x 15, 16 (chunk 0, 1) and z -1 (chunk -1)
        byte[] p = Pk.bytes(Pk.w(0x27).f32(15.5f).f32(64).f32(0.5f).f32(4).i32(3)
            .u8(0).u8(0).u8(0).u8(1).u8(0).u8(0).u8(1).u8(0).u8(-1).f32(0).f32(0).f32(0));
        assertEquals(List.of("c 0,0", "c 1,0", "c 1,-1"), scan(p));
    }

    @Test
    void otherAndBrokenPacketsAreIgnored() {
        assertEquals(List.of(), scan(Pk.timeUpdate(1, 2)));
        byte[] cut = Pk.blockChange(1, 2, 3, 4);
        List<String> out = new ArrayList<>();
        ChunkTouch.scan(cut, 0, 4, (x, z) -> out.add("c")); // id + 3 of 8 position bytes
        assertEquals(List.of(), out);
        assertTrue(ChunkTouch.mayTouch(0x21) && ChunkTouch.mayTouch(0x27) && !ChunkTouch.mayTouch(0x03));
    }

    @Test
    void keyRoundTripsNegativeCoordinates() {
        long k = ChunkTouch.key(-5, -1_000_000);
        assertEquals(-5, ChunkTouch.keyX(k));
        assertEquals(-1_000_000, ChunkTouch.keyZ(k));
        assertTrue(ChunkTouch.key(1, -1) != ChunkTouch.key(-1, 1));
    }

    @Test
    void filterBulkKeepsOnlyTheChosenChunksWithTheirData() {
        byte[] bulk = Pk.bulk(1, 2, -7, 9);
        assertSame(bulk, ChunkTouch.filterBulk(bulk, k -> true));
        assertNull(ChunkTouch.filterBulk(bulk, k -> false));

        byte[] second = ChunkTouch.filterBulk(bulk, k -> k == ChunkTouch.key(-7, 9));
        int len2 = Proto.chunkDataLength(1, true, true);
        Wr want = Pk.w(0x26).bool(true).varInt(1).i32(-7).i32(9).i16(1).bytes(new byte[len2]);
        assertArrayEquals(Pk.bytes(want), second);

        byte[] first = ChunkTouch.filterBulk(bulk, k -> k == ChunkTouch.key(1, 2));
        Wr want1 = Pk.w(0x26).bool(true).varInt(1).i32(1).i32(2).i16(0).bytes(new byte[256]);
        assertArrayEquals(Pk.bytes(want1), first);
        assertEquals(List.of("c 1,2", "l 1,2"), scan(first));
    }

    @Test
    void filterBulkKeepsDistinctDataOfTheKeptChunk() {
        // two chunks with one section each, data of the second marked so a wrong offset is caught
        int len = Proto.chunkDataLength(1, false, true);
        byte[] a = new byte[len], b = new byte[len];
        java.util.Arrays.fill(b, (byte) 7);
        byte[] bulk = Pk.bytes(Pk.w(0x26).bool(false).varInt(2).i32(0).i32(0).i16(1).i32(1).i32(0).i16(1)
            .bytes(a).bytes(b));
        byte[] only = ChunkTouch.filterBulk(bulk, k -> k == ChunkTouch.key(1, 0));
        assertArrayEquals(Pk.bytes(Pk.w(0x26).bool(false).varInt(1).i32(1).i32(0).i16(1).bytes(b)), only);
    }
}

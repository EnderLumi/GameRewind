package dev.gamerewind.keyframe;

import dev.gamerewind.format.RecordType;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class WorldStateTest {
    record Rec(byte type, byte[] b) {
        int id() {
            return type == RecordType.MC_PACKET ? b[0] & 0xFF : -1;
        }

        Rd reader() {
            Rd r = new Rd().set(b);
            r.varInt();
            return r;
        }
    }

    private final WorldState s = new WorldState();
    private long t;

    private void feed(byte[]... packets) {
        for (byte[] p : packets) {
            t += 1000;
            s.accept(RecordType.MC_PACKET, t, ByteBuffer.wrap(p), 0, p.length);
        }
    }

    private List<Rec> keyframe() {
        return keyframe(s, t);
    }

    private static List<Rec> keyframe(WorldState state, long time) {
        List<Rec> out = new ArrayList<>();
        state.writeKeyframe(time, (type, d, off, len) -> out.add(new Rec(type, Arrays.copyOfRange(d, off, off + len))));
        assertEquals(RecordType.KEYFRAME_BEGIN, out.getFirst().type);
        assertEquals(RecordType.KEYFRAME_END, out.getLast().type);
        return out;
    }

    private static List<Rec> packets(List<Rec> kf, int id) {
        return kf.stream().filter(r -> r.id() == id).toList();
    }

    private static int index(List<Rec> kf, int id) {
        for (int i = 0; i < kf.size(); i++) if (kf.get(i).id() == id) return i;
        return -1;
    }

    @Test
    void nothingBeforeJoinGame() {
        assertFalse(s.canWriteKeyframe());
        feed(Pk.timeUpdate(1, 2));
        assertFalse(s.canWriteKeyframe());
        assertThrows(IllegalStateException.class, () -> s.writeKeyframe(0, (a, b, c, d) -> { }));
        feed(Pk.joinGame(7, 0));
        assertTrue(s.canWriteKeyframe());
        assertFalse(s.takeWorldChange(), "the first Join Game is the session start, not a world change");
        List<Rec> kf = keyframe();
        assertEquals(0x01, kf.get(1).id());
        assertEquals(7, kf.get(1).reader().i32());
        assertEquals(0x08, kf.get(kf.size() - 2).id(), "ends with the camera placement");
    }

    @Test
    void entitiesFollowMovesAndKeepTheirState() {
        feed(Pk.joinGame(1, 0));
        byte[] meta = Pk.meta(Pk.metaByte(0, 0), Pk.metaString(2, "Bob"));
        feed(Pk.spawnMob(50, 54, 320, 2048, -320, meta));
        feed(Pk.relMove(50, 32, -1, 5), Pk.relMove(50, 32, 0, 0), Pk.look(50, 100, -20), Pk.headLook(50, 77));
        feed(Pk.metadata(50, Pk.meta(Pk.metaByte(0, 2))));
        feed(Pk.equipment(50, 0, 276), Pk.equipment(50, 4, 310), Pk.equipment(50, 9, 1)); // slot 9 is invalid
        feed(Pk.effect(50, 1, 0, 600), Pk.effect(50, 14, 0, 32767), Pk.effect(50, 2, 1, 100), Pk.removeEffect(50, 2));
        feed(Pk.properties(50, "generic.movementSpeed", 0.3));
        t += 20 * 50_000; // one second later: effects run down by 20 ticks
        List<Rec> kf = keyframe();

        Rec spawn = packets(kf, 0x0F).getFirst();
        Rd r = spawn.reader();
        assertEquals(50, r.varInt());
        assertEquals(54, r.u8());
        assertEquals(320 + 64, r.i32());
        assertEquals(2048 - 1, r.i32());
        assertEquals(-320 + 5, r.i32());
        assertEquals(100, r.u8());       // yaw
        assertEquals(-20, r.i8());       // pitch
        assertEquals(77, r.u8());        // head
        assertEquals(1, r.i16());        // velocity from the spawn
        r.skip(4);
        assertEquals(0, r.u8());         // metadata: index 0 (byte) ...
        assertEquals(2, r.u8());         // ... merged value
        assertEquals(4 << 5 | 2, r.u8());
        assertEquals("Bob", r.string());
        assertEquals(0x7F, r.u8());
        assertEquals(0, r.remaining());

        assertEquals(2, packets(kf, 0x04).size(), "two valid equipment slots");
        List<Rec> effects = packets(kf, 0x1D);
        assertEquals(2, effects.size());
        Rd e1 = effects.get(0).reader();
        e1.varInt();
        assertEquals(1, e1.u8());
        e1.u8();
        assertEquals(600 - 20, e1.varInt(), "duration minus the ticks since it was received");
        Rd e2 = effects.get(1).reader();
        e2.varInt();
        assertEquals(14, e2.u8());
        e2.u8();
        assertEquals(32767, e2.varInt(), "'infinite' effects stay infinite");
        assertEquals(1, packets(kf, 0x20).size());
        assertEquals(-1, index(kf, 0x19), "mobs carry the head rotation in the spawn packet");
    }

    @Test
    void teleportAndDestroy() {
        feed(Pk.joinGame(1, 0));
        feed(Pk.spawnObject(60, 0, 0, 0), Pk.spawnObject(61, 0, 0, 0), Pk.teleport(60, 1000, 2000, 3000));
        feed(Pk.destroy(61));
        List<Rec> spawns = packets(keyframe(), 0x0E);
        assertEquals(1, spawns.size());
        Rd r = spawns.getFirst().reader();
        assertEquals(60, r.varInt());
        r.u8();
        assertEquals(1000, r.i32());
        assertEquals(2000, r.i32());
        assertEquals(3000, r.i32());
        r.skip(2);
        assertEquals(1, r.i32());
        assertEquals(7, r.i16(), "velocity stays in the spawn packet");
    }

    @Test
    void ridingIsOnlyWrittenWhenBothEntitiesExist() {
        feed(Pk.joinGame(1, 0));
        feed(Pk.spawnObject(70, 0, 0, 0), Pk.spawnMob(71, 90, 0, 0, 0, Pk.meta()), Pk.spawnMob(72, 90, 0, 0, 0, Pk.meta()));
        feed(Pk.attach(71, 70, false), Pk.attach(72, 70, false), Pk.attach(72, -1, false));
        List<Rec> kf = keyframe();
        List<Rec> attach = packets(kf, 0x1B);
        assertEquals(1, attach.size());
        assertTrue(index(kf, 0x1B) > index(kf, 0x0F), "riding after the spawns");
        feed(Pk.destroy(70));
        assertEquals(0, packets(keyframe(), 0x1B).size());
    }

    @Test
    void playersNeedATabEntryToSpawn() {
        feed(Pk.joinGame(1, 0));
        // a normal player, an NPC whose entry is removed after spawning, and one that never had an entry
        feed(Pk.tabAdd(1, 1, "Alice"), Pk.spawnPlayer(80, 1, 1, 0, 0, 0));
        feed(Pk.tabAdd(2, 2, "Npc"), Pk.spawnPlayer(81, 2, 2, 0, 0, 0), Pk.tabRemove(2, 2));
        feed(Pk.spawnPlayer(82, 3, 3, 0, 0, 0));
        feed(Pk.tabPing(1, 1, 120));
        List<Rec> kf = keyframe();
        List<Rec> tab = packets(kf, 0x38);
        // full list (Alice), then temporary entry + removal for the NPC
        assertEquals(3, tab.size());
        Rd all = tab.get(0).reader();
        assertEquals(0, all.varInt());
        assertEquals(1, all.varInt());
        all.skip(16);
        assertEquals("Alice", all.string());
        all.varInt();
        all.skipString();
        all.skipString();
        all.bool();
        all.varInt();
        assertEquals(120, all.varInt(), "ping update kept");
        List<Rec> spawns = packets(kf, 0x0C);
        assertEquals(2, spawns.size(), "player 82 never had a tab entry: the client could not spawn it either");
        int npc = kf.indexOf(spawns.get(1));
        assertEquals(tab.get(1), kf.get(npc - 1));
        assertEquals(tab.get(2), kf.get(npc + 1));
        assertArrayEquals(Pk.tabRemove(2, 2), tab.get(2).b);

        // the late tab entry of 82 arrives: from now on it can be spawned
        feed(Pk.tabAdd(3, 3, "Late"));
        assertEquals(3, packets(keyframe(), 0x0C).size());
    }

    @Test
    void scoreboardFollowsTheClientRules() {
        feed(Pk.joinGame(1, 0));
        feed(Pk.objective("side", 0, "First"), Pk.objective("side", 0, "Again"), Pk.display(1, "side"));
        feed(Pk.score("a", "side", 3), Pk.score("b", "side", 5), Pk.score("c", "missing", 9));
        feed(Pk.objective("list", 0, "List"), Pk.display(0, "list"), Pk.objective("list", 1, ""));
        feed(Pk.teamCreate("red", "§c", "a", "b"), Pk.teamCreate("blue", "§9", "c"), Pk.teamAdd("blue", "a"));
        feed(Pk.teamCreate("red", "§4", "x"));            // exists: ignored completely
        feed(Pk.teamRemovePlayers("red", "c", "b"));       // c is not in red: the client stops there
        List<Rec> kf = keyframe();

        List<Rec> objectives = packets(kf, 0x3B);
        assertEquals(1, objectives.size());
        Rd o = objectives.getFirst().reader();
        assertEquals("side", o.string());
        o.u8();
        assertEquals("First", o.string());
        assertEquals(2, packets(kf, 0x3C).size());
        assertEquals(1, packets(kf, 0x3D).size(), "display of the removed objective is gone");
        List<Rec> teams = packets(kf, 0x3E);
        assertEquals(2, teams.size());
        assertEquals(List.of("b"), teamPlayers(teams.get(0)), "a moved to blue; b stays because removal stopped");
        assertEquals(List.of("c", "a"), teamPlayers(teams.get(1)));
    }

    private static List<String> teamPlayers(Rec team) {
        Rd r = team.reader();
        r.skipString();
        assertEquals(0, r.u8());
        r.skipString();
        r.skipString();
        r.skipString();
        r.u8();
        r.skipString();
        r.u8();
        int n = r.varInt();
        List<String> players = new ArrayList<>();
        for (int i = 0; i < n; i++) players.add(r.string());
        return players;
    }

    @Test
    void chunksKeepTheirChangesAndForgetUnloadedOnes() {
        feed(Pk.joinGame(1, 0));
        feed(Pk.chunk(0, 0, 0b11, (byte) 1), Pk.bulk(5, 5, 6, 6), Pk.chunk(9, 9, 1, (byte) 2));
        feed(Pk.blockChange(3, 20, 4, 16), Pk.blockChange(3, 20, 4, 32), Pk.sign(1, 2, 3, "hi"));
        feed(Pk.blockChange(500, 20, 500, 1));   // chunk not loaded: the client ignores it
        feed(Pk.unloadChunk(9, 9));
        List<Rec> kf = keyframe();

        List<Rec> bulks = packets(kf, 0x26);
        assertEquals(1, bulks.size());
        Rd b = bulks.getFirst().reader();
        assertTrue(b.bool());
        assertEquals(3, b.varInt(), "chunk 9,9 was unloaded");
        assertEquals(0, b.i32());
        assertEquals(0, b.i32());
        assertEquals(0b11, b.u16());
        assertEquals(5, b.i32());
        assertEquals(5, b.i32());
        assertEquals(0, b.u16(), "an empty chunk stays loaded (only possible in Map Chunk Bulk)");
        b.skip(10);
        b.skip(Pk.chunkLength(0b11, true) + 256 + Pk.chunkLength(1, true));
        assertEquals(0, b.remaining());

        List<Rec> multi = packets(kf, 0x22);
        assertEquals(1, multi.size());
        Rd m = multi.getFirst().reader();
        assertEquals(0, m.i32());
        assertEquals(0, m.i32());
        assertEquals(1, m.varInt(), "block changes in a row at one position: only the newest stays");
        assertEquals(3 << 12 | 4 << 8 | 20, m.u16());
        assertEquals(32, m.varInt());
        assertEquals(0, m.remaining());
        assertEquals(1, packets(kf, 0x33).size());
        assertTrue(index(kf, 0x33) > index(kf, 0x22), "changes keep their order");
    }

    @Test
    void manyChangesStayBounded() {
        feed(Pk.joinGame(1, 0));
        feed(Pk.chunk(0, 0, 1, (byte) 0));
        for (int i = 0; i < 10_000; i++) feed(Pk.blockChange(i % 4, 10, 0, i), Pk.sign(5, 5, 5, "n" + i));
        List<Rec> kf = keyframe();
        assertEquals(1, packets(kf, 0x33).size(), "only the newest sign text");
        Rd m = packets(kf, 0x22).getFirst().reader();
        m.skip(8);
        assertEquals(4, m.varInt(), "one change per position");
        assertTrue(s.chunkBytes() < Pk.chunkLength(1, true) + 4096, "compaction keeps memory small: " + s.chunkBytes());
    }

    @Test
    void worldChangeClearsTheWorldButNotTabListAndScoreboard() {
        feed(Pk.joinGame(1, 0), Pk.tabAdd(1, 1, "Alice"), Pk.objective("o", 0, "O"));
        feed(Pk.chunk(0, 0, 1, (byte) 0), Pk.spawnMob(5, 54, 0, 0, 0, Pk.meta()), Pk.timeUpdate(10, 20));
        feed(Pk.map(3, 0, 0, 128, 128, (byte) 4), Pk.border(100));
        feed(Pk.respawn(0));
        assertFalse(s.takeWorldChange(), "respawn in the same dimension keeps the world");
        assertEquals(1, s.chunkCount());
        feed(Pk.respawn(-1));
        assertTrue(s.takeWorldChange());
        assertFalse(s.takeWorldChange(), "reported once");
        List<Rec> kf = keyframe();
        assertEquals(0, s.chunkCount());
        assertEquals(0, s.entityCount());
        Rd join = kf.get(1).reader();
        join.skip(5);
        assertEquals(-1, join.i8(), "Join Game carries the new dimension");
        assertEquals(1, packets(kf, 0x38).size());
        assertEquals(1, packets(kf, 0x3B).size());
        for (int id : new int[] {0x03, 0x26, 0x0F, 0x34, 0x44}) assertEquals(-1, index(kf, id), "0x" + id);

        feed(Pk.joinGame(1, 0));
        assertTrue(s.takeWorldChange(), "a second Join Game is a new world");
        assertEquals(-1, index(keyframe(), 0x3B), "...with a new scoreboard");
    }

    @Test
    void timeAndBorderAreAdvancedToTheKeyframe() {
        feed(Pk.joinGame(1, 0), Pk.timeUpdate(1000, 6000), Pk.borderLerp(100, 50, 10_000));
        t += 5_000_000; // 5 s = 100 ticks
        List<Rec> kf = keyframe();
        Rd time = packets(kf, 0x03).getFirst().reader();
        assertEquals(1100, time.i64());
        assertEquals(6100, time.i64());
        Rd border = packets(kf, 0x44).getFirst().reader();
        assertEquals(3, border.varInt());
        border.skip(16);
        assertEquals(75.0, border.f64(), 0.5, "half way");
        assertEquals(50.0, border.f64());
        assertEquals(5000, border.varLong(), 2);

        feed(Pk.timeUpdate(2000, -500)); // daylight cycle stopped
        t += 1_000_000;
        Rd stopped = packets(keyframe(), 0x03).getFirst().reader();
        assertEquals(2020, stopped.i64());
        assertEquals(-500, stopped.i64());
    }

    @Test
    void cameraPlacementPrefersTheCurrentWorld() {
        feed(Pk.joinGame(1, 0), Pk.position(10, 70, 10));
        t += 1000;
        byte[] cam = Pk.selfCamera(11, 71, 11);
        s.accept(RecordType.SELF_CAMERA, t, ByteBuffer.wrap(cam), 0, cam.length);
        assertEquals(11.0, placement(keyframe()), "camera is newer");

        feed(Pk.respawn(-1), Pk.position(-5, 40, -5));
        assertEquals(-5.0, placement(keyframe()), "after a world change the old camera is not used");

        t += 1000;
        byte[] cam2 = Pk.selfCamera(-6, 40, -6);
        s.accept(RecordType.SELF_CAMERA, t, ByteBuffer.wrap(cam2), 0, cam2.length);
        List<Rec> kf = keyframe();
        assertEquals(-6.0, placement(kf));
        assertEquals(RecordType.SELF_CAMERA, kf.get(kf.size() - 3).type, "own camera is part of the keyframe");
    }

    private static double placement(List<Rec> kf) {
        Rec p = kf.get(kf.size() - 2);
        assertEquals(0x08, p.id());
        return p.reader().f64();
    }

    @Test
    void mapsMergePartialUpdates() {
        feed(Pk.joinGame(1, 0), Pk.map(9, 0, 0, 128, 128, (byte) 1), Pk.map(9, 10, 20, 2, 3, (byte) 7));
        Rd m = packets(keyframe(), 0x34).getFirst().reader();
        assertEquals(9, m.varInt());
        m.u8();
        assertEquals(0, m.varInt());
        assertEquals(128, m.u8());
        assertEquals(128, m.u8());
        m.skip(2);
        assertEquals(128 * 128, m.varInt());
        byte[] colors = m.bytes(128 * 128);
        assertEquals(7, colors[10 + 20 * 128]);
        assertEquals(7, colors[11 + 22 * 128]);
        assertEquals(1, colors[12 + 22 * 128]);
    }

    @Test
    void readsPacketsFromLittleEndianRingBuffersAtAnyOffset() {
        // the capture rings use the native byte order (little-endian on PCs); packets are big-endian
        ByteBuffer ring = ByteBuffer.allocateDirect(4096).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        byte[] join = Pk.joinGame(77, 0);
        byte[] spawn = Pk.spawnMob(5, 54, 1000, 2000, 3000, Pk.meta());
        ring.put(100, join);
        ring.put(1000, spawn);
        s.accept(RecordType.MC_PACKET, 1, ring, 100, join.length);
        s.accept(RecordType.MC_PACKET, 2, ring, 1000, spawn.length);
        List<Rec> kf = keyframe();
        assertEquals(77, kf.get(1).reader().i32());
        Rd r = packets(kf, 0x0F).getFirst().reader();
        r.varInt();
        r.u8();
        assertEquals(1000, r.i32());
        assertEquals(0, s.parseErrors());
    }

    @Test
    void damagedPacketsAreCountedAndIgnored() {
        feed(Pk.joinGame(1, 0));
        feed(new byte[] {0x0F, 5}); // truncated spawn
        assertEquals(1, s.parseErrors());
        assertEquals(0, s.entityCount());
        keyframe();
    }

    /** The decisive property: keyframe + stream after it gives exactly the same state as the whole stream. */
    @Test
    void keyframePlusFollowingStreamEqualsFullStream() {
        feed(Pk.joinGame(1, 0), Pk.tabAdd(1, 1, "Alice"), Pk.tabAdd(2, 2, "Npc"));
        feed(Pk.chunk(0, 0, 1, (byte) 3), Pk.bulk(1, 0, 2, 0), Pk.blockChange(1, 1, 1, 5));
        feed(Pk.spawnPlayer(10, 1, 1, 0, 0, 0), Pk.spawnPlayer(11, 2, 2, 32, 0, 0), Pk.tabRemove(2, 2));
        feed(Pk.spawnMob(12, 54, 0, 0, 0, Pk.meta(Pk.metaByte(0, 1))), Pk.effect(12, 1, 0, 600));
        feed(Pk.objective("o", 0, "O"), Pk.score("Alice", "o", 4), Pk.display(1, "o"), Pk.teamCreate("t", "", "Alice"));
        feed(Pk.timeUpdate(100, 200), Pk.border(80), Pk.map(1, 0, 0, 4, 4, (byte) 2), Pk.position(1, 2, 3));
        long t1 = t;
        List<Rec> k1 = keyframe();

        WorldState b = new WorldState();
        for (Rec r : k1) b.accept(r.type, t1, ByteBuffer.wrap(r.b), 0, r.b.length);
        byte[][] after = {
            Pk.relMove(10, 3, 0, 0), Pk.blockChange(2, 2, 2, 9), Pk.metadata(12, Pk.meta(Pk.metaByte(16, 4))),
            Pk.score("Alice", "o", 5), Pk.teamAdd("t", "Bob"), Pk.destroy(11), Pk.timeUpdate(140, 240),
        };
        for (byte[] p : after) {
            t += 1000;
            s.accept(RecordType.MC_PACKET, t, ByteBuffer.wrap(p), 0, p.length);
            b.accept(RecordType.MC_PACKET, t, ByteBuffer.wrap(p), 0, p.length);
        }
        t += 3_000_000;
        List<Rec> fromFull = keyframe(s, t);
        List<Rec> fromKeyframe = keyframe(b, t);
        assertEquals(fromFull.size(), fromKeyframe.size());
        for (int i = 0; i < fromFull.size(); i++) {
            assertEquals(fromFull.get(i).type, fromKeyframe.get(i).type, "record " + i);
            assertArrayEquals(fromFull.get(i).b, fromKeyframe.get(i).b, "record " + i + " id " + fromFull.get(i).id());
        }
        assertEquals(0, b.parseErrors());
    }
}

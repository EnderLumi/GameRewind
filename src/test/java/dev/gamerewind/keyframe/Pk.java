package dev.gamerewind.keyframe;

import java.util.Arrays;

/** Builds protocol-47 packets for tests (same layouts as on the wire). */
final class Pk {
    private Pk() {}

    static Wr w(int id) {
        return new Wr().varInt(id);
    }

    static byte[] bytes(Wr w) {
        return Arrays.copyOf(w.a, w.n);
    }

    static byte[] joinGame(int entityId, int dimension) {
        return bytes(w(0x01).i32(entityId).u8(0).u8(dimension).u8(2).u8(20).string("default").bool(false));
    }

    static byte[] respawn(int dimension) {
        return bytes(w(0x07).i32(dimension).u8(2).u8(0).string("default"));
    }

    /** Metadata entry {@code [type<<5 | index][value]}: byte value. */
    static byte[] metaByte(int index, int value) {
        return new byte[] {(byte) index, (byte) value};
    }

    static byte[] metaString(int index, String value) {
        Wr w = new Wr().u8(4 << 5 | index).string(value);
        return bytes(w);
    }

    static byte[] meta(byte[]... entries) {
        Wr w = new Wr();
        for (byte[] e : entries) w.bytes(e);
        return bytes(w.u8(0x7F));
    }

    static byte[] spawnMob(int id, int type, int x, int y, int z, byte[] meta) {
        return bytes(w(0x0F).varInt(id).u8(type).i32(x).i32(y).i32(z).u8(10).u8(20).u8(30).i16(1).i16(2).i16(3)
            .bytes(meta));
    }

    static byte[] spawnPlayer(int id, long most, long least, int x, int y, int z) {
        return bytes(w(0x0C).varInt(id).i64(most).i64(least).i32(x).i32(y).i32(z).u8(5).u8(6).i16(0)
            .bytes(meta(metaByte(0, 0))));
    }

    /** Spawn object (item = type 2) with data 1, so it carries velocity. */
    static byte[] spawnObject(int id, int x, int y, int z) {
        return bytes(w(0x0E).varInt(id).u8(2).i32(x).i32(y).i32(z).u8(1).u8(2).i32(1).i16(7).i16(8).i16(9));
    }

    static byte[] relMove(int id, int dx, int dy, int dz) {
        return bytes(w(0x15).varInt(id).u8(dx).u8(dy).u8(dz).bool(true));
    }

    static byte[] look(int id, int yaw, int pitch) {
        return bytes(w(0x16).varInt(id).u8(yaw).u8(pitch).bool(true));
    }

    static byte[] teleport(int id, int x, int y, int z) {
        return bytes(w(0x18).varInt(id).i32(x).i32(y).i32(z).u8(0).u8(0).bool(true));
    }

    static byte[] metadata(int id, byte[] meta) {
        return bytes(w(0x1C).varInt(id).bytes(meta));
    }

    /** Equipment with an item stack without NBT. */
    static byte[] equipment(int id, int slot, int item) {
        return bytes(w(0x04).varInt(id).i16(slot).i16(item).u8(1).i16(0).u8(0));
    }

    static byte[] effect(int id, int effect, int amplifier, int duration) {
        return bytes(w(0x1D).varInt(id).u8(effect).u8(amplifier).varInt(duration).bool(false));
    }

    static byte[] removeEffect(int id, int effect) {
        return bytes(w(0x1E).varInt(id).u8(effect));
    }

    static byte[] properties(int id, String key, double value) {
        return bytes(w(0x20).varInt(id).i32(1).string(key).f64(value).varInt(0));
    }

    static byte[] headLook(int id, int yaw) {
        return bytes(w(0x19).varInt(id).u8(yaw));
    }

    static byte[] destroy(int... ids) {
        Wr w = w(0x13).varInt(ids.length);
        for (int id : ids) w.varInt(id);
        return bytes(w);
    }

    static byte[] attach(int rider, int vehicle, boolean leash) {
        return bytes(w(0x1B).i32(rider).i32(vehicle).bool(leash));
    }

    static byte[] tabAdd(long most, long least, String name) {
        return bytes(w(0x38).varInt(0).varInt(1).i64(most).i64(least).string(name)
            .varInt(1).string("textures").string("skin-" + name).bool(false)
            .varInt(0).varInt(50).bool(false));
    }

    static byte[] tabRemove(long most, long least) {
        return bytes(w(0x38).varInt(4).varInt(1).i64(most).i64(least));
    }

    static byte[] tabPing(long most, long least, int ping) {
        return bytes(w(0x38).varInt(2).varInt(1).i64(most).i64(least).varInt(ping));
    }

    static byte[] objective(String name, int mode, String display) {
        Wr w = w(0x3B).string(name).u8(mode);
        if (mode != 1) w.string(display).string("integer");
        return bytes(w);
    }

    static byte[] score(String player, String objective, int value) {
        return bytes(w(0x3C).string(player).u8(0).string(objective).varInt(value));
    }

    static byte[] display(int slot, String objective) {
        return bytes(w(0x3D).u8(slot).string(objective));
    }

    static byte[] teamCreate(String name, String prefix, String... players) {
        Wr w = w(0x3E).string(name).u8(0).string(name).string(prefix).string("").u8(3).string("always").u8(12)
            .varInt(players.length);
        for (String p : players) w.string(p);
        return bytes(w);
    }

    static byte[] teamAdd(String name, String... players) {
        Wr w = w(0x3E).string(name).u8(3).varInt(players.length);
        for (String p : players) w.string(p);
        return bytes(w);
    }

    static byte[] teamRemovePlayers(String name, String... players) {
        Wr w = w(0x3E).string(name).u8(4).varInt(players.length);
        for (String p : players) w.string(p);
        return bytes(w);
    }

    static int chunkLength(int mask, boolean sky) {
        return Proto.chunkDataLength(mask, sky, true);
    }

    /** Full chunk via 0x21; data filled with {@code fill}. */
    static byte[] chunk(int x, int z, int mask, byte fill) {
        byte[] data = new byte[chunkLength(mask, true)];
        Arrays.fill(data, fill);
        return bytes(w(0x21).i32(x).i32(z).bool(true).i16(mask).varInt(data.length).bytes(data));
    }

    static byte[] unloadChunk(int x, int z) {
        return bytes(w(0x21).i32(x).i32(z).bool(true).i16(0).varInt(0));
    }

    /** Map Chunk Bulk with an empty chunk (mask 0 = loaded, no sections) and one with a section. */
    static byte[] bulk(int x1, int z1, int x2, int z2) {
        int len2 = chunkLength(1, true);
        Wr w = w(0x26).bool(true).varInt(2).i32(x1).i32(z1).i16(0).i32(x2).i32(z2).i16(1);
        w.bytes(new byte[256]);
        w.bytes(new byte[len2]);
        return bytes(w);
    }

    static byte[] blockChange(int x, int y, int z, int state) {
        return bytes(w(0x23).i64(Proto.pos(x, y, z)).varInt(state));
    }

    static byte[] sign(int x, int y, int z, String line) {
        return bytes(w(0x33).i64(Proto.pos(x, y, z)).string("\"" + line + "\"").string("\"\"").string("\"\"")
            .string("\"\""));
    }

    static byte[] timeUpdate(long age, long time) {
        return bytes(w(0x03).i64(age).i64(time));
    }

    static byte[] position(double x, double y, double z) {
        return bytes(w(0x08).f64(x).f64(y).f64(z).f32(90).f32(10).u8(0));
    }

    static byte[] selfCamera(double x, double y, double z) {
        java.nio.ByteBuffer b = java.nio.ByteBuffer.allocate(33);
        b.putFloat(45).putFloat(5).putDouble(x).putDouble(y).putDouble(z).put((byte) 1);
        return b.array();
    }

    static byte[] map(int id, int x0, int z0, int columns, int rows, byte color) {
        byte[] data = new byte[columns * rows];
        Arrays.fill(data, color);
        return bytes(w(0x34).varInt(id).u8(0).varInt(0).u8(columns).u8(rows).u8(x0).u8(z0).varInt(data.length)
            .bytes(data));
    }

    static byte[] border(double diameter) {
        return bytes(w(0x44).varInt(0).f64(diameter));
    }

    static byte[] borderLerp(double from, double to, long ms) {
        return bytes(w(0x44).varInt(1).f64(from).f64(to).varLong(ms));
    }
}

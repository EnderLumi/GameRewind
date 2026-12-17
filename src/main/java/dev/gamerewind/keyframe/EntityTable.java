package dev.gamerewind.keyframe;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.TreeMap;

/**
 * All entities the client knows, kept from the packet stream like the client does it: the spawn packet,
 * the exact server position (positions are fixed-point ×32 and relative moves are added, exactly like
 * {@code Entity.serverX} on the client), rotation, merged metadata, equipment, effects, attributes,
 * velocity, riding/leash and beds. Your own player is included because {@code SelfRecorder} writes it as
 * ordinary packets.
 */
final class EntityTable {
    static final byte PLAYER = 0;
    static final byte OBJECT = 1;
    static final byte MOB = 2;
    static final byte PAINTING = 3;
    static final byte XP_ORB = 4;

    private static final int NO_HEAD = Integer.MIN_VALUE;
    private static final int NONE = Integer.MIN_VALUE;

    static final class Effect {
        final int amplifier;
        final int duration;
        final boolean hideParticles;
        final long tick; // absolute replay tick when received, for the remaining duration

        Effect(int amplifier, int duration, boolean hideParticles, long tick) {
            this.amplifier = amplifier;
            this.duration = duration;
            this.hideParticles = hideParticles;
            this.tick = tick;
        }
    }

    static final class E {
        final int id;
        final byte kind;
        final byte[] spawn;   // spawn packet as received (incl. packet id)
        final int posOff;     // index of "int x" in spawn, -1 if the entity has no position fields
        final int metaOff;    // index of the metadata list in spawn (players, mobs), else -1
        final long uuidMost, uuidLeast;
        byte[] profile;       // players: tab list name + properties (skin) when it was spawned
        int x, y, z;
        byte yaw, pitch;
        int headYaw = NO_HEAD;
        boolean hasVelocity;
        short vx, vy, vz;
        final byte[][] meta = new byte[32][];
        final byte[][] equipment = new byte[5][];
        final TreeMap<Integer, Effect> effects = new TreeMap<>();
        final LinkedHashMap<String, byte[]> properties = new LinkedHashMap<>();
        int vehicle = NONE;
        int leashHolder = NONE;
        boolean inBed;
        long bedPos;

        E(int id, byte kind, byte[] spawn, int posOff, int metaOff, long uuidMost, long uuidLeast) {
            this.id = id;
            this.kind = kind;
            this.spawn = spawn;
            this.posOff = posOff;
            this.metaOff = metaOff;
            this.uuidMost = uuidMost;
            this.uuidLeast = uuidLeast;
        }

        boolean hasMeta() {
            for (byte[] m : meta) if (m != null) return true;
            return false;
        }
    }

    private final LinkedHashMap<Integer, E> entities = new LinkedHashMap<>();

    int size() {
        return entities.size();
    }

    void clear() {
        entities.clear();
    }

    E get(int id) {
        return entities.get(id);
    }

    Iterable<E> all() {
        return entities.values();
    }

    private void add(E e) {
        entities.remove(e.id); // the client replaces an entity with the same id; newest goes last
        entities.put(e.id, e);
    }

    // ------------------------------------------------------------------ spawns (reader after the packet id)

    /** 0x0C: {@code VarInt id, UUID, int x,y,z, byte yaw, pitch, short item, metadata}. */
    E spawnPlayer(Rd r, int start, byte[] profile) {
        int id = r.varInt();
        long most = r.i64();
        long least = r.i64();
        int posOff = r.pos() - start;
        r.skip(12 + 2 + 2);
        int metaOff = r.pos() - start;
        E e = new E(id, PLAYER, r.copy(start, r.end()), posOff, metaOff, most, least);
        e.profile = profile;
        readPosition(e, 1, 0);
        readMeta(e, r, metaOff);
        add(e);
        return e;
    }

    /** 0x0E: {@code VarInt id, byte type, int x,y,z, byte pitch, byte yaw, int data, [short vx,vy,vz]}. */
    void spawnObject(Rd r, int start) {
        int id = r.varInt();
        int posOff = r.pos() + 1 - start;
        E e = new E(id, OBJECT, r.copy(start, r.end()), posOff, -1, 0, 0);
        readPosition(e, 0, 1); // pitch comes before yaw here
        int data = readI32(e.spawn, posOff + 14);
        if (data > 0) {
            e.hasVelocity = true;
            e.vx = readI16(e.spawn, posOff + 18);
            e.vy = readI16(e.spawn, posOff + 20);
            e.vz = readI16(e.spawn, posOff + 22);
        }
        add(e);
    }

    /** 0x0F: {@code VarInt id, ubyte type, int x,y,z, byte yaw, pitch, headYaw, short vx,vy,vz, metadata}. */
    void spawnMob(Rd r, int start) {
        int id = r.varInt();
        int posOff = r.pos() + 1 - start;
        int metaOff = posOff + 21;
        E e = new E(id, MOB, r.copy(start, r.end()), posOff, metaOff, 0, 0);
        readPosition(e, 1, 0);
        e.headYaw = e.spawn[posOff + 14];
        e.hasVelocity = true;
        e.vx = readI16(e.spawn, posOff + 15);
        e.vy = readI16(e.spawn, posOff + 17);
        e.vz = readI16(e.spawn, posOff + 19);
        readMeta(e, r, metaOff);
        add(e);
    }

    /** 0x10: paintings never move. */
    void spawnPainting(Rd r, int start) {
        int id = r.varInt();
        add(new E(id, PAINTING, r.copy(start, r.end()), -1, -1, 0, 0));
    }

    /** 0x11: {@code VarInt id, int x,y,z, short count}. */
    void spawnXpOrb(Rd r, int start) {
        int id = r.varInt();
        int posOff = r.pos() - start;
        E e = new E(id, XP_ORB, r.copy(start, r.end()), posOff, -1, 0, 0);
        e.x = readI32(e.spawn, posOff);
        e.y = readI32(e.spawn, posOff + 4);
        e.z = readI32(e.spawn, posOff + 8);
        add(e);
    }

    /** Position and the two rotation bytes behind it ({@code yawAt}/{@code pitchAt}: 0 or 1). */
    private static void readPosition(E e, int pitchAt, int yawAt) {
        int o = e.posOff;
        e.x = readI32(e.spawn, o);
        e.y = readI32(e.spawn, o + 4);
        e.z = readI32(e.spawn, o + 8);
        e.yaw = e.spawn[o + 12 + yawAt];
        e.pitch = e.spawn[o + 12 + pitchAt];
    }

    private static void readMeta(E e, Rd r, int metaOff) {
        Rd m = new Rd().set(e.spawn);
        m.pos(metaOff);
        mergeMeta(e, m);
    }

    /** Merges a metadata list into the entity (the client also updates index by index). */
    static void mergeMeta(E e, Rd r) {
        while (true) {
            int at = r.pos();
            int header = r.u8();
            if (header == 0x7F) return;
            r.skipMetadataValue(header >> 5);
            e.meta[header & 0x1F] = r.copy(at, r.pos());
        }
    }

    // ------------------------------------------------------------------ updates

    void destroy(Rd r) {
        int n = r.varInt();
        for (int i = 0; i < n; i++) entities.remove(r.varInt());
    }

    void remove(int id) {
        entities.remove(id);
    }

    /** 0x15/0x16/0x17/0x18 – positions as the client keeps them (fixed-point, deltas added). */
    void move(int packetId, Rd r) {
        E e = entities.get(r.varInt());
        if (e == null || e.posOff < 0) return;
        switch (packetId) {
            case Proto.ENTITY_MOVE -> {
                e.x += r.i8();
                e.y += r.i8();
                e.z += r.i8();
            }
            case Proto.ENTITY_LOOK -> {
                e.yaw = r.i8();
                e.pitch = r.i8();
            }
            case Proto.ENTITY_LOOK_MOVE -> {
                e.x += r.i8();
                e.y += r.i8();
                e.z += r.i8();
                e.yaw = r.i8();
                e.pitch = r.i8();
            }
            default -> { // teleport
                e.x = r.i32();
                e.y = r.i32();
                e.z = r.i32();
                e.yaw = r.i8();
                e.pitch = r.i8();
            }
        }
    }

    void headLook(Rd r) {
        E e = entities.get(r.varInt());
        if (e != null) e.headYaw = r.i8();
    }

    void velocity(Rd r) {
        E e = entities.get(r.varInt());
        if (e == null) return;
        e.hasVelocity = true;
        e.vx = r.i16();
        e.vy = r.i16();
        e.vz = r.i16();
    }

    void metadata(Rd r) {
        E e = entities.get(r.varInt());
        if (e != null) mergeMeta(e, r);
    }

    /** 0x04: {@code VarInt id, short slot, Slot}; kept as raw packet per slot. */
    void equipment(Rd r, int start) {
        E e = entities.get(r.varInt());
        if (e == null) return;
        int slot = r.i16();
        if (slot < 0 || slot > 4) return; // the client would fail on it
        r.skipSlot();
        e.equipment[slot] = r.copy(start, r.pos());
    }

    void effect(Rd r, long tick) {
        E e = entities.get(r.varInt());
        if (e == null) return;
        int effect = r.i8();
        int amplifier = r.i8();
        int duration = r.varInt();
        boolean hide = r.bool();
        e.effects.put(effect, new Effect(amplifier, duration, hide, tick));
    }

    void removeEffect(Rd r) {
        E e = entities.get(r.varInt());
        if (e != null) e.effects.remove((int) r.i8());
    }

    /** 0x20: {@code VarInt id, int n, n×(String key, double, VarInt m, m×(UUID, double, byte))}. */
    void properties(Rd r) {
        E e = entities.get(r.varInt());
        if (e == null) return;
        int n = r.i32();
        for (int i = 0; i < n; i++) {
            int at = r.pos();
            String key = r.string();
            r.skip(8);
            int mods = r.varInt();
            r.skip(mods * 25);
            e.properties.put(key, r.copy(at, r.pos()));
        }
    }

    /** 0x1B: {@code int rider, int vehicle, bool leash}. */
    void attach(Rd r) {
        int rider = r.i32();
        int vehicle = r.i32();
        boolean leash = r.u8() == 1;
        E e = entities.get(rider);
        if (e == null) return;
        if (leash) e.leashHolder = vehicle;
        else e.vehicle = vehicle;
    }

    void useBed(Rd r) {
        E e = entities.get(r.varInt());
        if (e == null) return;
        e.inBed = true;
        e.bedPos = r.i64();
    }

    /** 0x0B animation 2 = leave bed. */
    void animation(Rd r) {
        E e = entities.get(r.varInt());
        if (e != null && r.u8() == 2) e.inBed = false;
    }

    // ------------------------------------------------------------------ keyframe

    /**
     * Writes every entity: spawn packet with the current position/rotation/velocity and merged metadata,
     * then equipment, head rotation, velocity, effects, attributes, bed; riding and leashes at the end.
     */
    void write(KeyframeWriter out, TabList tab, long tick) {
        ArrayList<E> written = new ArrayList<>(entities.size());
        for (E e : entities.values()) {
            boolean tempTab = false;
            if (e.kind == PLAYER && !tab.contains(e.uuidMost, e.uuidLeast)) {
                // The client needs a tab list entry to spawn a player (e.g. NPCs whose entry was removed
                // again after spawning). Add it just for the spawn, like the server did.
                if (e.profile == null) continue;   // the live client could not spawn it either
                tab.writeTemporaryAdd(out, e.uuidMost, e.uuidLeast, e.profile);
                tempTab = true;
            }
            writeSpawn(out, e);
            if (tempTab) tab.writeRemove(out, e.uuidMost, e.uuidLeast);
            written.add(e);

            if (e.metaOff < 0 && e.hasMeta()) {
                Wr w = out.begin(Proto.ENTITY_METADATA).varInt(e.id);
                writeMeta(w, e);
                out.end();
            }
            for (byte[] eq : e.equipment) if (eq != null) out.raw(eq);
            if (e.headYaw != NO_HEAD && e.kind != MOB) {
                out.begin(Proto.ENTITY_HEAD_LOOK).varInt(e.id).u8(e.headYaw);
                out.end();
            }
            if (e.hasVelocity && (e.kind == XP_ORB || e.kind == OBJECT && readI32(e.spawn, e.posOff + 14) <= 0)) {
                out.begin(Proto.ENTITY_VELOCITY).varInt(e.id).i16(e.vx).i16(e.vy).i16(e.vz);
                out.end();
            }
            for (var fx : e.effects.entrySet()) {
                Effect f = fx.getValue();
                int duration = f.duration;
                if (duration < 32767) duration = (int) Math.max(1, duration - Math.max(0, tick - f.tick));
                out.begin(Proto.ENTITY_EFFECT).varInt(e.id).u8(fx.getKey()).u8(f.amplifier).varInt(duration)
                    .bool(f.hideParticles);
                out.end();
            }
            if (!e.properties.isEmpty()) {
                Wr w = out.begin(Proto.ENTITY_PROPERTIES).varInt(e.id).i32(e.properties.size());
                for (byte[] p : e.properties.values()) w.bytes(p);
                out.end();
            }
            if (e.inBed) {
                out.begin(Proto.USE_BED).varInt(e.id).i64(e.bedPos);
                out.end();
            }
        }
        for (E e : written) {
            if (e.vehicle != NONE && e.vehicle != -1 && entities.containsKey(e.vehicle)) {
                out.begin(Proto.ATTACH_ENTITY).i32(e.id).i32(e.vehicle).u8(0);
                out.end();
            }
            if (e.leashHolder != NONE && e.leashHolder != -1 && entities.containsKey(e.leashHolder)) {
                out.begin(Proto.ATTACH_ENTITY).i32(e.id).i32(e.leashHolder).u8(1);
                out.end();
            }
        }
    }

    private static void writeSpawn(KeyframeWriter out, E e) {
        Wr w = out.beginRaw();
        int end = e.metaOff >= 0 ? e.metaOff : e.spawn.length;
        w.bytes(e.spawn, 0, end);
        int o = e.posOff;
        switch (e.kind) {
            case PLAYER -> {
                patchPosition(w, e, o, 1, 0);
                writeMeta(w, e);
            }
            case OBJECT -> {
                patchPosition(w, e, o, 0, 1);
                if (readI32(e.spawn, o + 14) > 0) patchVelocity(w, e, o + 18);
            }
            case MOB -> {
                patchPosition(w, e, o, 1, 0);
                if (e.headYaw != NO_HEAD) w.a[o + 14] = (byte) e.headYaw;
                patchVelocity(w, e, o + 15);
                writeMeta(w, e);
            }
            case XP_ORB -> {
                w.putI32(o, e.x);
                w.putI32(o + 4, e.y);
                w.putI32(o + 8, e.z);
            }
            default -> { }
        }
        out.end();
    }

    private static void patchPosition(Wr w, E e, int o, int pitchAt, int yawAt) {
        w.putI32(o, e.x);
        w.putI32(o + 4, e.y);
        w.putI32(o + 8, e.z);
        w.a[o + 12 + yawAt] = e.yaw;
        w.a[o + 12 + pitchAt] = e.pitch;
    }

    private static void patchVelocity(Wr w, E e, int o) {
        w.a[o] = (byte) (e.vx >> 8);
        w.a[o + 1] = (byte) e.vx;
        w.a[o + 2] = (byte) (e.vy >> 8);
        w.a[o + 3] = (byte) e.vy;
        w.a[o + 4] = (byte) (e.vz >> 8);
        w.a[o + 5] = (byte) e.vz;
    }

    private static void writeMeta(Wr w, E e) {
        for (byte[] m : e.meta) if (m != null) w.bytes(m);
        w.u8(0x7F);
    }

    static int readI32(byte[] b, int o) {
        return (b[o] & 0xFF) << 24 | (b[o + 1] & 0xFF) << 16 | (b[o + 2] & 0xFF) << 8 | b[o + 3] & 0xFF;
    }

    static short readI16(byte[] b, int o) {
        return (short) ((b[o] & 0xFF) << 8 | b[o + 1] & 0xFF);
    }
}

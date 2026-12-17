package dev.gamerewind.keyframe;

import dev.gamerewind.core.Log;
import dev.gamerewind.format.RecordType;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.TreeMap;

/**
 * What the client currently knows, rebuilt from the recorded packet stream on the recorder thread, so a
 * keyframe can be written at any time without any work on the client thread (spec 5.3, see ARCHITECTURE.md
 * "Keyframes"). It follows the stream record by record ({@link #accept}) and writes the whole state as
 * ordinary packets ({@link #writeKeyframe}) that rebuild it on an empty client:
 * <ol>
 *   <li>world: Join Game (current dimension, game mode, difficulty), spawn point, time, weather, border</li>
 *   <li>own state: abilities, health/food, XP, selected slot, inventory (for the HUD in the viewer)</li>
 *   <li>tab list with skins, header/footer, scoreboard and teams, maps</li>
 *   <li>chunks (data + changes since), entities (spawn + metadata, equipment, effects, ...)</li>
 *   <li>own camera and a Player Position packet that places the replay camera</li>
 * </ol>
 * Minecraft-independent and single-threaded (recorder thread). Packets it cannot parse are counted and
 * ignored; the recording itself is never affected.
 */
public final class WorldState {
    /** Payload of KEYFRAME_BEGIN: format version of the keyframe content. */
    public static final int KEYFRAME_VERSION = 1;
    private static final long US_PER_TICK = 50_000L;

    private final Rd r = new Rd();
    private final KeyframeWriter writer = new KeyframeWriter();
    private final ChunkCache chunks = new ChunkCache();
    private final EntityTable entities = new EntityTable();
    private final TabList tab = new TabList();
    private final Scoreboard scoreboard = new Scoreboard();
    private final Maps maps = new Maps();
    /** Players spawned before their tab entry arrived; their skin profile is filled in later. */
    private final ArrayList<EntityTable.E> withoutProfile = new ArrayList<>();

    // Join Game / Respawn
    private boolean joined;
    private int entityId;
    private int gameMode;      // without the hardcore bit
    private boolean hardcore;
    private int dimension;
    private int difficulty;
    private int maxPlayers;
    private String levelType = "default";
    private boolean reducedDebugInfo;
    private boolean worldChanged;

    // world
    private byte[] spawnPosition;
    private boolean hasTime;
    private long worldAge;
    private long timeOfDay;
    private long timeTick;
    private int rainToggle = -1; // last Change Game State reason 1 or 2
    private boolean hasRainLevel;
    private float rainLevel;
    private boolean hasThunderLevel;
    private float thunderLevel;
    private final Border border = new Border();

    // own player (also from SelfRecorder)
    private byte[] abilities;
    private byte[] health;
    private byte[] experience;
    private byte[] heldItem;
    private byte[] inventory;                               // Window Items, window 0
    private final TreeMap<Integer, byte[]> inventorySlots = new TreeMap<>(); // Set Slot (window 0) since then
    private byte[] selfCamera;
    private long selfCameraUs = Long.MIN_VALUE;
    private boolean hasPosition;
    private double posX, posY = 64, posZ;
    private float posYaw, posPitch;
    private long positionUs = Long.MIN_VALUE;
    private long worldChangeUs = Long.MIN_VALUE;

    private byte[] headerFooter;

    private long packets;
    private long parseErrors;
    private int loggedErrors;

    /** World border as the client keeps it (defaults = vanilla client defaults). */
    private static final class Border {
        boolean present;
        double x, z;
        double oldDiameter = 6.0E7, newDiameter = 6.0E7;
        long speedMs;
        long lerpStartMs;
        int portalBoundary = 29_999_984;
        int warningTime = 15;
        int warningBlocks = 5;

        void reset() {
            present = false;
            x = z = 0;
            oldDiameter = newDiameter = 6.0E7;
            speedMs = 0;
            portalBoundary = 29_999_984;
            warningTime = 15;
            warningBlocks = 5;
        }

        /** Diameter now and remaining lerp time, like {@code WorldBorder.getSize()}. */
        double currentDiameter(long nowMs) {
            if (speedMs <= 0) return newDiameter;
            long elapsed = nowMs - lerpStartMs;
            if (elapsed >= speedMs) return newDiameter;
            return oldDiameter + (newDiameter - oldDiameter) * elapsed / speedMs;
        }

        long remainingMs(long nowMs) {
            return speedMs <= 0 ? 0 : Math.max(0, speedMs - (nowMs - lerpStartMs));
        }
    }

    // ------------------------------------------------------------------ input

    /** Feeds one record of the stream (recorder thread, in stream order). */
    public void accept(byte type, long timeUs, ByteBuffer buf, int index, int len) {
        if (type == RecordType.SELF_CAMERA) {
            if (len >= 33) {
                if (selfCamera == null || selfCamera.length != len) selfCamera = new byte[len];
                buf.get(index, selfCamera, 0, len);
                selfCameraUs = timeUs;
            }
            return;
        }
        if (type != RecordType.MC_PACKET || len <= 0) return;
        packets++;
        int id = -1;
        try {
            r.set(buf, index, len);
            id = r.varInt();
            packet(id, timeUs, index);
        } catch (RuntimeException e) {
            parseErrors++;
            if (loggedErrors < 5) {
                loggedErrors++;
                Log.warn(String.format("Keyframe state: could not read packet 0x%02X (%d bytes): %s", id, len, e));
            }
        }
    }

    private void packet(int id, long timeUs, int start) {
        long tick = Math.floorDiv(timeUs, US_PER_TICK);
        switch (id) {
            case Proto.JOIN_GAME -> joinGame(timeUs);
            case Proto.RESPAWN -> respawn(timeUs);
            case Proto.PLAYER_POSITION -> position(timeUs);
            case Proto.TIME_UPDATE -> {
                worldAge = r.i64();
                timeOfDay = r.i64();
                timeTick = tick;
                hasTime = true;
            }
            case Proto.SPAWN_POSITION -> spawnPosition = r.copy(start, r.end());
            case Proto.CHANGE_GAME_STATE -> {
                int reason = r.u8();
                float value = r.f32();
                switch (reason) {
                    case 1, 2 -> rainToggle = reason;
                    case 3 -> gameMode = (int) value;
                    case 7 -> {
                        hasRainLevel = true;
                        rainLevel = value;
                    }
                    case 8 -> {
                        hasThunderLevel = true;
                        thunderLevel = value;
                    }
                    default -> { }
                }
            }
            case Proto.SERVER_DIFFICULTY -> difficulty = r.u8();
            case Proto.WORLD_BORDER -> border(timeUs);
            case Proto.PLAYER_ABILITIES -> abilities = r.copy(start, r.end());
            case Proto.UPDATE_HEALTH -> health = r.copy(start, r.end());
            case Proto.SET_EXPERIENCE -> experience = r.copy(start, r.end());
            case Proto.HELD_ITEM -> heldItem = r.copy(start, r.end());
            case Proto.WINDOW_ITEMS -> {
                if (r.u8() == 0) {
                    inventory = r.copy(start, r.end());
                    inventorySlots.clear();
                }
            }
            case Proto.SET_SLOT -> {
                if (r.i8() == 0) inventorySlots.put((int) r.i16(), r.copy(start, r.end()));
            }
            case Proto.PLAYER_LIST_ITEM -> tab.packet(r, this::tabAdded);
            case Proto.HEADER_FOOTER -> headerFooter = r.copy(start, r.end());
            case Proto.SCOREBOARD_OBJECTIVE -> scoreboard.objective(r);
            case Proto.UPDATE_SCORE -> scoreboard.score(r);
            case Proto.DISPLAY_SCOREBOARD -> scoreboard.display(r);
            case Proto.TEAMS -> scoreboard.team(r);
            case Proto.MAP -> maps.packet(r);

            case Proto.CHUNK_DATA -> chunks.chunkData(r, start);
            case Proto.MAP_CHUNK_BULK -> chunks.mapChunkBulk(r);
            case Proto.BLOCK_CHANGE -> {
                long pos = r.i64();
                chunks.blockChange(pos, r.varInt());
            }
            case Proto.MULTI_BLOCK_CHANGE -> chunks.multiBlockChange(r);
            case Proto.UPDATE_SIGN -> {
                long pos = r.i64();
                for (int i = 0; i < 4; i++) r.skipString();
                chunks.blockEntity(pos, 0, r.copy(start, r.end()));
            }
            case Proto.UPDATE_BLOCK_ENTITY -> {
                long pos = r.i64();
                int action = r.u8();
                r.skipNbt();
                chunks.blockEntity(pos, Math.max(1, action), r.copy(start, r.end()));
            }

            case Proto.SPAWN_PLAYER -> spawnPlayer(start);
            case Proto.SPAWN_OBJECT -> entities.spawnObject(r, start);
            case Proto.SPAWN_MOB -> entities.spawnMob(r, start);
            case Proto.SPAWN_PAINTING -> entities.spawnPainting(r, start);
            case Proto.SPAWN_XP_ORB -> entities.spawnXpOrb(r, start);
            case Proto.DESTROY_ENTITIES -> entities.destroy(r);
            case Proto.COLLECT_ITEM -> entities.remove(r.varInt()); // the client removes it right away
            case Proto.ENTITY_MOVE, Proto.ENTITY_LOOK, Proto.ENTITY_LOOK_MOVE, Proto.ENTITY_TELEPORT ->
                entities.move(id, r);
            case Proto.ENTITY_HEAD_LOOK -> entities.headLook(r);
            case Proto.ENTITY_VELOCITY -> entities.velocity(r);
            case Proto.ENTITY_METADATA -> entities.metadata(r);
            case Proto.ENTITY_EQUIPMENT -> entities.equipment(r, start);
            case Proto.ENTITY_EFFECT -> entities.effect(r, tick);
            case Proto.REMOVE_EFFECT -> entities.removeEffect(r);
            case Proto.ENTITY_PROPERTIES -> entities.properties(r);
            case Proto.ATTACH_ENTITY -> entities.attach(r);
            case Proto.USE_BED -> entities.useBed(r);
            case Proto.ANIMATION -> entities.animation(r);
            default -> { } // transient (sounds, particles, chat, ...) or not part of the state
        }
    }

    /** {@code int entityId, ubyte gameMode, byte dimension, ubyte difficulty, ubyte maxPlayers, String, bool}. */
    private void joinGame(long timeUs) {
        int eid = r.i32();
        int mode = r.u8();
        int dim = r.i8();
        int diff = r.u8();
        int max = r.u8();
        String type = r.string();
        boolean reduced = r.bool();
        if (joined) {
            // a second Join Game creates a new world and scoreboard on the client; tab list and HUD stay
            clearWorld(timeUs);
            scoreboard.clear();
        }
        joined = true;
        entityId = eid;
        gameMode = mode & 0x7;
        hardcore = (mode & 0x8) != 0;
        dimension = dim;
        difficulty = diff;
        maxPlayers = max;
        levelType = type;
        reducedDebugInfo = reduced;
    }

    /** {@code int dimension, ubyte difficulty, ubyte gameMode, String levelType}. */
    private void respawn(long timeUs) {
        int dim = r.i32();
        int diff = r.u8();
        int mode = r.u8();
        String type = r.string();
        if (dim != dimension) clearWorld(timeUs); // new client world; same dimension keeps everything
        dimension = dim;
        difficulty = diff;
        gameMode = mode & 0x7;
        levelType = type;
    }

    private void clearWorld(long timeUs) {
        chunks.clear();
        entities.clear();
        withoutProfile.clear();
        maps.clear();
        border.reset();
        hasTime = false;
        rainToggle = -1;
        hasRainLevel = false;
        hasThunderLevel = false;
        spawnPosition = null;
        worldChanged = true;
        worldChangeUs = timeUs;
    }

    /** Player Position And Look: {@code double x,y,z, float yaw, pitch, byte flags (relative bits)}. */
    private void position(long timeUs) {
        double x = r.f64(), y = r.f64(), z = r.f64();
        float yaw = r.f32(), pitch = r.f32();
        int flags = r.u8();
        posX = (flags & 0x01) != 0 ? posX + x : x;
        posY = (flags & 0x02) != 0 ? posY + y : y;
        posZ = (flags & 0x04) != 0 ? posZ + z : z;
        posYaw = (flags & 0x08) != 0 ? posYaw + yaw : yaw;
        posPitch = (flags & 0x10) != 0 ? posPitch + pitch : pitch;
        hasPosition = true;
        positionUs = timeUs;
    }

    private void border(long timeUs) {
        int action = r.varInt();
        long nowMs = Math.floorDiv(timeUs, 1000);
        border.present = true;
        switch (action) {
            case 0 -> {
                border.oldDiameter = border.newDiameter = r.f64();
                border.speedMs = 0;
            }
            case 1 -> {
                border.oldDiameter = r.f64();
                border.newDiameter = r.f64();
                border.speedMs = r.varLong();
                border.lerpStartMs = nowMs;
            }
            case 2 -> {
                border.x = r.f64();
                border.z = r.f64();
            }
            case 3 -> {
                border.x = r.f64();
                border.z = r.f64();
                border.oldDiameter = r.f64();
                border.newDiameter = r.f64();
                border.speedMs = r.varLong();
                border.lerpStartMs = nowMs;
                border.portalBoundary = r.varInt();
                border.warningTime = r.varInt();
                border.warningBlocks = r.varInt();
            }
            case 4 -> border.warningTime = r.varInt();
            case 5 -> border.warningBlocks = r.varInt();
            default -> { }
        }
    }

    private void spawnPlayer(int start) {
        int at = r.pos();
        r.varInt();
        long most = r.i64();
        long least = r.i64();
        r.pos(at);
        EntityTable.E e = entities.spawnPlayer(r, start, tab.profile(most, least));
        if (e.profile == null) withoutProfile.add(e);
    }

    private void tabAdded(long most, long least) {
        if (withoutProfile.isEmpty()) return;
        for (int i = withoutProfile.size() - 1; i >= 0; i--) {
            EntityTable.E e = withoutProfile.get(i);
            if (entities.get(e.id) != e) {
                withoutProfile.remove(i); // gone meanwhile
            } else if (e.uuidMost == most && e.uuidLeast == least) {
                e.profile = tab.profile(most, least);
                withoutProfile.remove(i);
            }
        }
    }

    // ------------------------------------------------------------------ state for the recorder

    /** A keyframe needs at least the Join Game of the current connection. */
    public boolean canWriteKeyframe() {
        return joined;
    }

    /** True once after the client got a new world (second Join Game, Respawn into another dimension). */
    public boolean takeWorldChange() {
        boolean c = worldChanged;
        worldChanged = false;
        return c;
    }

    public int chunkCount() {
        return chunks.size();
    }

    public long chunkBytes() {
        return chunks.dataBytes() + chunks.opBytes();
    }

    public int entityCount() {
        return entities.size();
    }

    public long packets() {
        return packets;
    }

    public long parseErrors() {
        return parseErrors;
    }

    /** Size of one written keyframe. */
    public record KeyframeStats(int packets, long bytes) {}

    // ------------------------------------------------------------------ keyframe

    /**
     * Writes the complete state as {@code KEYFRAME_BEGIN}, packets, {@code SELF_CAMERA}, {@code KEYFRAME_END}.
     * {@code timeUs}: session time of the keyframe (used for time of day, effect durations, border).
     */
    public KeyframeStats writeKeyframe(long timeUs, KeyframeSink sink) {
        if (!joined) throw new IllegalStateException("no Join Game yet");
        KeyframeWriter out = writer.start(sink);
        long tick = Math.floorDiv(timeUs, US_PER_TICK);
        out.record(RecordType.KEYFRAME_BEGIN, new byte[] {KEYFRAME_VERSION}, 0, 1);

        out.begin(Proto.JOIN_GAME).i32(entityId).u8(gameMode | (hardcore ? 0x8 : 0)).u8(dimension)
            .u8(difficulty).u8(maxPlayers).string(levelType).bool(reducedDebugInfo);
        out.end();
        if (spawnPosition != null) out.raw(spawnPosition);
        if (hasTime) {
            long elapsed = Math.max(0, tick - timeTick);
            long time = timeOfDay >= 0 ? timeOfDay + elapsed : timeOfDay; // negative = daylight cycle stopped
            out.begin(Proto.TIME_UPDATE).i64(worldAge + elapsed).i64(time);
            out.end();
        }
        if (rainToggle > 0) writeGameState(out, rainToggle, 0f);
        if (hasRainLevel) writeGameState(out, 7, rainLevel);
        if (hasThunderLevel) writeGameState(out, 8, thunderLevel);
        if (border.present) {
            long nowMs = Math.floorDiv(timeUs, 1000);
            out.begin(Proto.WORLD_BORDER).varInt(3).f64(border.x).f64(border.z).f64(border.currentDiameter(nowMs))
                .f64(border.newDiameter).varLong(border.remainingMs(nowMs)).varInt(border.portalBoundary)
                .varInt(border.warningTime).varInt(border.warningBlocks);
            out.end();
        }

        if (abilities != null) out.raw(abilities);
        if (health != null) out.raw(health);
        if (experience != null) out.raw(experience);
        if (heldItem != null) out.raw(heldItem);
        if (inventory != null) out.raw(inventory);
        for (byte[] slot : inventorySlots.values()) out.raw(slot);

        tab.write(out);
        if (headerFooter != null) out.raw(headerFooter);
        scoreboard.write(out);
        maps.write(out);

        chunks.write(out, Proto.hasSkyLight(dimension));
        entities.write(out, tab, tick);

        if (selfCamera != null) out.record(RecordType.SELF_CAMERA, selfCamera, 0, selfCamera.length);
        writePlacement(out);
        out.record(RecordType.KEYFRAME_END, new byte[0], 0, 0);
        return new KeyframeStats(out.packets, out.bytes);
    }

    private static void writeGameState(KeyframeWriter out, int reason, float value) {
        out.begin(Proto.CHANGE_GAME_STATE).u8(reason).f32(value);
        out.end();
    }

    /**
     * Player Position And Look for the replay camera (it also closes "Downloading terrain"): the newest of own
     * camera and server position, preferring data from the current world.
     */
    private void writePlacement(KeyframeWriter out) {
        double x = posX, y = posY, z = posZ;
        float yaw = posYaw, pitch = posPitch;
        boolean cameraInWorld = selfCamera != null && selfCameraUs >= worldChangeUs;
        boolean positionInWorld = hasPosition && positionUs >= worldChangeUs;
        boolean useCamera;
        if (cameraInWorld != positionInWorld) useCamera = cameraInWorld; // only one belongs to the current world
        else useCamera = selfCamera != null && (!hasPosition || selfCameraUs >= positionUs);
        if (useCamera) {
            ByteBuffer c = ByteBuffer.wrap(selfCamera);
            yaw = c.getFloat(0);
            pitch = c.getFloat(4);
            x = c.getDouble(8);
            y = c.getDouble(16);
            z = c.getDouble(24);
        }
        out.begin(Proto.PLAYER_POSITION).f64(x).f64(y).f64(z).f32(yaw).f32(pitch).u8(0);
        out.end();
    }
}

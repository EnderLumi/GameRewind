package dev.gamerewind.keyframe;

/**
 * Clientbound PLAY packet ids of protocol 47 (Minecraft 1.8.x) that the keyframe state uses. The ids are
 * checked against Minecraft's own registry at startup ({@code PacketIds}) and in the offline tests.
 */
final class Proto {
    private Proto() {}

    static final int JOIN_GAME = 0x01;
    static final int TIME_UPDATE = 0x03;
    static final int ENTITY_EQUIPMENT = 0x04;
    static final int SPAWN_POSITION = 0x05;
    static final int UPDATE_HEALTH = 0x06;
    static final int RESPAWN = 0x07;
    static final int PLAYER_POSITION = 0x08;
    static final int HELD_ITEM = 0x09;
    static final int USE_BED = 0x0A;
    static final int ANIMATION = 0x0B;
    static final int SPAWN_PLAYER = 0x0C;
    static final int COLLECT_ITEM = 0x0D;
    static final int SPAWN_OBJECT = 0x0E;
    static final int SPAWN_MOB = 0x0F;
    static final int SPAWN_PAINTING = 0x10;
    static final int SPAWN_XP_ORB = 0x11;
    static final int ENTITY_VELOCITY = 0x12;
    static final int DESTROY_ENTITIES = 0x13;
    static final int ENTITY_MOVE = 0x15;
    static final int ENTITY_LOOK = 0x16;
    static final int ENTITY_LOOK_MOVE = 0x17;
    static final int ENTITY_TELEPORT = 0x18;
    static final int ENTITY_HEAD_LOOK = 0x19;
    static final int ATTACH_ENTITY = 0x1B;
    static final int ENTITY_METADATA = 0x1C;
    static final int ENTITY_EFFECT = 0x1D;
    static final int REMOVE_EFFECT = 0x1E;
    static final int SET_EXPERIENCE = 0x1F;
    static final int ENTITY_PROPERTIES = 0x20;
    static final int CHUNK_DATA = 0x21;
    static final int MULTI_BLOCK_CHANGE = 0x22;
    static final int BLOCK_CHANGE = 0x23;
    static final int BLOCK_ACTION = 0x24;
    static final int BLOCK_BREAK_ANIMATION = 0x25;
    static final int MAP_CHUNK_BULK = 0x26;
    static final int EXPLOSION = 0x27;
    static final int CHANGE_GAME_STATE = 0x2B;
    static final int SET_SLOT = 0x2F;
    static final int WINDOW_ITEMS = 0x30;
    static final int UPDATE_SIGN = 0x33;
    static final int MAP = 0x34;
    static final int UPDATE_BLOCK_ENTITY = 0x35;
    static final int PLAYER_LIST_ITEM = 0x38;
    static final int PLAYER_ABILITIES = 0x39;
    static final int SCOREBOARD_OBJECTIVE = 0x3B;
    static final int UPDATE_SCORE = 0x3C;
    static final int DISPLAY_SCOREBOARD = 0x3D;
    static final int TEAMS = 0x3E;
    static final int SERVER_DIFFICULTY = 0x41;
    static final int WORLD_BORDER = 0x44;
    static final int TITLE = 0x45;
    static final int HEADER_FOOTER = 0x47;

    /** Every id above, for the registry self-check. */
    static final int[] ALL = {
        JOIN_GAME, TIME_UPDATE, ENTITY_EQUIPMENT, SPAWN_POSITION, UPDATE_HEALTH, RESPAWN, PLAYER_POSITION, HELD_ITEM,
        USE_BED, ANIMATION, SPAWN_PLAYER, COLLECT_ITEM, SPAWN_OBJECT, SPAWN_MOB, SPAWN_PAINTING, SPAWN_XP_ORB,
        ENTITY_VELOCITY, DESTROY_ENTITIES, ENTITY_MOVE, ENTITY_LOOK, ENTITY_LOOK_MOVE, ENTITY_TELEPORT,
        ENTITY_HEAD_LOOK, ATTACH_ENTITY, ENTITY_METADATA, ENTITY_EFFECT, REMOVE_EFFECT, SET_EXPERIENCE,
        ENTITY_PROPERTIES, CHUNK_DATA, MULTI_BLOCK_CHANGE, BLOCK_CHANGE, MAP_CHUNK_BULK, CHANGE_GAME_STATE,
        SET_SLOT, WINDOW_ITEMS, UPDATE_SIGN, MAP, UPDATE_BLOCK_ENTITY, PLAYER_LIST_ITEM, PLAYER_ABILITIES,
        SCOREBOARD_OBJECTIVE, UPDATE_SCORE, DISPLAY_SCOREBOARD, TEAMS, SERVER_DIFFICULTY, WORLD_BORDER,
        HEADER_FOOTER, BLOCK_ACTION, BLOCK_BREAK_ANIMATION, EXPLOSION, TITLE,
    };

    /** Section data sizes of the 1.8 chunk format (blocks: 4096 shorts, light: 4096 nibbles). */
    static final int SECTION_BLOCKS = 8192;
    static final int SECTION_LIGHT = 2048;
    static final int BIOMES = 256;

    /** Length of chunk data as Minecraft computes it ({@code S21PacketChunkData.func_180737_a}). */
    static int chunkDataLength(int mask, boolean skyLight, boolean full) {
        int sections = Integer.bitCount(mask & 0xFFFF);
        return sections * SECTION_BLOCKS + sections * SECTION_LIGHT + (skyLight ? sections * SECTION_LIGHT : 0)
            + (full ? BIOMES : 0);
    }

    /** Only the overworld has sky light in 1.8 (nether and end: {@code hasNoSky = true}). */
    static boolean hasSkyLight(int dimension) {
        return dimension == 0;
    }

    /** 1.8 block position encoding: x 26 bits, y 12 bits, z 26 bits. */
    static int posX(long packed) {
        return (int) (packed >> 38);
    }

    static int posY(long packed) {
        return (int) (packed << 26 >> 52);
    }

    static int posZ(long packed) {
        return (int) (packed << 38 >> 38);
    }

    static long pos(int x, int y, int z) {
        return ((long) (x & 0x3FFFFFF) << 38) | ((long) (y & 0xFFF) << 26) | (z & 0x3FFFFFFL);
    }
}

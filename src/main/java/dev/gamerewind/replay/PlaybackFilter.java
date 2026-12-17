package dev.gamerewind.replay;

/**
 * Which recorded packets the replay client may see, and the byte patches some of them need (spec 8.3).
 * Works on raw packet bytes ({@code [VarInt id][fields]}, protocol 47) before they are decoded.
 */
public final class PlaybackFilter {
    private PlaybackFilter() {}

    /** Entity id of the replay camera (the local player). Negative ids are never used by servers. */
    public static final int CAMERA_ENTITY_ID = -1789;
    private static final byte SPECTATOR = 3;
    private static final int HARDCORE = 0x08;

    public static final int JOIN_GAME = 0x01;
    public static final int RESPAWN = 0x07;
    public static final int PLAYER_POSITION = 0x08;
    public static final int CHANGE_GAME_STATE = 0x2B;
    public static final int EXPLOSION = 0x27;

    private static final boolean[] DROP = new boolean[256];

    static {
        int[] drop = {
            0x00, // Keep Alive
            0x06, // Update Health        -> own state (later: RecordedSelfState), would kill the camera
            0x09, // Held Item Change     -> own state
            0x1F, // Set Experience       -> own state
            0x2D, // Open Window          -> no GUIs during playback
            0x2E, // Close Window
            0x2F, // Set Slot             -> own state
            0x30, // Window Items         -> own state
            0x31, // Window Property
            0x32, // Confirm Transaction
            0x36, // Open Sign Editor
            0x37, // Statistics
            0x39, // Player Abilities     -> would stop the camera from flying
            0x3A, // Tab-Complete
            0x3F, // Plugin Message       -> server/mod channels (Hypixel Mod API ...)
            0x40, // Disconnect
            0x42, // Combat Event         -> death screen
            0x43, // Camera               -> spectate packets of the original session
            0x46, // Set Compression
            0x48, // Resource Pack Send   -> never ask during playback
        };
        for (int id : drop) DROP[id] = true;
    }

    public static boolean drop(int packetId) {
        return packetId < 0 || packetId >= DROP.length || DROP[packetId];
    }

    /**
     * Packets that only make sounds or particles (Effect, Sound Effect, Particle, lightning): skipped while
     * fast-forwarding (spec 8.2), so a jump does not play seconds of sounds at once.
     */
    public static boolean isEffectOnly(int packetId) {
        return packetId == 0x28 || packetId == 0x29 || packetId == 0x2A || packetId == 0x2C;
    }

    /** Change Game State with reason 3 (game mode change) must not reach the camera. */
    public static boolean isGameModeChange(byte[] packet, int idLen) {
        return packet.length > idLen && (packet[idLen] & 0xFF) == 3;
    }

    /**
     * JoinGame: {@code int entityId, ubyte gameMode, byte dimension, ubyte difficulty, ubyte maxPlayers,
     * String levelType, bool reducedDebugInfo}. The camera gets its own entity id (so the recorded own player
     * becomes a normal entity), spectator mode (fly/noclip) and full debug info. Returns the original entity id.
     */
    public static int patchJoinGame(byte[] packet, int idLen) {
        int o = idLen;
        int original = ((packet[o] & 0xFF) << 24) | ((packet[o + 1] & 0xFF) << 16) | ((packet[o + 2] & 0xFF) << 8)
            | (packet[o + 3] & 0xFF);
        packet[o] = (byte) (CAMERA_ENTITY_ID >>> 24);
        packet[o + 1] = (byte) (CAMERA_ENTITY_ID >>> 16);
        packet[o + 2] = (byte) (CAMERA_ENTITY_ID >>> 8);
        packet[o + 3] = (byte) CAMERA_ENTITY_ID;
        packet[o + 4] = (byte) (SPECTATOR | packet[o + 4] & HARDCORE); // hardcore hearts stay as recorded
        packet[packet.length - 1] = 0; // reducedDebugInfo = false
        return original;
    }

    /**
     * Which world a Join Game creates: dimension, level type and hardcore flag (a keyframe can be applied on top
     * of the current world only if it is the same). Works on the packet before {@link #patchJoinGame}.
     */
    public static String joinWorldKey(byte[] packet, int idLen) {
        boolean hardcore = (packet[idLen + 4] & HARDCORE) != 0;
        return worldKey(packet[idLen + 5], readString(packet, idLen + 8), hardcore);
    }

    /** The world after a Respawn into another dimension (the hardcore flag stays the client's). */
    public static String respawnWorldKey(byte[] packet, int idLen, boolean hardcore) {
        return worldKey(readInt(packet, idLen), readString(packet, idLen + 6), hardcore);
    }

    public static boolean isHardcoreKey(String worldKey) {
        return worldKey != null && worldKey.endsWith("/hardcore");
    }

    private static String worldKey(int dimension, String levelType, boolean hardcore) {
        return dimension + "/" + levelType.toLowerCase(java.util.Locale.ROOT) + (hardcore ? "/hardcore" : "");
    }

    /** Protocol string: VarInt byte length, UTF-8. */
    static String readString(byte[] b, int o) {
        int len = 0;
        for (int k = 0; k < 5; k++) {
            int c = b[o++] & 0xFF;
            len |= (c & 0x7F) << (7 * k);
            if ((c & 0x80) == 0) break;
        }
        return new String(b, o, len, java.nio.charset.StandardCharsets.UTF_8);
    }

    public static int readInt(byte[] b, int o) {
        return ((b[o] & 0xFF) << 24) | ((b[o + 1] & 0xFF) << 16) | ((b[o + 2] & 0xFF) << 8) | (b[o + 3] & 0xFF);
    }

    /** Respawn: {@code int dimension, ubyte difficulty, ubyte gameMode, String levelType}. */
    public static void patchRespawn(byte[] packet, int idLen) {
        packet[idLen + 5] = SPECTATOR;
    }

    /** Explosion ends with three floats: the knockback for the local player. The camera is not pushed. */
    public static void patchExplosion(byte[] packet) {
        for (int i = packet.length - 12; i < packet.length; i++) packet[i] = 0;
    }
}

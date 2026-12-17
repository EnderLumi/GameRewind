package dev.gamerewind.format;

/**
 * Record types inside a segment payload: {@code [type:u8][timeDelta:varlong][len:varint][bytes]}.
 * Unknown types must be skipped by readers (forward compatibility).
 */
public final class RecordType {
    private RecordType() {}

    /** Raw clientbound PLAY packet bytes, including the VarInt packet id, uncompressed. */
    public static final byte MC_PACKET = 0;
    /** Precise own camera, see {@code SelfCamera}: float yaw, float pitch, double x/y/z, flags. */
    public static final byte SELF_CAMERA = 1;
    /**
     * Start of a keyframe: the following records (packets, own camera) rebuild the full client state on an
     * empty client. Payload: u8 keyframe version. Players skip keyframes during normal playback and apply
     * them only when they start at one (file start, seeking).
     */
    public static final byte KEYFRAME_BEGIN = 2;
    /** End of a keyframe. Empty payload. */
    public static final byte KEYFRAME_END = 3;
    /** Timeline marker (game start, death, kill, manual ...). Payload: u8 kind + UTF-8 label. */
    public static final byte MARKER = 4;
    /**
     * Something the recording player's own game made for itself and the server never sends to that player
     * (since 0.5.3): own sounds (footsteps, being hit, falling, eating, mining hits – as a Sound Effect packet),
     * own block breaking (World Event 2001) and own mining cracks (Block Break Animation). Payload: a
     * clientbound PLAY packet like {@link #MC_PACKET}. The viewer decides per view whether it is heard.
     */
    public static final byte OWN_EFFECT = 5;

    public static boolean isKnown(byte type) {
        return type >= MC_PACKET && type <= OWN_EFFECT;
    }
}

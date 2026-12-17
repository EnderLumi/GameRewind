package dev.gamerewind.keyframe;

import java.util.Collection;
import java.util.UUID;

/**
 * Packets the replay hands its own client to undo state before a keyframe is applied on top of the existing
 * world (jumping back without unloading it). Same layouts as servers send them (protocol 47); they never
 * leave the game.
 */
public final class ResetPackets {
    private ResetPackets() {}

    /** Destroy Entities. */
    public static byte[] destroyEntities(int[] ids) {
        Wr w = new Wr().varInt(Proto.DESTROY_ENTITIES).varInt(ids.length);
        for (int id : ids) w.varInt(id);
        return w.toByteArray();
    }

    /** Player List Item, action 4 (remove). */
    public static byte[] tabRemove(Collection<UUID> players) {
        Wr w = new Wr().varInt(Proto.PLAYER_LIST_ITEM).varInt(4).varInt(players.size());
        for (UUID u : players) w.i64(u.getMostSignificantBits()).i64(u.getLeastSignificantBits());
        return w.toByteArray();
    }

    /** Change Game State: reason and value. */
    public static byte[] gameState(int reason, float value) {
        return new Wr().varInt(Proto.CHANGE_GAME_STATE).u8(reason).f32(value).toByteArray();
    }

    /** World Border "initialize" with Minecraft's defaults (no border). */
    public static byte[] defaultWorldBorder() {
        return new Wr().varInt(Proto.WORLD_BORDER).varInt(3).f64(0).f64(0).f64(6.0E7).f64(6.0E7).varLong(0)
            .varInt(29_999_984).varInt(15).varInt(5).toByteArray();
    }

    /** Title "clear": hides a title that is on screen. */
    public static byte[] clearTitle() {
        return new Wr().varInt(Proto.TITLE).varInt(3).toByteArray();
    }

    public static byte[] difficulty(int difficulty) {
        return new Wr().varInt(Proto.SERVER_DIFFICULTY).u8(difficulty).toByteArray();
    }

    /** Block Break Animation with stage −1: removes the cracks of this breaker. */
    public static byte[] clearBlockBreaking(int breakerId) {
        return new Wr().varInt(Proto.BLOCK_BREAK_ANIMATION).varInt(breakerId).i64(0).u8(-1).toByteArray();
    }

    /** The breaker entity id of a Block Break Animation packet, or {@code Integer.MIN_VALUE}. */
    public static int blockBreakerId(byte[] packet) {
        if (packet.length < 2 || packet[0] != Proto.BLOCK_BREAK_ANIMATION) return Integer.MIN_VALUE;
        int v = 0;
        for (int k = 0; k < 5 && 1 + k < packet.length; k++) {
            int c = packet[1 + k] & 0xFF;
            v |= (c & 0x7F) << (7 * k);
            if ((c & 0x80) == 0) return v;
        }
        return Integer.MIN_VALUE;
    }
}

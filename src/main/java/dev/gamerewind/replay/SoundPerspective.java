package dev.gamerewind.replay;

import java.nio.charset.StandardCharsets;

/**
 * Which sounds belong to whose ears (Minecraft 1.8.9, measured in the client code and the recordings):
 * <ul>
 *   <li>A player's own game plays every sound of that player itself (footsteps, being hit, falling, eating …);
 *       the server sends them to the other players only – never back to the player who made them.</li>
 *   <li>Footsteps, swimming and the hit sounds while mining ("step-like") are not sent by every server (Minemen
 *       Club sends no footsteps at all): there only the player making them hears them.</li>
 *   <li>Everything else the server sends (other players being hit, eating, blocks, explosions …) reached the
 *       recording player and is played from wherever the camera is.</li>
 * </ul>
 * Minecraft-independent, tested.
 */
public final class SoundPerspective {
    private SoundPerspective() {}

    /** Footsteps, swimming and mining hits (the block's step sound). */
    public static boolean isStepLike(String sound) {
        return sound != null && (sound.startsWith("step.") || sound.contains("swim"));
    }

    /**
     * Is a sound that player P's own game made heard in the current view? {@code viewingP}: the view shows P's
     * eyes; {@code freecam}: the free camera (everything that happened is heard); {@code serverSendsSteps}: the
     * server of this recording sends footsteps to other players.
     */
    public static boolean ownSoundAudible(String sound, boolean viewingP, boolean freecam, boolean serverSendsSteps) {
        if (!isStepLike(sound)) return true; // a server sends these to everybody around
        return viewingP || freecam || serverSendsSteps;
    }

    /** Sound name of a Sound Effect packet ({@code [0x29][String name]…}), or null. */
    public static String soundName(byte[] packet) {
        if (packet.length < 2 || packet[0] != 0x29) return null;
        int len = 0, shift = 0, i = 1;
        while (i < packet.length && shift < 35) {
            int b = packet[i++] & 0xFF;
            len |= (b & 0x7F) << shift;
            shift += 7;
            if ((b & 0x80) == 0) break;
        }
        if (len < 0 || i + len > packet.length) return null;
        return new String(packet, i, len, StandardCharsets.UTF_8);
    }
}

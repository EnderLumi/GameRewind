package dev.gamerewind.replay;

/**
 * When the free camera goes along with your recorded self (decision 2026-12-09, setting "Camera follows from"
 * in GameRewind → Viewer). Minecraft-independent so it can be tested.
 *
 * <p>Default 256 blocks, measured on real Minemen recordings: respawns moved the player 6–139 blocks (dying at
 * the enemy base), teleports between lobby and match 170 000–1 250 000 blocks.
 * <ul>
 *   <li><b>Teleport during playback</b> (Player Position packet): the camera only goes along when your
 *       recorded self lands farther away than the range – e.g. pulled from the lobby into a match. A respawn
 *       nearby (inside the range) leaves the camera where it is.</li>
 *   <li><b>Jumping in time</b> (timeline, ±5 s, one tick): the camera stays where it is. Only if it is now
 *       farther from your recorded self than the range, it is brought back – unless it already was that far
 *       away before the jump (then you flew there on purpose).</li>
 * </ul>
 * Where it goes: a camera close to the player (up to {@link #KEEP_OFFSET}) keeps its distance and direction
 * to the player, one farther away is put onto the player.
 */
public final class CameraFollow {
    private CameraFollow() {}

    /** Default of the setting (blocks), see above. */
    public static final double DEFAULT_RANGE = 256.0;
    /** A camera closer than this keeps its distance to the player; one further away is put onto the player. */
    public static final double KEEP_OFFSET = 32.0;

    /**
     * Teleport target of a Player Position packet: {@code flags} bit 0/1/2 = x/y/z relative to the player.
     */
    public static double[] target(double[] player, double x, double y, double z, int flags) {
        return new double[] {
            (flags & 0x01) != 0 ? player[0] + x : x,
            (flags & 0x02) != 0 ? player[1] + y : y,
            (flags & 0x04) != 0 ? player[2] + z : z,
        };
    }

    /**
     * Your recorded self is teleported from {@code before} to {@code after}: the new camera position, or
     * {@code null} if the camera stays (teleport within {@code range}, e.g. a respawn nearby).
     */
    public static double[] onTeleport(double[] camera, double[] before, double[] after, double range) {
        if (camera == null || before == null || after == null) return null;
        if (distance(before, after) <= range) return null;
        return place(camera, before, after);
    }

    /**
     * After a jump in time your recorded self moved from {@code before} to {@code after}: the new camera
     * position, or {@code null} if the camera stays where it is.
     */
    public static double[] afterJump(double[] camera, double[] before, double[] after, double range) {
        if (camera == null || after == null) return null;
        if (distance(camera, after) <= range) return null;               // still close enough: stay
        if (before != null && distance(camera, before) > range) return null; // it was far away on purpose
        return place(camera, before, after);
    }

    /** Keeps a small distance/direction to the player, otherwise puts the camera onto the player. */
    static double[] place(double[] camera, double[] before, double[] after) {
        if (before == null) return after.clone();
        double ox = camera[0] - before[0];
        double oy = camera[1] - before[1];
        double oz = camera[2] - before[2];
        if (Math.sqrt(ox * ox + oy * oy + oz * oz) > KEEP_OFFSET) return after.clone();
        return new double[] {after[0] + ox, after[1] + oy, after[2] + oz};
    }

    public static double distance(double[] a, double[] b) {
        double dx = a[0] - b[0], dy = a[1] - b[1], dz = a[2] - b[2];
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }
}

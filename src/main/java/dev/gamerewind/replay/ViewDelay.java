package dev.gamerewind.replay;

/**
 * Another player's view, shown one tick later (0.9.6, client: "die Kamera ist immer noch nicht so ganz synchron mit
 * dem Gameplay und wie der Kopf eigentlich gedreht sein müsste … immer ungefähr 1/20 Sekunde voraus").
 * <p>
 * {@link PlayerMotion} turns the camera into each of that player's head packets before its time (a turn is spread
 * over the time between two packets, 0.9.5). Minecraft shows their head turned from the frame after the packet, and
 * their swing a tick later still. Measured over the five Minemen games of 15 Dec 2026 ({@code devtools/HeadSync},
 * the camera's yaw against the head as Minecraft draws it, only while turning): the camera matched the head best
 * shifted by −50 ms in 4 of 5 games (−20 ms in one), mean difference 5.1° at −50 ms against 7.6° unshifted
 * (all players). So the camera shows the pose of {@link #DELAY_US} ago: the poses of the last ticks are kept and
 * interpolated – the same camera path, one tick later, also in slow motion (its ticks then are shorter). After a
 * jump or a new view the history starts with the pose of one delay ago ({@code PlayerMotion} can look a little back:
 * the slow-motion case). Minecraft-independent, tested.
 */
final class ViewDelay {
    static final long DELAY_US = 50_000L;
    private static final int SIZE = 64; // 0.8 s at 0.25×
    private static final long GAP_US = 1_000_000L;
    private static final double FAR_BLOCKS = 4.0;

    private final long[] time = new long[SIZE];
    private final double[][] poses = new double[SIZE][5];
    private int count;
    private int newest = -1;

    /** After a jump or a new view: nothing to show from before. */
    void clear() {
        count = 0;
        newest = -1;
    }

    /** Nothing kept: the caller adds the pose of one delay ago first (else the view would stand still that long). */
    boolean isEmpty() {
        return count == 0;
    }

    /**
     * The pose at {@code timeUs}: x, y, z, yaw, pitch. Time going back or a gap of more than a second (a jump the
     * replay did not report) starts anew; the same time again (paused) replaces the last pose.
     */
    void add(long timeUs, double[] pose) {
        if (count > 0) {
            long last = time[newest];
            if (timeUs < last || timeUs - last > GAP_US) {
                clear();
            } else if (timeUs == last) {
                double prevYaw = count > 1 ? poses[(newest - 1 + SIZE) % SIZE][3] : poses[newest][3];
                store(newest, timeUs, pose, prevYaw, count > 1);
                return;
            }
        }
        double prevYaw = count > 0 ? poses[newest][3] : 0;
        boolean continuous = count > 0;
        newest = (newest + 1) % SIZE;
        store(newest, timeUs, pose, prevYaw, continuous);
        if (count < SIZE) count++;
    }

    private void store(int i, long timeUs, double[] pose, double prevYaw, boolean continuous) {
        time[i] = timeUs;
        System.arraycopy(pose, 0, poses[i], 0, 5);
        if (continuous) poses[i][3] = prevYaw + PlayerMotion.wrap((float) (pose[3] - prevYaw)); // no 360° turns
    }

    /**
     * The pose {@link #DELAY_US} before {@code timeUs}, interpolated between the kept poses (a move of more than 4
     * blocks between two is a teleport: not glided). Before the oldest kept pose (just after {@link #clear}): the
     * oldest. False if nothing was added.
     */
    boolean at(long timeUs, double[] out) {
        if (count == 0) return false;
        long t = timeUs - DELAY_US;
        int i = newest;
        for (int k = 0; k < count; k++) {
            if (time[i] <= t) break;
            if (k == count - 1) { // older than everything kept
                System.arraycopy(poses[i], 0, out, 0, 5);
                return true;
            }
            i = (i - 1 + SIZE) % SIZE;
        }
        if (i == newest) {
            System.arraycopy(poses[i], 0, out, 0, 5);
            return true;
        }
        int j = (i + 1) % SIZE;
        double[] a = poses[i], b = poses[j];
        double dx = b[0] - a[0], dy = b[1] - a[1], dz = b[2] - a[2];
        if (dx * dx + dy * dy + dz * dz > FAR_BLOCKS * FAR_BLOCKS) {
            System.arraycopy(a, 0, out, 0, 5);
            return true;
        }
        double f = time[j] > time[i] ? (double) (t - time[i]) / (time[j] - time[i]) : 1.0;
        for (int c = 0; c < 5; c++) out[c] = a[c] + (b[c] - a[c]) * f;
        return true;
    }
}

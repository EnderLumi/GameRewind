package dev.gamerewind.replay;

/**
 * Who broke a block that just became air, from what the server sent shortly before – decides which break
 * effects the replay adds (measured on real recordings, devtools/BreakScan: Minemen sends no World Event 2001 at
 * all, only cracks and a dig sound to the others; vanilla servers send 2001 to everyone except the breaker).
 */
final class BreakEffects {
    private BreakEffects() {}

    /** A World Event 2001 of the server counts for this long (it arrives just before the block update). */
    static final long SERVER_EVENT_US = 500_000L;
    /** Cracks of another player count for this long (the last stage arrives right before the break). */
    static final long CRACKS_US = 1_500_000L;

    enum Breaker {
        /** The server sent the break effect itself: nothing to add. */
        SERVER_SENT,
        /** Another player's cracks were on the block: their game showed break particles. */
        OTHER_PLAYER,
        /** Nothing from the server: in recordings before 0.5.3 probably your own block. */
        UNKNOWN
    }

    /**
     * {@code serverEventUs}: time of the last 2001 at this position or {@code null}; {@code crackUs}: time of the
     * last cracks of another player at this position or {@code null}.
     */
    static Breaker whoBroke(long nowUs, Long serverEventUs, Long crackUs) {
        if (serverEventUs != null && within(nowUs, serverEventUs, SERVER_EVENT_US)) return Breaker.SERVER_SENT;
        if (crackUs != null && within(nowUs, crackUs, CRACKS_US)) return Breaker.OTHER_PLAYER;
        return Breaker.UNKNOWN;
    }

    private static boolean within(long now, long then, long window) {
        return now - then >= 0 && now - then < window;
    }
}

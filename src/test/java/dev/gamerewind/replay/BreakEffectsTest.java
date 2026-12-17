package dev.gamerewind.replay;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BreakEffectsTest {
    @Test
    void serverEffectWins() {
        assertEquals(BreakEffects.Breaker.SERVER_SENT, BreakEffects.whoBroke(1_000_000, 900_000L, 950_000L));
    }

    @Test
    void cracksOfAnotherPlayerWithoutServerEffect() {
        // Minemen: cracks, then the block becomes air, no World Event 2001
        assertEquals(BreakEffects.Breaker.OTHER_PLAYER, BreakEffects.whoBroke(10_000_000, null, 9_960_000L));
        // an old 2001 at the same place does not count
        assertEquals(BreakEffects.Breaker.OTHER_PLAYER, BreakEffects.whoBroke(10_000_000, 2_000_000L, 9_960_000L));
    }

    @Test
    void nothingFromTheServer() {
        assertEquals(BreakEffects.Breaker.UNKNOWN, BreakEffects.whoBroke(10_000_000, null, null));
        // cracks long ago (abandoned) or "in the future" after a jump back do not count
        assertEquals(BreakEffects.Breaker.UNKNOWN, BreakEffects.whoBroke(10_000_000, null, 5_000_000L));
        assertEquals(BreakEffects.Breaker.UNKNOWN, BreakEffects.whoBroke(10_000_000, null, 12_000_000L));
    }
}

package dev.gamerewind.replay;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class HealthScoreTest {
    @Test
    void recognisesHealthObjectives() {
        assertTrue(HealthScore.isHealthObjective("Health-Below", null, false)); // Minemen Club (recordings)
        assertTrue(HealthScore.isHealthObjective("x", "§c❤", false));
        assertTrue(HealthScore.isHealthObjective("x", "§4♥", false));
        assertTrue(HealthScore.isHealthObjective("x", "HP", false));
        assertTrue(HealthScore.isHealthObjective("hp_below", "", false));
        assertTrue(HealthScore.isHealthObjective("anything", "Kills", true)); // shown as hearts
    }

    @Test
    void otherObjectivesAreNotHealth() {
        assertFalse(HealthScore.isHealthObjective("Scoreboard", "§d§lEU Practice", false));
        assertFalse(HealthScore.isHealthObjective("kills", "Kills", false));
        assertFalse(HealthScore.isHealthObjective("whpvp", "Shop", false));
        assertFalse(HealthScore.isHealthObjective(null, null, false));
    }
}

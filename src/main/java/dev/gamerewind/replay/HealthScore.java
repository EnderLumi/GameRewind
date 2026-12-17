package dev.gamerewind.replay;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Health of other players from the scoreboard. Some servers hide the real health in the entity data of other
 * players (Minemen Club sends 0 or 1, measured in the client's recordings) but show it under the name or in the
 * tab list as a score (Minemen: objective "Health-Below" under the name, 0–20). Minecraft-independent, tested.
 */
public final class HealthScore {
    private HealthScore() {}

    private static final Pattern HP = Pattern.compile("(^|[^a-z])hp([^a-z]|$)");

    /** Does an objective (name, display name, shown as hearts?) show health? */
    public static boolean isHealthObjective(String name, String displayName, boolean shownAsHearts) {
        if (shownAsHearts) return true;
        return looksLikeHealth(name) || looksLikeHealth(displayName);
    }

    private static boolean looksLikeHealth(String s) {
        if (s == null || s.isEmpty()) return false;
        String t = s.replaceAll("§.", "").toLowerCase(Locale.ROOT);
        return t.contains("health") || t.contains("heart") || t.contains("❤") || t.contains("♥")
            || t.contains("leben") || HP.matcher(t).find();
    }
}

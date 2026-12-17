package dev.gamerewind.detect;

/** Where a detection rule looks (spec 7.3). Names as in {@code rules.json}. */
public enum DetectSource {
    /** Every line of a chat message (formatting removed, trimmed). */
    CHAT("chat"),
    /** A whole chat message, lines joined with {@code \n} (for patterns over several lines). */
    CHAT_MESSAGE("chatMessage"),
    TITLE("title"),
    SUBTITLE("subtitle"),
    /** Text above the hotbar (chat type 2). */
    ACTIONBAR("actionbar"),
    /** A changed line of the sidebar scoreboard. */
    SIDEBAR("sidebar"),
    /** A new world (Join Game, Respawn into another dimension, server switch). No regex. */
    WORLD_CHANGE("worldChange"),
    /** Hypixel only: the Mod API location says "in a game" (start) / no longer in that game (end). No regex. */
    HYPIXEL_GAME("hypixelGame");

    public final String jsonName;

    DetectSource(String jsonName) {
        this.jsonName = jsonName;
    }

    public static DetectSource of(String name) {
        for (DetectSource s : values()) if (s.jsonName.equalsIgnoreCase(name)) return s;
        return null;
    }

    /** Sources whose rules need a regex. */
    public boolean hasText() {
        return this != WORLD_CHANGE && this != HYPIXEL_GAME;
    }
}

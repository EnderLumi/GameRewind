package dev.gamerewind.detect;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * What is known about a detected game: the server (rule name) and details from the rules or the Hypixel location
 * ({@code mode}, {@code map}, {@code opponent}, {@code kit}, {@code gameType} …). Filled while the game runs, read
 * when the recording is saved. Client thread only.
 */
public final class GameInfo {
    private final String server;
    private final Map<String, String> details = new LinkedHashMap<>();
    private final long startedMs;

    public GameInfo(String server, long startedMs) {
        this.server = server;
        this.startedMs = startedMs;
    }

    public String server() {
        return server;
    }

    public long startedMs() {
        return startedMs;
    }

    public String get(String key) {
        return details.get(key);
    }

    public void put(String key, String value) {
        if (key != null && value != null && !value.isBlank()) details.put(key, value.trim());
    }

    public Map<String, String> details() {
        return Map.copyOf(details);
    }

    public void clear() {
        details.clear();
    }

    /** Whether you won (from the server's result rules): {@code WIN}, {@code LOSS}, {@code DRAW} or null. */
    public String result() {
        return details.get("result");
    }

    /**
     * What the game was, readable: the kit with the kind of match ("Fireball Fight (Unranked Match)", "Sumo (Event)";
     * only the mode if it names the kit: "Bed Fight Duel"), or a Hypixel mode with its game type
     * ({@code BEDWARS} + {@code BEDWARS_EIGHT_TWO} → "Bedwars Eight Two", {@code SKYWARS} + {@code SOLO_NORMAL} →
     * "Skywars Solo Normal").
     */
    public String modeLabel() {
        String kit = details.get("kit");
        String mode = details.getOrDefault("mode", "");
        if (kit != null) {
            String round = details.get("round"); // a tournament's round (0.9.5): "16th-Finals"
            if (mode.isEmpty()) return round == null ? kit : kit + " (" + round + ")";
            if (mode.toLowerCase(java.util.Locale.ROOT).contains(kit.toLowerCase(java.util.Locale.ROOT))) return mode;
            return kit + " (" + mode + (round == null ? "" : ", " + round) + ")";
        }
        String type = details.get("gameType");
        if (type != null && !mode.isEmpty() && !mode.toUpperCase(java.util.Locale.ROOT).startsWith(type.toUpperCase(java.util.Locale.ROOT))) {
            mode = type + "_" + mode;
        }
        return pretty(mode);
    }

    /** {@code BEDWARS_EIGHT_TWO} → "Bedwars Eight Two"; other text stays as it is. */
    static String pretty(String code) {
        if (code.isEmpty() || !code.matches("[A-Za-z0-9_]+") || !code.equals(code.toUpperCase(java.util.Locale.ROOT))) return code;
        StringBuilder b = new StringBuilder();
        for (String w : code.split("_")) {
            if (w.isEmpty()) continue;
            if (!b.isEmpty()) b.append(' ');
            b.append(w.charAt(0)).append(w.substring(1).toLowerCase(java.util.Locale.ROOT));
        }
        return b.toString();
    }

    /** One line for the popup: "Fireball Fight · Map Tropic · vs PlayerA". */
    public String summary(String mapWord, String vsWord) {
        StringBuilder b = new StringBuilder();
        String mode = modeLabel();
        if (!mode.isEmpty()) b.append(mode);
        String map = details.get("map");
        if (map != null) {
            if (!b.isEmpty()) b.append(" · ");
            b.append(mapWord).append(' ').append(map);
        }
        String opponent = details.get("opponent");
        if (opponent != null) {
            if (!b.isEmpty()) b.append(" · ");
            b.append(vsWord).append(' ').append(opponent);
        }
        return b.isEmpty() ? server : b.toString();
    }

    @Override
    public String toString() {
        return server + " " + details;
    }
}

package dev.gamerewind.detect;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Matcher;

/**
 * Game detection for one server connection (spec 7.1): {@code IDLE → IN_GAME → (ENDING) → IDLE}. Fed with what
 * the game already decoded (chat, titles, sidebar, world changes, the Hypixel location) – purely passive, nothing
 * is ever sent. Minecraft-independent; client thread only.
 */
public final class GameDetector {
    /** What to do on servers without rules (setting). */
    public enum Fallback { NONE, EVERY_WORLD }

    public enum State { IDLE, IN_GAME, ENDING }

    /**
     * On a server whose rules know its start message (a GAME_START marker): a game without any marker (no start
     * message, no kill …) that ended this soon is a match that never began (M7, Minemen: 60 of 650 matches – the
     * opponent left during the 5-s countdown, or you were queued again; all ended within 4 s). A real match is at
     * least the countdown plus play. The time limit keeps recordings if a server ever changes its start message.
     */
    public static final long NEVER_BEGAN_WITHIN_MS = 15_000;

    /**
     * Every server, every game (client, 0.9.1: "generell für Game-Recordings …, dass wenn es weniger als 10 Sekunden
     * sind, es nicht aufgenommen wird"): a game that ended this soon after its start is not kept – also when something
     * happened in it (0.9.0 still kept those; in his logs 6 of 529 Minemen games, decided within 5 s of the
     * countdown). 9 s since 0.9.7 (client: "Stell die Minimalzeit für Games auf 9 Sekunden um"); games a server's rules
     * name in {@code shortGames} (Sumo) are kept at any length once they began.
     */
    public static final long SHORT_GAME_MS = 9_000;

    public interface Listener {
        void gameStarted(GameInfo info, String cause);

        void gameEnded(GameInfo info, String reason);

        /**
         * The match never began (see {@link #NEVER_BEGAN_WITHIN_MS}, {@link #SHORT_GAME_MS}): its recording is not
         * worth keeping.
         */
        void gameCancelled(GameInfo info, String reason);

        void marker(String type, String label);
    }

    /** The Hypixel Mod API location (through OneConfig's HypixelUtils). Fields may be null. */
    public record HypixelLocation(String serverName, String gameType, String lobbyName, String mode, String map) {
        /** A game server: has a mode, is no lobby, and is not an endless world (SkyBlock, Housing …). */
        public boolean isGame(Set<String> ignoreGameTypes) {
            if (mode == null || mode.isBlank() || lobbyName != null || "LOBBY".equalsIgnoreCase(mode)) return false;
            return gameType == null || !ignoreGameTypes.contains(gameType.toUpperCase(Locale.ROOT));
        }
    }

    private final ServerRules rules;
    private final Fallback fallback;
    private final Listener listener;
    private final Consumer<String> debug;

    private State state = State.IDLE;
    private GameInfo game;
    private final GameInfo pending = new GameInfo("", 0); // details seen before the game (e.g. the queued kit)
    private final boolean hasStartMarker; // the rules know the server's "the match begins now" message
    private boolean begun;                // … and it (or any other marker) came in this game
    private long endAtMs, endSeenMs;
    private String endReason;
    private String hypixelServer;
    private boolean inMessage, startedInMessage;

    /**
     * {@code rules}: the rules of this server (already {@link ServerRules#forPlayer}), or null for an unknown
     * server; {@code debug}: receives every decision (may be null).
     */
    public GameDetector(ServerRules rules, Fallback fallback, Listener listener, Consumer<String> debug) {
        this.rules = rules;
        this.fallback = fallback == null ? Fallback.NONE : fallback;
        this.listener = listener;
        this.debug = debug;
        boolean marker = false;
        if (rules != null) for (ServerRules.Rule r : rules.markers()) marker |= "GAME_START".equals(r.markerType());
        this.hasStartMarker = marker;
    }

    public State state() {
        return state;
    }

    /** The running (or ending) game, or null. */
    public GameInfo game() {
        return game;
    }

    public ServerRules rules() {
        return rules;
    }

    // ------------------------------------------------------------------ input

    /** A chat message (raw text with § codes, may have several lines); type 2 (above the hotbar) → action bar. */
    public void chat(String raw, boolean actionBar, long nowMs) {
        if (raw == null) return;
        if (actionBar) {
            text(DetectSource.ACTIONBAR, plain(raw).trim(), nowMs);
            return;
        }
        List<String> lines = lines(raw);
        if (lines.isEmpty()) return;
        inMessage = true;
        startedInMessage = false;
        try {
            for (String line : lines) text(DetectSource.CHAT, line, nowMs);
            text(DetectSource.CHAT_MESSAGE, String.join("\n", lines), nowMs);
        } finally {
            inMessage = false;
        }
    }

    public void title(String raw, boolean subtitle, long nowMs) {
        if (raw == null) return;
        String t = plain(raw).trim();
        if (!t.isEmpty()) text(subtitle ? DetectSource.SUBTITLE : DetectSource.TITLE, t, nowMs);
    }

    /** A sidebar line that changed. */
    public void sidebar(String raw, long nowMs) {
        if (raw == null) return;
        String t = plain(raw).trim();
        if (!t.isEmpty()) text(DetectSource.SIDEBAR, t, nowMs);
    }

    /** One line of text from a source with text. */
    public void text(DetectSource source, String text, long nowMs) {
        if (rules == null || text == null) return;
        for (ServerRules.Rule r : rules.info()) {
            Matcher m = r.match(source, text);
            if (m == null) continue;
            if (r.withinMs() > 0) { // only right after the start of a game ("withinS")
                if (state == State.IN_GAME && nowMs - game.startedMs() <= r.withinMs()) capture(m, game);
                continue;
            }
            // after the end (ENDING) details belong to the next game: Minemen sends the next queue message
            // ("Bed Fight … Searching for match") within a second of "Match Results" (detection log, 0.6.1)
            capture(m, state == State.IN_GAME ? game : pending);
        }
        if (state != State.IDLE) {
            for (ServerRules.Rule r : rules.result()) {
                if (r.match(source, text) == null) continue;
                // the last one counts: Hypixel Bed Wars "You will no longer respawn!" … your team still wins (VICTORY!)
                if (!r.kind().equals(game.get("result"))) log("result " + r.kind() + ": " + text);
                game.put("result", r.kind());
                break;
            }
        }
        for (ServerRules.Rule r : rules.start()) {
            Matcher m = r.match(source, text);
            if (m == null) continue;
            if (inMessage && startedInMessage) return; // one message starts one game (a line and the whole message may both match)
            if (state != State.IDLE) endNow(reasonOr("the next game started"), nowMs);
            start(nowMs, source.jsonName + " \"" + text.replace("\n", " / ") + "\"", m);
            for (Map.Entry<String, String> e : r.set().entrySet()) game.put(e.getKey(), e.getValue());
            if (inMessage) startedInMessage = true;
            return;
        }
        if (state != State.IN_GAME) return;
        for (ServerRules.Rule r : rules.markers()) {
            if (r.match(source, text) != null) {
                begun = true; // the start message, or a kill, death, point … – the match is on
                log("marker " + r.markerType() + ": " + text);
                listener.marker(r.markerType(), text);
                break;
            }
        }
        for (ServerRules.Rule r : rules.end()) {
            if (r.match(source, text) != null) {
                endSoon(nowMs, source.jsonName + " \"" + text + "\"");
                return;
            }
        }
    }

    /** A new world: Join Game, a Respawn into another dimension (server switches behind a proxy). */
    public void worldChange(long nowMs) {
        if (rules == null) {
            if (fallback != Fallback.EVERY_WORLD) return;
            if (state != State.IDLE) endNow(reasonOr("new world"), nowMs);
            start(nowMs, "new world (setting: every world is a recording)", null);
            return;
        }
        if (state != State.IDLE && has(rules.end(), DetectSource.WORLD_CHANGE)) endNow(reasonOr("new world"), nowMs);
        if (state == State.IDLE && has(rules.start(), DetectSource.WORLD_CHANGE)) start(nowMs, "new world", null);
    }

    public void hypixel(HypixelLocation loc, long nowMs) {
        if (rules == null || loc == null) return;
        boolean isGame = loc.isGame(rules.ignoreGameTypes());
        log("hypixel location: server " + loc.serverName() + ", type " + loc.gameType() + ", lobby " + loc.lobbyName()
            + ", mode " + loc.mode() + ", map " + loc.map() + (isGame ? " → a game" : " → no game"));
        if (state != State.IDLE && has(rules.end(), DetectSource.HYPIXEL_GAME)
            && (!isGame || hypixelServer == null || !hypixelServer.equals(loc.serverName()))) {
            endNow(reasonOr(isGame ? "next game (Hypixel location)" : "left the game (Hypixel location)"), nowMs);
        }
        if (state == State.IDLE && isGame && has(rules.start(), DetectSource.HYPIXEL_GAME)) {
            pending.put("gameType", loc.gameType());
            pending.put("mode", loc.mode());
            pending.put("map", loc.map());
            start(nowMs, "Hypixel game " + loc.mode() + " on " + loc.serverName(), null);
            hypixelServer = loc.serverName();
        }
    }

    public void disconnect(long nowMs) {
        if (state != State.IDLE) endNow(reasonOr("disconnected"), nowMs);
    }

    /** Every client tick: ends a game whose end delay has passed. */
    public void tick(long nowMs) {
        if (state == State.ENDING && nowMs >= endAtMs) endNow(endReason, nowMs);
    }

    // ------------------------------------------------------------------ state changes

    private void start(long nowMs, String cause, Matcher m) {
        game = new GameInfo(rules == null ? "" : rules.name(), nowMs);
        for (Map.Entry<String, String> e : pending.details().entrySet()) game.put(e.getKey(), e.getValue());
        pending.clear();
        if (m != null) capture(m, game);
        state = State.IN_GAME;
        begun = false;
        log("game started: " + cause);
        listener.gameStarted(game, cause);
    }

    private void endSoon(long nowMs, String reason) {
        long delay = rules == null ? 0 : rules.endDelayMs();
        if (delay <= 0) {
            endNow(reason, nowMs);
            return;
        }
        state = State.ENDING;
        endSeenMs = nowMs;
        endAtMs = nowMs + delay;
        endReason = reason;
        log("game ends in " + delay / 1000 + " s: " + reason);
    }

    /**
     * The reason for ending now: a game that is already ENDING keeps the reason that ended it (Minemen: "Match Results",
     * then "Play again" starts the next game within the 3-s end delay — 392 of 650 matches in the logs, M7).
     */
    private String reasonOr(String now) {
        return state == State.ENDING && endReason != null ? endReason : now;
    }

    private void endNow(String reason, long nowMs) {
        if (state == State.IDLE) return;
        GameInfo g = game;
        long endedMs = state == State.ENDING ? endSeenMs : nowMs;
        long length = endedMs - g.startedMs();
        boolean shortKept = begun && length < SHORT_GAME_MS && rules.keepsShort(g); // Sumo (0.9.7)
        boolean neverBegan = length < SHORT_GAME_MS && !shortKept // the client's rule, for every game
            || hasStartMarker && !begun && length < rules.neverBeganWithinMs();
        state = State.IDLE;
        game = null;
        hypixelServer = null;
        if (neverBegan) {
            log(length < SHORT_GAME_MS ? "game cancelled, shorter than " + SHORT_GAME_MS / 1000 + " s: " + reason
                : "game cancelled, the match never began: " + reason);
            listener.gameCancelled(g, reason);
        } else {
            if (shortKept) {
                log(String.format(java.util.Locale.ROOT, "game kept although shorter than %d s (%.1f s, %s: shortGames)",
                    SHORT_GAME_MS / 1000, length / 1000.0, g.modeLabel()));
            }
            log("game ended: " + reason);
            listener.gameEnded(g, reason);
        }
    }

    private static void capture(Matcher m, GameInfo into) {
        if (into == null) return;
        for (Map.Entry<String, Integer> g : m.pattern().namedGroups().entrySet()) {
            into.put(g.getKey(), m.group(g.getValue()));
        }
    }

    private static boolean has(List<ServerRules.Rule> rules, DetectSource source) {
        for (ServerRules.Rule r : rules) if (r.is(source)) return true;
        return false;
    }

    private void log(String s) {
        if (debug != null) debug.accept(s);
    }

    // ------------------------------------------------------------------ text helpers

    /** Removes Minecraft's formatting codes (§ + one character). */
    public static String plain(String s) {
        if (s.indexOf('§') < 0) return s;
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '§') {
                i++;
                continue;
            }
            b.append(c);
        }
        return b.toString();
    }

    /** The non-empty lines of a message, formatting removed, trimmed. */
    public static List<String> lines(String raw) {
        List<String> out = new ArrayList<>();
        for (String l : plain(raw).split("\n")) {
            String t = l.trim();
            if (!t.isEmpty()) out.add(t);
        }
        return out;
    }
}

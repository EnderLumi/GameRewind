package dev.gamerewind.detect;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * The detection rules of one server (spec 7.3): when a game starts and ends, which timeline markers to set and
 * which details (mode, map, opponent …) to remember. Regexes are compiled once per connection
 * ({@link #forPlayer}: {@code {player}} becomes your own name).
 */
public record ServerRules(
    String name,
    Pattern address,
    List<Rule> start,
    List<Rule> end,
    List<Rule> info,
    List<Rule> markers,
    /** Whether you won: the last line in the game that matches one of these decides (WIN, LOSS, DRAW). */
    List<Rule> result,
    long endDelayMs,
    Set<String> ignoreGameTypes,
    /** With a GAME_START marker: a game without any marker that ends within this time never began (default 15 s). */
    long neverBeganWithinMs,
    /**
     * Games kept at any length once they began (0.9.7, {@code "shortGames": ["\\bSumo\\b"]}): matched against
     * what the game was ({@link GameInfo#modeLabel}), case ignored. Minemen's Sumo rounds are often decided within a
     * few seconds of "Match started!" – 4 of his 7 Sumo games on 16 Dec 2026 ended 8.2–9.9 s after the match header.
     */
    List<Pattern> shortGames
) {
    /** Is {@code info} a game of a kind that is kept however short it was (once it began)? */
    public boolean keepsShort(GameInfo info) {
        if (info == null || shortGames.isEmpty()) return false;
        String label = info.modeLabel();
        for (Pattern p : shortGames) if (p.matcher(label).find()) return true;
        return false;
    }

    /**
     * One rule. {@code regex} is the text from the file; {@code pattern} is null for sources without text;
     * {@code kind}: the marker type of a marker rule, the result (WIN, LOSS, DRAW) of a result rule; {@code set}:
     * fixed game details a start rule gives its game ({@code "set": {"mode": "Event"}}); {@code withinMs}: an info rule
     * that counts only this long after the start of a game, never for the next one ({@code "withinS": 2}, 0.9.5 –
     * Minemen sends a tournament match's map and opponent as lines of their own, like those of a duel request that
     * can come at any time).
     */
    public record Rule(DetectSource source, String regex, Pattern pattern, String kind, Map<String, String> set,
                       long withinMs) {
        public Rule(DetectSource source, String regex, Pattern pattern, String kind) {
            this(source, regex, pattern, kind, Map.of(), 0);
        }

        public String markerType() {
            return kind;
        }

        /** The match of this rule in {@code text}, or null. */
        public Matcher match(DetectSource from, String text) {
            if (from != source) return null;
            if (pattern == null) return null;
            Matcher m = pattern.matcher(text);
            return m.find() ? m : null;
        }

        public boolean is(DetectSource from) {
            return from == source && pattern == null;
        }
    }

    /** Groups that are remembered as game details when they are named in a regex. */
    public static final List<String> INFO_FIELDS = List.of("mode", "map", "opponent", "team", "kit");

    /** The values of a result rule. */
    public static final List<String> RESULTS = List.of("WIN", "LOSS", "DRAW");

    public boolean matchesAddress(String serverAddress) {
        return serverAddress != null && address.matcher(normalizeAddress(serverAddress)).find();
    }

    /** {@code mc.minemen.club:25565} → {@code mc.minemen.club}. */
    public static String normalizeAddress(String a) {
        String s = a.trim().toLowerCase(java.util.Locale.ROOT);
        int colon = s.lastIndexOf(':');
        if (colon > 0 && s.indexOf(':') == colon) s = s.substring(0, colon); // not IPv6
        if (s.endsWith(".")) s = s.substring(0, s.length() - 1);
        return s;
    }

    /** The same rules with {@code {player}} replaced by your (regex-quoted) name. */
    public ServerRules forPlayer(String playerName) {
        String quoted = Pattern.quote(playerName == null ? "" : playerName);
        return new ServerRules(name, address, recompile(start, quoted), recompile(end, quoted), recompile(info, quoted),
            recompile(markers, quoted), recompile(result, quoted), endDelayMs, ignoreGameTypes, neverBeganWithinMs,
            shortGames);
    }

    private static List<Rule> recompile(List<Rule> rules, String quotedName) {
        List<Rule> out = new ArrayList<>(rules.size());
        for (Rule r : rules) {
            if (r.regex() == null || !r.regex().contains("{player}")) {
                out.add(r);
                continue;
            }
            String rx = r.regex().replace("{player}", quotedName);
            try {
                out.add(new Rule(r.source(), r.regex(), Pattern.compile(rx), r.kind(), r.set(), r.withinMs()));
            } catch (PatternSyntaxException e) {
                // checked when the file was read (with a placeholder name); cannot happen for a quoted name
            }
        }
        return List.copyOf(out);
    }

    /** Uses the rules in {@code source}: start/end/markers/info need the given source names. */
    public boolean uses(DetectSource source) {
        for (List<Rule> list : List.of(start, end, info, markers, result)) {
            for (Rule r : list) if (r.source() == source) return true;
        }
        return false;
    }
}

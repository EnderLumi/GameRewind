package dev.gamerewind.detect;

import dev.gamerewind.core.JsonReader;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * All server rules (spec 7.3), read from JSON. The shipped rules are {@code assets/gamerewind/rules.default.json};
 * a {@code rules.json} written by the user replaces them, files in {@code servers/} add servers ({@link #merge}).
 * Broken rules are skipped with a message (never thrown).
 */
public final class RuleSet {
    public static final String DEFAULT_RESOURCE = "/assets/gamerewind/rules.default.json";

    private final List<ServerRules> servers;
    private final List<String> problems;

    private RuleSet(List<ServerRules> servers, List<String> problems) {
        this.servers = List.copyOf(servers);
        this.problems = List.copyOf(problems);
    }

    public List<ServerRules> servers() {
        return servers;
    }

    /** What could not be read (shown in the log). */
    public List<String> problems() {
        return problems;
    }

    /** The rules of the first server whose address pattern matches, or null. */
    public ServerRules forAddress(String address) {
        for (ServerRules s : servers) if (s.matchesAddress(address)) return s;
        return null;
    }

    public ServerRules byName(String name) {
        for (ServerRules s : servers) if (s.name().equalsIgnoreCase(name)) return s;
        return null;
    }

    public static String defaultJson() {
        try (InputStream in = RuleSet.class.getResourceAsStream(DEFAULT_RESOURCE)) {
            if (in == null) return "{\"servers\":[]}";
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "{\"servers\":[]}";
        }
    }

    public static RuleSet defaults() {
        return parse(defaultJson());
    }

    /**
     * Rules from JSON: {@code {"servers": [ … ]}} (the shipped file, {@code rules.json}) or one server object
     * ({@code {"name": …, "addressRegex": …}} – a file in {@code servers/}).
     */
    @SuppressWarnings("unchecked")
    public static RuleSet parse(String json) {
        List<ServerRules> out = new ArrayList<>();
        List<String> problems = new ArrayList<>();
        Map<String, Object> root;
        try {
            Object v = JsonReader.parse(json);
            if (!(v instanceof Map<?, ?> m)) throw new IllegalArgumentException("not a JSON object");
            root = (Map<String, Object>) m;
        } catch (IllegalArgumentException e) {
            problems.add("rules: " + e.getMessage());
            return new RuleSet(out, problems);
        }
        if (root.get("servers") instanceof List<?> list) {
            for (Object o : list) {
                if (o instanceof Map<?, ?> sm) server((Map<String, Object>) sm, out, problems);
            }
        } else if (root.containsKey("addressRegex")) {
            server(root, out, problems);
        } else {
            problems.add("rules: \"servers\" list missing");
        }
        return new RuleSet(out, problems);
    }

    /**
     * Your own servers first, then the shipped ones (0.9.4: "ein System, dass es einfach ermöglicht noch weitere
     * Server hinzuzufügen"): a server of yours with the name of a shipped one replaces it; for an address the first
     * server that matches counts, so yours win. Problems: only those of merging (each set keeps its own).
     */
    public static RuleSet merge(List<RuleSet> own, RuleSet shipped) {
        List<ServerRules> out = new ArrayList<>();
        List<String> problems = new ArrayList<>();
        Set<String> names = new LinkedHashSet<>();
        for (RuleSet r : own) {
            for (ServerRules s : r.servers()) {
                if (names.add(s.name().toLowerCase(Locale.ROOT))) out.add(s);
                else problems.add(s.name() + ": a second server of this name is left out");
            }
        }
        for (ServerRules s : shipped.servers()) {
            if (names.add(s.name().toLowerCase(Locale.ROOT))) out.add(s);
        }
        return new RuleSet(out, problems);
    }

    private static void server(Map<String, Object> s, List<ServerRules> out, List<String> problems) {
        String name = JsonReader.string(s, "name", "?");
        String addr = JsonReader.string(s, "addressRegex", null);
        if (addr == null) {
            problems.add(name + ": addressRegex missing");
            return;
        }
        Pattern address;
        try {
            address = Pattern.compile(addr, Pattern.CASE_INSENSITIVE);
        } catch (PatternSyntaxException e) {
            problems.add(name + ": addressRegex: " + e.getDescription());
            return;
        }
        long delay = Math.max(0, Math.min(60, JsonReader.number(s, "endDelayS", 0))) * 1000L;
        long neverBegan = Math.max(0, Math.min(3600, JsonReader.number(s, "neverBeganWithinS",
            GameDetector.NEVER_BEGAN_WITHIN_MS / 1000))) * 1000L;
        Set<String> ignore = new LinkedHashSet<>();
        if (s.get("ignoreGameTypes") instanceof List<?> ig) {
            for (Object t : ig) if (t instanceof String str) ignore.add(str.toUpperCase(Locale.ROOT));
        }
        List<Pattern> shortGames = new ArrayList<>();
        if (s.get("shortGames") instanceof List<?> sg) {
            for (Object o : sg) {
                if (!(o instanceof String rx)) continue;
                try {
                    shortGames.add(Pattern.compile(rx, Pattern.CASE_INSENSITIVE));
                } catch (PatternSyntaxException e) {
                    problems.add(name + " shortGames: " + e.getDescription());
                }
            }
        }
        out.add(new ServerRules(name, address, rules(name, "start", s, problems), rules(name, "end", s, problems),
            rules(name, "info", s, problems), rules(name, "markers", s, problems), rules(name, "result", s, problems),
            delay, Set.copyOf(ignore), neverBegan, List.copyOf(shortGames)));
    }

    @SuppressWarnings("unchecked")
    private static List<ServerRules.Rule> rules(String server, String key, Map<String, Object> s, List<String> problems) {
        List<ServerRules.Rule> out = new ArrayList<>();
        if (!(s.get(key) instanceof List<?> list)) return out;
        for (Object o : list) {
            if (!(o instanceof Map<?, ?> rm)) continue;
            Map<String, Object> r = (Map<String, Object>) rm;
            String src = JsonReader.string(r, "source", "");
            DetectSource source = DetectSource.of(src);
            if (source == null) {
                problems.add(server + " " + key + ": unknown source '" + src + "'");
                continue;
            }
            String regex = JsonReader.string(r, "regex", null);
            Pattern pattern = null;
            if (source.hasText()) {
                if (regex == null) {
                    problems.add(server + " " + key + ": " + src + " needs a regex");
                    continue;
                }
                try {
                    // checked with a placeholder name; compiled again with the real name per connection
                    pattern = Pattern.compile(regex.replace("{player}", Pattern.quote("Player")));
                } catch (PatternSyntaxException e) {
                    problems.add(server + " " + key + ": regex " + regex + ": " + e.getDescription());
                    continue;
                }
            }
            String kind;
            if (key.equals("result")) {
                kind = JsonReader.string(r, "result", "").toUpperCase(Locale.ROOT);
                if (!ServerRules.RESULTS.contains(kind)) {
                    problems.add(server + " result: \"result\" must be WIN, LOSS or DRAW");
                    continue;
                }
            } else {
                kind = JsonReader.string(r, "type", "OTHER").toUpperCase(Locale.ROOT);
            }
            Map<String, String> set = new LinkedHashMap<>();
            if (r.get("set") instanceof Map<?, ?> sm) {
                for (Map.Entry<?, ?> e : sm.entrySet()) {
                    if (e.getKey() instanceof String k && e.getValue() instanceof String v) set.put(k, v);
                }
            }
            long withinMs = Math.max(0, Math.min(3600, JsonReader.number(r, "withinS", 0))) * 1000L;
            out.add(new ServerRules.Rule(source, regex, pattern, kind, Map.copyOf(set), withinMs));
        }
        return List.copyOf(out);
    }
}

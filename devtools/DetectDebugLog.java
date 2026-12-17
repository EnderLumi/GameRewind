import dev.gamerewind.detect.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 0.9.4: the shipped detection rules over the client's {@code gamerewind-detect.log} (setting "Erkennungs-Debug-Log"):
 * feeds every chat line, action bar, title, sidebar line, world change and Hypixel location again, in order with
 * its time, and prints each game with its details and result – then counts the labels and results. The log has
 * what the game saw, so this checks new rules against weeks of real games. Usage: DetectDebugLog file [--games]
 */
public class DetectDebugLog {
    static final Pattern LINE = Pattern.compile("^(\\d\\d):(\\d\\d):(\\d\\d)\\.(\\d{3})  (.*)$");
    static final Pattern CONNECT = Pattern.compile("^=== connected to (\\S+) as (\\S+);");
    static final Pattern HYPIXEL = Pattern.compile("^→ hypixel location: server (.*?), type (.*?), lobby (.*?), mode (.*?), map (.*?) → ");

    public static void main(String[] a) throws Exception {
        boolean games = Arrays.asList(a).contains("--games");
        RuleSet set = RuleSet.defaults();
        if (!set.problems().isEmpty()) System.out.println("PROBLEMS " + set.problems());
        List<String> lines = Files.readAllLines(Path.of(a[0]), StandardCharsets.UTF_8);
        long[] now = {0};
        String[] server = {""};
        Map<String, Integer> labels = new TreeMap<>(), results = new TreeMap<>();
        List<String> unknown = new ArrayList<>();
        int[] kept = {0}, cancelled = {0};
        GameDetector.Listener l = new GameDetector.Listener() {
            public void gameStarted(GameInfo info, String cause) { }
            public void gameEnded(GameInfo info, String reason) {
                kept[0]++;
                String s = server[0].contains("hypixel") ? "Hypixel" : "Minemen";
                labels.merge(s + " | " + info.modeLabel(), 1, Integer::sum);
                results.merge(s + " | " + info.result(), 1, Integer::sum);
                String line = String.format("%s %-9s %-44s %-5s vs %-16s %s", clock(info.startedMs()), s,
                    info.modeLabel(), info.result(), info.get("opponent"), reason);
                if (games) System.out.println(line);
                if (info.result() == null) unknown.add(line);
            }
            public void gameCancelled(GameInfo info, String reason) { cancelled[0]++; }
            public void marker(String type, String label) { }
        };
        GameDetector d = null;
        long day = 0, last = -1;
        for (String raw : lines) {
            Matcher m = LINE.matcher(raw);
            if (!m.matches()) continue;
            long t = ((Long.parseLong(m.group(1)) * 60 + Long.parseLong(m.group(2))) * 60 + Long.parseLong(m.group(3))) * 1000
                + Long.parseLong(m.group(4));
            if (last >= 0 && t + day < last - 3_600_000) day += 86_400_000;
            t += day;
            last = t;
            now[0] = t;
            String rest = m.group(5);
            if (d != null) d.tick(t);
            Matcher c = CONNECT.matcher(rest);
            if (c.find()) {
                if (d != null) d.disconnect(t);
                server[0] = c.group(1);
                ServerRules r = set.forAddress(c.group(1));
                d = new GameDetector(r == null ? null : r.forPlayer(c.group(2)), GameDetector.Fallback.NONE, l, null);
                continue;
            }
            if (d == null) continue;
            if (rest.equals("disconnected")) {
                d.disconnect(t);
                d = null;
            } else if (rest.startsWith("chat: ")) {
                d.chat(rest.substring(6).replace(" ⏎ ", "\n"), false, t);
            } else if (rest.startsWith("actionbar: ")) {
                d.chat(rest.substring(11), true, t);
            } else if (rest.startsWith("title: ")) {
                d.title(rest.substring(7), false, t);
            } else if (rest.startsWith("subtitle: ")) {
                d.title(rest.substring(10), true, t);
            } else if (rest.startsWith("sidebar: ")) {
                d.sidebar(rest.substring(9), t);
            } else if (rest.startsWith("world change")) {
                d.worldChange(t);
            } else {
                Matcher h = HYPIXEL.matcher(rest);
                if (h.find()) d.hypixel(new GameDetector.HypixelLocation(nul(h.group(1)), nul(h.group(2)), nul(h.group(3)),
                    nul(h.group(4)), nul(h.group(5))), t);
            }
        }
        if (d != null) d.disconnect(now[0] + 1);
        System.out.println("games kept " + kept[0] + ", thrown away " + cancelled[0]);
        System.out.println("-- labels");
        labels.forEach((k, v) -> System.out.printf("%5d  %s%n", v, k));
        System.out.println("-- results");
        results.forEach((k, v) -> System.out.printf("%5d  %s%n", v, k));
        System.out.println("-- games without a result");
        unknown.forEach(System.out::println);
    }

    static String nul(String s) {
        return s.equals("null") ? null : s;
    }

    static String clock(long ms) {
        long s = ms / 1000;
        return String.format("d%d %02d:%02d:%02d", s / 86400, s / 3600 % 24, s / 60 % 60, s % 60);
    }
}

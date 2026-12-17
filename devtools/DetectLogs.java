import dev.gamerewind.detect.*;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;
import java.util.zip.GZIPInputStream;

/**
 * The shipped detection rules over the client's Minecraft logs (M7): every "[CHAT]" message of a server session
 * (multi-line messages joined back, chat while a replay was open left out – Minecraft logs a replay's chat too)
 * goes through a GameDetector like in the game. Also reads logs/gamerewind-detect.log (with titles and world
 * changes). Prints every game (start, length, end reason, details) and a summary; matches that never began
 * (GameDetector.Listener#gameCancelled – their recording is thrown away) are counted apart.
 * Usage: DetectLogs [--quiet] file.log|file.log.gz|gamerewind-detect.log ...
 * --quiet prints only games shorter than 10 s or longer than 10 min.
 */
public class DetectLogs {
    static final Pattern LOG = Pattern.compile("^\\[(\\d\\d):(\\d\\d):(\\d\\d)\\] \\[[^\\]]*\\]: (.*)$");
    static final Pattern HYPIXEL = Pattern.compile("server (\\S+), type (\\S+), lobby (\\S+), mode (\\S+), map (.+?) → ");

    static String nul(String s) {
        return s == null || s.equals("null") ? null : s;
    }

    static final Pattern DETECT = Pattern.compile("^(\\d\\d):(\\d\\d):(\\d\\d)\\.(\\d{3})  (.*)$");

    static final Map<String, Integer> reasons = new TreeMap<>();
    static final Map<String, Integer> cancelReasons = new TreeMap<>();
    static int games, shortGames, longGames, cancelled;
    static boolean quiet;
    static long now;
    static String file;

    public static void main(String[] a) throws Exception {
        RuleSet set = RuleSet.defaults();
        if (!set.problems().isEmpty()) System.out.println("rule problems: " + set.problems());
        for (String f : a) {
            if (f.equals("--quiet")) { quiet = true; continue; }
            file = Path.of(f).getFileName().toString();
            if (f.endsWith("gamerewind-detect.log")) detectLog(set, Path.of(f));
            else minecraftLog(set, Path.of(f));
        }
        System.out.println("== games: " + games + " (shorter than 10 s: " + shortGames + ", longer than 10 min: " + longGames + ")");
        System.out.println("   ended by: " + reasons);
        System.out.println("== never began (recording thrown away): " + cancelled + ", ended by: " + cancelReasons);
        if (chatNanos.size() > 1000) {
            List<Long> warm = new ArrayList<>(chatNanos.subList(1000, chatNanos.size()));
            Collections.sort(warm);
            System.out.printf("   after the first 1000 lines: 99 %% %.1f µs, 99.9 %% %.1f µs, max %.1f µs%n",
                warm.get(warm.size() * 99 / 100) / 1e3, warm.get(warm.size() * 999 / 1000) / 1e3, warm.get(warm.size() - 1) / 1e3);
        }
        if (!chatNanos.isEmpty()) {
            Collections.sort(chatNanos);
            long sum = 0;
            for (long n : chatNanos) sum += n;
            int n = chatNanos.size();
            System.out.printf("== client-thread cost of the detection per chat line (M9): %d lines, mean %.1f µs, median %.1f µs, "
                + "99 %% %.1f µs, max %.1f µs (the first lines include the JIT warm-up)%n", n, sum / 1e3 / n,
                chatNanos.get(n / 2) / 1e3, chatNanos.get(n * 99 / 100) / 1e3, chatNanos.get(n - 1) / 1e3);
        }
    }

    static final List<Long> chatNanos = new ArrayList<>();

    /** GameDetector.chat with its time measured (M9 performance report). */
    static void timedChat(GameDetector d, String text, long now) {
        long t0 = System.nanoTime();
        d.chat(text, false, now);
        long dt = System.nanoTime() - t0;
        chatNanos.add(dt);
        if (dt > 2_000_000 && chatNanos.size() > 1000 && System.getenv("SLOW") != null) {
            System.out.printf("slow chat line (%.1f ms, %d chars): %s%n", dt / 1e6, text.length(),
                text.length() > 80 ? text.substring(0, 80) + "…" : text);
        }
    }

    static GameDetector detector(RuleSet set, String server, String player) {
        ServerRules r = set.forAddress(server);
        if (r == null) return null;
        return new GameDetector(r.forPlayer(player), GameDetector.Fallback.NONE, new GameDetector.Listener() {
            public void gameStarted(GameInfo info, String cause) { }
            public void gameEnded(GameInfo info, String reason) {
                long secs = (now - info.startedMs()) / 1000;
                games++;
                if (secs < 10) shortGames++;
                if (secs > 600) longGames++;
                String key = reason.replaceAll("\"[^\"]*\"", "\"…\"").replaceAll("\\d+", "N");
                if (reason.contains("\"")) key = reason.replaceAll("\\d+", "N");
                reasons.merge(key, 1, Integer::sum);
                if (!quiet || secs < 10 || secs > 600) {
                    System.out.printf("%s %s  %3d s  %-45s %s%n", file, clock(info.startedMs()), secs, reason, info.details());
                }
            }
            public void gameCancelled(GameInfo info, String reason) {
                cancelled++;
                cancelReasons.merge(reason.replaceAll("\\d+", "N"), 1, Integer::sum);
                if (!quiet) System.out.printf("%s %s  %3d s  never began: %-32s %s%n", file, clock(info.startedMs()),
                    (now - info.startedMs()) / 1000, reason, info.details());
            }
            public void marker(String type, String label) { }
        }, null);
    }

    static String clock(long ms) {
        long s = ms / 1000;
        return String.format("%02d:%02d:%02d", s / 3600 % 24, s / 60 % 60, s % 60);
    }

    static BufferedReader open(Path p) throws IOException {
        InputStream in = Files.newInputStream(p);
        if (p.toString().endsWith(".gz")) in = new GZIPInputStream(in);
        return new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
    }

    static void minecraftLog(RuleSet set, Path p) throws IOException {
        GameDetector d = null;
        String player = "?";
        StringBuilder msg = null;
        long msgTime = 0;
        try (BufferedReader r = open(p)) {
            String line;
            while ((line = r.readLine()) != null) {
                Matcher m = LOG.matcher(line);
                if (!m.matches()) {
                    if (msg != null) msg.append('\n').append(line);
                    continue;
                }
                if (msg != null && d != null) { now = msgTime; d.tick(now); timedChat(d, msg.toString(), now); }
                msg = null;
                now = (Integer.parseInt(m.group(1)) * 3600L + Integer.parseInt(m.group(2)) * 60L + Integer.parseInt(m.group(3))) * 1000L;
                if (d != null) d.tick(now);
                String body = m.group(4);
                Matcher user = Pattern.compile("Setting user: (\\S+)").matcher(body);
                if (user.find()) player = user.group(1);
                Matcher c = Pattern.compile("Connecting to ([^,\\s]+)").matcher(body);
                if (c.find()) {
                    if (d != null) d.disconnect(now);
                    d = detector(set, c.group(1), player);
                    continue;
                }
                if (body.startsWith("Replay opened") || body.startsWith("Replay started at") || body.startsWith("Stopping!")) {
                    if (d != null) d.disconnect(now);
                    d = null; // a replay's chat is no live chat
                    continue;
                }
                if (body.startsWith("[CHAT] ") && d != null) {
                    msg = new StringBuilder(body.substring(7));
                    msgTime = now;
                }
            }
        }
        if (msg != null && d != null) d.chat(msg.toString(), false, msgTime);
        if (d != null) d.disconnect(now);
    }

    static void detectLog(RuleSet set, Path p) throws IOException {
        GameDetector d = null;
        try (BufferedReader r = open(p)) {
            String line;
            while ((line = r.readLine()) != null) {
                if (line.contains("=== connected to ")) { // with or without the time in front
                    Matcher c = Pattern.compile("=== connected to (\\S+) as (\\S+);").matcher(line);
                    if (d != null) d.disconnect(now);
                    d = c.find() ? detector(set, c.group(1), c.group(2)) : null;
                    continue;
                }
                Matcher m = DETECT.matcher(line);
                if (!m.matches() || d == null) continue;
                now = (Integer.parseInt(m.group(1)) * 3600L + Integer.parseInt(m.group(2)) * 60L + Integer.parseInt(m.group(3))) * 1000L
                    + Integer.parseInt(m.group(4));
                d.tick(now);
                String body = m.group(5);
                String text = body.contains(": ") ? body.substring(body.indexOf(": ") + 2).replace(" ⏎ ", "\n") : "";
                if (body.startsWith("chat: ")) d.chat(text, false, now);
                else if (body.startsWith("actionbar: ")) d.chat(text, true, now);
                else if (body.startsWith("title: ")) d.title(text, false, now);
                else if (body.startsWith("subtitle: ")) d.title(text, true, now);
                else if (body.startsWith("sidebar: ")) d.sidebar(text, now);
                else if (body.startsWith("world change")) d.worldChange(now);
                else if (body.startsWith("disconnected")) { d.disconnect(now); d = null; }
                else if (body.startsWith("→ hypixel location: ")) { // the location event as logged (M9)
                    Matcher h = HYPIXEL.matcher(body);
                    if (h.find()) d.hypixel(new GameDetector.HypixelLocation(nul(h.group(1)), nul(h.group(2)), nul(h.group(3)),
                        nul(h.group(4)), nul(h.group(5))), now);
                }
            }
        }
        if (d != null) d.disconnect(now);
    }
}

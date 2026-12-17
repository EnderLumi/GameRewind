package dev.gamerewind.keyframe;

import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;

/**
 * Scoreboard objectives, scores, display slots and teams (0x3B–0x3E), with the same rules as the 1.8.9
 * client: creating something that exists fails, a player can only be in one team, removing an objective
 * also removes its scores and display slots. Team colors/prefixes matter for e.g. Bedwars (spec 5.3.2).
 */
final class Scoreboard {
    private static final class Objective {
        String displayName;
        String type;
        final LinkedHashMap<String, Integer> scores = new LinkedHashMap<>();
    }

    private static final class Team {
        byte[] info; // displayName, prefix, suffix, friendlyFire, nameTagVisibility, color – as received
        final LinkedHashSet<String> players = new LinkedHashSet<>();
    }

    private final LinkedHashMap<String, Objective> objectives = new LinkedHashMap<>();
    private final String[] display = new String[19];
    private final LinkedHashMap<String, Team> teams = new LinkedHashMap<>();
    private final HashMap<String, Team> teamOf = new HashMap<>();

    void clear() {
        objectives.clear();
        Arrays.fill(display, null);
        teams.clear();
        teamOf.clear();
    }

    int objectiveCount() {
        return objectives.size();
    }

    int teamCount() {
        return teams.size();
    }

    /** 0x3B: {@code String name, byte mode, [String displayName, String type]}. */
    void objective(Rd r) {
        String name = r.string();
        int mode = r.i8();
        if (mode == 1) {
            if (objectives.remove(name) != null) {
                for (int i = 0; i < display.length; i++) if (name.equals(display[i])) display[i] = null;
            }
            return;
        }
        String displayName = r.string();
        String type = r.string();
        Objective o = objectives.get(name);
        if (mode == 0) {
            if (o != null) return; // the client throws "already exists" and ignores the packet
            o = new Objective();
            objectives.put(name, o);
        } else if (o == null) {
            return;
        }
        o.displayName = displayName;
        o.type = type;
    }

    /** 0x3C: {@code String score, byte action, String objective, [VarInt value]}. */
    void score(Rd r) {
        String score = r.string();
        int action = r.i8();
        String objective = r.string();
        if (action == 1) {
            if (objective.isEmpty()) {
                for (Objective o : objectives.values()) o.scores.remove(score);
            } else {
                Objective o = objectives.get(objective);
                if (o != null) o.scores.remove(score);
            }
            return;
        }
        int value = r.varInt();
        Objective o = objectives.get(objective);
        if (o != null) o.scores.put(score, value);
    }

    /** 0x3D: {@code byte position, String objective}. */
    void display(Rd r) {
        int position = r.i8();
        String name = r.string();
        if (position < 0 || position >= display.length) return;
        display[position] = name.isEmpty() || !objectives.containsKey(name) ? null : name;
    }

    /** 0x3E Teams. */
    void team(Rd r) {
        String name = r.string();
        int mode = r.i8();
        Team t = teams.get(name);
        switch (mode) {
            case 0 -> {
                byte[] info = readInfo(r);
                String[] players = readPlayers(r);
                if (t != null) return; // "team already exists": the client ignores the whole packet
                t = new Team();
                t.info = info;
                teams.put(name, t);
                for (String p : players) join(t, p);
            }
            case 1 -> {
                if (t == null) return;
                teams.remove(name);
                for (String p : t.players) teamOf.remove(p);
            }
            case 2 -> {
                byte[] info = readInfo(r);
                if (t != null) t.info = info;
            }
            case 3 -> {
                String[] players = readPlayers(r);
                if (t != null) for (String p : players) join(t, p);
            }
            case 4 -> {
                String[] players = readPlayers(r);
                if (t == null) return;
                for (String p : players) {
                    if (teamOf.get(p) != t) break; // the client throws here and stops
                    t.players.remove(p);
                    teamOf.remove(p);
                }
            }
            default -> { }
        }
    }

    private void join(Team t, String player) {
        Team old = teamOf.put(player, t);
        if (old != null && old != t) old.players.remove(player);
        t.players.add(player);
    }

    private static byte[] readInfo(Rd r) {
        int at = r.pos();
        r.skipString(); // display name
        r.skipString(); // prefix
        r.skipString(); // suffix
        r.skip(1);      // friendly fire
        r.skipString(); // name tag visibility
        r.skip(1);      // color
        return r.copy(at, r.pos());
    }

    private static String[] readPlayers(Rd r) {
        int n = r.varInt();
        if (n < 0 || n > 65536) throw new IllegalStateException("bad team size " + n);
        String[] players = new String[n];
        for (int i = 0; i < n; i++) players[i] = r.string();
        return players;
    }

    void write(KeyframeWriter out) {
        for (Map.Entry<String, Objective> e : objectives.entrySet()) {
            out.begin(Proto.SCOREBOARD_OBJECTIVE).string(e.getKey()).u8(0).string(e.getValue().displayName)
                .string(e.getValue().type);
            out.end();
        }
        for (Map.Entry<String, Objective> e : objectives.entrySet()) {
            for (Map.Entry<String, Integer> s : e.getValue().scores.entrySet()) {
                out.begin(Proto.UPDATE_SCORE).string(s.getKey()).u8(0).string(e.getKey()).varInt(s.getValue());
                out.end();
            }
        }
        for (int i = 0; i < display.length; i++) {
            if (display[i] == null) continue;
            out.begin(Proto.DISPLAY_SCOREBOARD).u8(i).string(display[i]);
            out.end();
        }
        for (Map.Entry<String, Team> e : teams.entrySet()) {
            Team t = e.getValue();
            Wr w = out.begin(Proto.TEAMS).string(e.getKey()).u8(0).bytes(t.info).varInt(t.players.size());
            for (String p : t.players) w.string(p);
            out.end();
        }
    }
}

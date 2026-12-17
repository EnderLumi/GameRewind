import dev.gamerewind.format.*;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.*;

/**
 * M9, sounds of far players: for actions of other players that make a sound – being hit (status 2), dying
 * (status 3), eating/drinking (the "using" flag with food or a potion in hand), shooting a bow (an arrow appears) and
 * placing a block (a block appears next to a player who just swung) – is the server's sound in the recording?
 * Counted by the distance from your recorded position (SELF_CAMERA) to the action: near (&lt; 14 blocks), border
 * (14–18) and far (≥ 18), plus how long after the action the sound came (the look-ahead the replay needs).
 * Expected: near ≈ all, far ≈ none – then "missing" can be decided by distance, the border by the file.
 * Usage: FarSoundScan recording.grw ...
 */
public class FarSoundScan {
    static int varInt(ByteBuffer b) {
        int v = 0;
        for (int k = 0; k < 5; k++) { int c = b.get() & 0xFF; v |= (c & 0x7F) << (7 * k); if ((c & 0x80) == 0) break; }
        return v;
    }

    static String string(ByteBuffer b) {
        int n = varInt(b);
        byte[] s = new byte[n];
        b.get(s);
        return new String(s, StandardCharsets.UTF_8);
    }

    static final class P { double x, y, z; int held = -1; boolean using; long useStartUs; double useDist; int useItem; long lastSwingUs = -1_000_000_000L; }

    record Snd(long t, String name, double x, double y, double z) {}

    record Ev(int kind, long t, double x, double y, double z, double dist, String[] prefixes, double radius) {}

    static final String[] KINDS = {"hurt", "death", "eat", "drink", "bow", "place"};
    static final long[][] total = new long[KINDS.length][3], matched = new long[KINDS.length][3];
    static final List<Long>[] delays = new List[KINDS.length];
    static { for (int k = 0; k < KINDS.length; k++) delays[k] = new ArrayList<>(); }
    static final Set<Integer> FOOD = Set.of(260, 282, 297, 319, 320, 322, 349, 350, 357, 360, 363, 364, 365, 366, 367,
        375, 391, 392, 393, 394, 396, 400, 411, 412, 413, 423, 424);
    static final Set<Integer> DRINK = Set.of(373, 335);
    static final long WINDOW_US = 600_000;
    static final Map<String, Integer> USED = new TreeMap<>();
    static final long[][] RULE_TOTAL = new long[KINDS.length][3], RULE_MADE = new long[KINDS.length][3];

    public static void main(String[] a) throws Exception {
        for (String f : a) scan(Path.of(f));
        System.out.println("== the replay's rule (SoundGaps, 250 ms before / 150 ms after): sounds it would make / actions");
        for (int k = 0; k < KINDS.length; k++) {
            if (RULE_TOTAL[k][0] + RULE_TOTAL[k][1] + RULE_TOTAL[k][2] == 0) continue;
            System.out.printf("   %-6s near %4d/%-4d  border %4d/%-4d  far %4d/%-4d%n", KINDS[k], RULE_MADE[k][0], RULE_TOTAL[k][0],
                RULE_MADE[k][1], RULE_TOTAL[k][1], RULE_MADE[k][2], RULE_TOTAL[k][2]);
        }
        System.out.println("items used by other players (item id, \"short\" < 0.5 s): " + USED);
        System.out.println("== all recordings: matched sound / actions   (near < 14 | border 14–18 | far ≥ 18 blocks)");
        for (int k = 0; k < KINDS.length; k++) {
            System.out.printf("   %-6s near %4d/%-4d  border %4d/%-4d  far %4d/%-4d", KINDS[k], matched[k][0], total[k][0],
                matched[k][1], total[k][1], matched[k][2], total[k][2]);
            List<Long> d = delays[k];
            if (!d.isEmpty()) {
                Collections.sort(d);
                System.out.printf("   sound after the action: median %d ms, 5–95 %% %d…%d ms", d.get(d.size() / 2) / 1000,
                    d.get(d.size() / 20) / 1000, d.get(d.size() * 19 / 20) / 1000);
            }
            System.out.println();
        }
    }

    static void scan(Path file) throws Exception {
        Map<Integer, P> players = new HashMap<>();
        List<Snd> sounds = new ArrayList<>();
        List<Ev> events = new ArrayList<>();
        double sx = 0, sy = 0, sz = 0;
        boolean self = false;
        int ownId = Integer.MIN_VALUE;
        int kf = 0;
        try (GrwReader r = GrwReader.openLenient(file)) {
            RecordCursor c = new RecordCursor();
            for (int i = 0; i < r.segments().size(); i++) {
                c.reset(r.readPayload(i), r.segments().get(i).startUs());
                while (c.next()) {
                    long t = c.timeUs();
                    if (c.type() == RecordType.KEYFRAME_BEGIN) { kf = 1; continue; }
                    if (c.type() == RecordType.KEYFRAME_END) { kf = 0; continue; }
                    if (kf > 0) continue;
                    if (c.type() == RecordType.SELF_CAMERA) {
                        ByteBuffer b = c.buffer();
                        int at = c.payloadIndex();
                        sx = b.getDouble(at + 8); sy = b.getDouble(at + 16); sz = b.getDouble(at + 24);
                        self = true;
                        continue;
                    }
                    if (c.type() != RecordType.MC_PACKET) continue;
                    ByteBuffer b = c.buffer().duplicate();
                    b.position(c.payloadIndex()).limit(c.payloadIndex() + c.length());
                    int id = b.get() & 0xFF;
                    try {
                        switch (id) {
                            case 0x01 -> { ownId = b.getInt(); players.clear(); }
                            case 0x07 -> players.clear(); // respawn: new world
                            case 0x0C -> { // spawn player
                                int eid = varInt(b);
                                b.position(b.position() + 16);
                                P p = new P();
                                p.x = b.getInt() / 32.0; p.y = b.getInt() / 32.0; p.z = b.getInt() / 32.0;
                                b.get(); b.get();
                                int item = b.getShort();
                                p.held = item;
                                players.put(eid, p);
                            }
                            case 0x13 -> { int n = varInt(b); for (int k = 0; k < n; k++) players.remove(varInt(b)); }
                            case 0x15, 0x17 -> {
                                P p = players.get(varInt(b));
                                if (p != null) { p.x += b.get() / 32.0; p.y += b.get() / 32.0; p.z += b.get() / 32.0; }
                            }
                            case 0x18 -> {
                                P p = players.get(varInt(b));
                                if (p != null) { p.x = b.getInt() / 32.0; p.y = b.getInt() / 32.0; p.z = b.getInt() / 32.0; }
                            }
                            case 0x04 -> { // equipment: slot 0 = in hand
                                int eid = varInt(b);
                                int slot = b.getShort();
                                int item = b.getShort();
                                P p = players.get(eid);
                                if (p != null && slot == 0) p.held = item;
                            }
                            case 0x0B -> {
                                int eid = varInt(b);
                                int anim = b.get() & 0xFF;
                                P p = players.get(eid);
                                if (p != null && anim == 0) p.lastSwingUs = t;
                            }
                            case 0x1A -> { // entity status
                                int eid = b.getInt();
                                int status = b.get();
                                P p = players.get(eid);
                                if (p == null || eid == ownId || !self) break;
                                if (status == 2) events.add(ev(0, t, p.x, p.y, p.z, sx, sy, sz, new String[] {"game.player.hurt"}, 2.5));
                                if (status == 3) events.add(ev(1, t, p.x, p.y, p.z, sx, sy, sz, new String[] {"game.player.die"}, 2.5));
                            }
                            case 0x1C -> { // entity data: flags byte (index 0) bit 0x10 = using an item
                                int eid = varInt(b);
                                P p = players.get(eid);
                                if (p == null || eid == ownId || !self) break;
                                while (b.hasRemaining()) {
                                    int key = b.get() & 0xFF;
                                    if (key == 0x7F) break;
                                    int type = key >> 5, index = key & 0x1F;
                                    if (type != 0) break;
                                    byte v = b.get();
                                    if (index != 0) continue;
                                    boolean u = (v & 0x10) != 0;
                                    if (u && !p.using) {
                                        p.useStartUs = t; p.useItem = p.held;
                                    } else if (!u && p.using) {
                                        long len = t - p.useStartUs;
                                        USED.merge(p.useItem + (len >= 500_000 ? "" : " short"), 1, Integer::sum);
                                        // a meal is 32 ticks: sounds from tick 7 on, every 4 ticks
                                        if (len >= 500_000 && FOOD.contains(p.useItem))
                                            events.add(new Ev(2, p.useStartUs, p.x, p.y, p.z, dist(p.x, p.y, p.z, sx, sy, sz), new String[] {"random.eat"}, 3.0));
                                        if (len >= 500_000 && DRINK.contains(p.useItem))
                                            events.add(new Ev(3, p.useStartUs, p.x, p.y, p.z, dist(p.x, p.y, p.z, sx, sy, sz), new String[] {"random.drink"}, 3.0));
                                    }
                                    p.using = u;
                                }
                            }
                            case 0x0E -> { // spawn object
                                varInt(b);
                                int type = b.get();
                                double x = b.getInt() / 32.0, y = b.getInt() / 32.0, z = b.getInt() / 32.0;
                                b.get(); b.get();
                                int data = b.getInt();
                                if (type != 60 || !self) break;
                                P shooter = players.get(data);
                                if (shooter == null || data == ownId) break;
                                events.add(ev(4, t, shooter.x, shooter.y, shooter.z, sx, sy, sz, new String[] {"random.bow"}, 3.0));
                            }
                            case 0x23 -> { // block change
                                long pos = b.getLong();
                                int state = varInt(b);
                                if (state == 0 || !self) break;
                                double x = (pos >> 38) + 0.5, y = ((pos << 26) >> 52) + 0.5, z = ((pos << 38) >> 38) + 0.5;
                                for (var en : players.entrySet()) {
                                    P p = en.getValue();
                                    if (en.getKey() == ownId || t - p.lastSwingUs > 300_000) continue;
                                    if (dist(p.x, p.y + 1.6, p.z, x, y, z) > 5.5) continue;
                                    if (System.getenv("ANY_ITEM") == null && p.held != (state >> 4)) continue; // holds that block
                                    events.add(ev(5, t, x, y, z, sx, sy, sz, new String[] {"dig.", "step."}, 1.5));
                                    break;
                                }
                            }
                            case 0x29 -> {
                                String name = string(b);
                                double x = b.getInt() / 8.0, y = b.getInt() / 8.0, z = b.getInt() / 8.0;
                                sounds.add(new Snd(t, name, x, y, z));
                            }
                            default -> { }
                        }
                    } catch (RuntimeException e) {
                        // a packet this tool does not understand completely
                    }
                }
            }
        }
        long[][] tot = new long[KINDS.length][3], mat = new long[KINDS.length][3];
        for (Ev e : events) {
            int band = e.dist < 14 ? 0 : e.dist < 18 ? 1 : 2;
            tot[e.kind][band]++;
            long window = e.kind == 2 || e.kind == 3 ? 2_000_000 : WINDOW_US; // eating: sounds over the meal
            Snd best = null;
            for (Snd s : sounds) {
                if (s.t < e.t - WINDOW_US || s.t > e.t + window) continue;
                boolean name = false;
                for (String pre : e.prefixes) name |= s.name.startsWith(pre);
                if (!name || dist(s.x, s.y, s.z, e.x, e.y, e.z) > e.radius) continue;
                if (best == null || Math.abs(s.t - e.t) < Math.abs(best.t - e.t)) best = s;
            }
            if (best != null) {
                mat[e.kind][band]++;
                if (band == 0) delays[e.kind].add(best.t - e.t);
            }
        }
        // the replay's rule (SoundGaps with FarSounds' window): would it make the sound?
        for (Ev e : events) {
            if (e.kind == 2 || e.kind == 3) continue; // eating: no data
            dev.gamerewind.replay.SoundGaps gaps = new dev.gamerewind.replay.SoundGaps();
            List<dev.gamerewind.replay.SoundGaps.Heard> ahead = new ArrayList<>();
            for (Snd s : sounds) {
                if (s.t <= e.t) gaps.recorded(s.t, s.name, s.x, s.y, s.z);
                else if (s.t <= e.t + 150_000) ahead.add(new dev.gamerewind.replay.SoundGaps.Heard(s.t, s.name, s.x, s.y, s.z));
            }
            String like = e.kind == 5 ? null : e.kind <= 1 ? "game.player." : e.prefixes[0]; // as FarSounds
            double radius = e.kind == 5 ? 1.5 : e.kind == 4 ? 3.0 : 2.5;
            boolean heard = gaps.heard(e.t, like, e.x, e.y, e.z, radius, 250_000, 150_000, ahead);
            int band = e.dist < 14 ? 0 : e.dist < 18 ? 1 : 2;
            RULE_TOTAL[e.kind][band]++;
            if (!heard) RULE_MADE[e.kind][band]++;
            if (!heard && band == 0 && System.getenv("DEBUG_NEAR") != null && e.kind == Integer.parseInt(System.getenv("DEBUG_NEAR"))) {
                StringBuilder sb = new StringBuilder();
                for (Snd s : sounds) {
                    if (Math.abs(s.t - e.t) > 1_000_000) continue;
                    double d = dist(s.x, s.y, s.z, e.x, e.y, e.z);
                    if (d < 6) sb.append(String.format(" [%+d ms %s %.1f]", (s.t - e.t) / 1000, s.name, d));
                }
                System.out.printf("  near %s at %.1f s, %.1f blocks from you:%s%n", KINDS[e.kind], e.t / 1e6, e.dist, sb);
            }
        }
        System.out.printf("%s:", file.getFileName());
        for (int k = 0; k < KINDS.length; k++) {
            if (tot[k][0] + tot[k][1] + tot[k][2] == 0) continue;
            System.out.printf("  %s %d/%d %d/%d %d/%d", KINDS[k], mat[k][0], tot[k][0], mat[k][1], tot[k][1], mat[k][2], tot[k][2]);
            for (int band = 0; band < 3; band++) { total[k][band] += tot[k][band]; matched[k][band] += mat[k][band]; }
        }
        System.out.println();
    }

    static Ev ev(int kind, long t, double x, double y, double z, double sx, double sy, double sz, String[] names, double radius) {
        return new Ev(kind, t, x, y, z, dist(x, y, z, sx, sy, sz), names, radius);
    }

    static double dist(double x, double y, double z, double sx, double sy, double sz) {
        double dx = x - sx, dy = y - sy, dz = z - sz;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }
}

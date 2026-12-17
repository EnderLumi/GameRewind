package dev.gamerewind.keyframe;

import java.util.LinkedHashMap;
import java.util.UUID;

/**
 * The tab list (0x38 Player List Item), including the skin properties – without them players would have the
 * default skin in the replay (spec 5.3.2). Mirrors {@code ClientPlayNetworkHandler}: "add" replaces an
 * entry, updates for unknown players are ignored, "remove" deletes.
 */
final class TabList {
    static final class Entry {
        final long most, least;
        final byte[] profile; // String name, VarInt n, n×property – as received
        int gameMode;
        int ping;
        byte[] displayName;   // String (with length prefix) or null

        Entry(long most, long least, byte[] profile) {
            this.most = most;
            this.least = least;
            this.profile = profile;
        }
    }

    private final LinkedHashMap<UUID, Entry> entries = new LinkedHashMap<>();

    int size() {
        return entries.size();
    }

    boolean contains(long most, long least) {
        return entries.containsKey(new UUID(most, least));
    }

    byte[] profile(long most, long least) {
        Entry e = entries.get(new UUID(most, least));
        return e == null ? null : e.profile;
    }

    /** Reader after the packet id. Returns the UUIDs added by this packet via {@code added}. */
    void packet(Rd r, java.util.function.BiConsumer<Long, Long> added) {
        int action = r.varInt();
        int n = r.varInt();
        for (int i = 0; i < n; i++) {
            long most = r.i64();
            long least = r.i64();
            UUID id = new UUID(most, least);
            switch (action) {
                case 0 -> {
                    int at = r.pos();
                    r.skipString(); // name
                    int props = r.varInt();
                    for (int p = 0; p < props; p++) {
                        r.skipString();
                        r.skipString();
                        if (r.bool()) r.skipString();
                    }
                    Entry e = new Entry(most, least, r.copy(at, r.pos()));
                    e.gameMode = r.varInt();
                    e.ping = r.varInt();
                    if (r.bool()) {
                        int s = r.pos();
                        r.skipString();
                        e.displayName = r.copy(s, r.pos());
                    }
                    entries.put(id, e);
                    added.accept(most, least);
                }
                case 1 -> {
                    int mode = r.varInt();
                    Entry e = entries.get(id);
                    if (e != null) e.gameMode = mode;
                }
                case 2 -> {
                    int ping = r.varInt();
                    Entry e = entries.get(id);
                    if (e != null) e.ping = ping;
                }
                case 3 -> {
                    byte[] name = null;
                    if (r.bool()) {
                        int s = r.pos();
                        r.skipString();
                        name = r.copy(s, r.pos());
                    }
                    Entry e = entries.get(id);
                    if (e != null) e.displayName = name;
                }
                case 4 -> entries.remove(id);
                default -> throw new IllegalStateException("unknown player list action " + action);
            }
        }
    }

    void write(KeyframeWriter out) {
        if (entries.isEmpty()) return;
        Wr w = out.begin(Proto.PLAYER_LIST_ITEM).varInt(0).varInt(entries.size());
        for (Entry e : entries.values()) {
            w.i64(e.most).i64(e.least).bytes(e.profile).varInt(e.gameMode).varInt(e.ping);
            w.bool(e.displayName != null);
            if (e.displayName != null) w.bytes(e.displayName);
        }
        out.end();
    }

    void writeTemporaryAdd(KeyframeWriter out, long most, long least, byte[] profile) {
        Wr w = out.begin(Proto.PLAYER_LIST_ITEM).varInt(0).varInt(1);
        w.i64(most).i64(least).bytes(profile).varInt(0).varInt(0).bool(false);
        out.end();
    }

    void writeRemove(KeyframeWriter out, long most, long least) {
        out.begin(Proto.PLAYER_LIST_ITEM).varInt(4).varInt(1).i64(most).i64(least);
        out.end();
    }
}

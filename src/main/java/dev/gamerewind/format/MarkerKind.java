package dev.gamerewind.format;

import java.util.Locale;

/** The kind byte of a {@link RecordType#MARKER} record (payload: u8 kind + UTF-8 label). */
public final class MarkerKind {
    private MarkerKind() {}

    public static final byte OTHER = 0;
    public static final byte GAME_START = 1;
    public static final byte GAME_END = 2;
    public static final byte KILL = 3;
    public static final byte DEATH = 4;
    public static final byte OBJECTIVE = 5;
    public static final byte MANUAL = 6;

    private static final String[] NAMES = {"OTHER", "GAME_START", "GAME_END", "KILL", "DEATH", "OBJECTIVE", "MANUAL"};

    /** From a rule's marker type ({@code "KILL"} …); unknown types are OTHER. */
    public static byte of(String type) {
        if (type == null) return OTHER;
        String t = type.toUpperCase(Locale.ROOT);
        for (int i = 0; i < NAMES.length; i++) if (NAMES[i].equals(t)) return (byte) i;
        return OTHER;
    }

    public static String name(int kind) {
        return kind >= 0 && kind < NAMES.length ? NAMES[kind] : "OTHER";
    }
}

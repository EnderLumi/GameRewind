package dev.gamerewind.core;

import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.Map;

/**
 * Minimal JSON object writer for recording metadata (keeps us independent of the Gson version that the
 * game happens to ship). Values: String, Number, Boolean, null, nested {@link Json}, Collection, Map.
 */
public final class Json {
    private final StringBuilder sb = new StringBuilder(256).append('{');
    private boolean first = true;

    public static Json obj() {
        return new Json();
    }

    public Json put(String key, Object value) {
        if (!first) sb.append(',');
        first = false;
        string(sb, key);
        sb.append(':');
        value(sb, value);
        return this;
    }

    private static void value(StringBuilder sb, Object v) {
        if (v == null) {
            sb.append("null");
        } else if (v instanceof Json j) {
            sb.append(j.toString());
        } else if (v instanceof Boolean || v instanceof Integer || v instanceof Long) {
            sb.append(v);
        } else if (v instanceof Number n) {
            double d = n.doubleValue();
            sb.append(Double.isFinite(d) ? n.toString() : "null");
        } else if (v instanceof Map<?, ?> m) {
            Json o = obj();
            for (Map.Entry<?, ?> e : m.entrySet()) o.put(String.valueOf(e.getKey()), e.getValue());
            sb.append(o);
        } else if (v instanceof Collection<?> c) {
            sb.append('[');
            boolean f = true;
            for (Object o : c) {
                if (!f) sb.append(',');
                f = false;
                value(sb, o);
            }
            sb.append(']');
        } else {
            string(sb, v.toString());
        }
    }

    private static void string(StringBuilder sb, String s) {
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));
                    else sb.append(c);
                }
            }
        }
        sb.append('"');
    }

    @Override
    public String toString() {
        return sb + "}";
    }

    public byte[] toBytes() {
        return toString().getBytes(StandardCharsets.UTF_8);
    }
}

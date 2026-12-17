package dev.gamerewind.replay;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Iterator;
import java.util.List;

/**
 * Is a sound in the recording? (M9, sounds of far players.) The server sends a sound only to players within 16
 * blocks of it (more for sounds louder than 1) – measured with {@code devtools/FarSoundScan} on 31 recordings: of
 * other players being hit, 93 % have the server's sound when they were closer than 14 blocks to you, 0 of 67 when
 * they were 18+ blocks away; placed blocks 95 % and 1 %. Between 14 and 18 blocks it depends (your position on the
 * server differs a little from the recorded one), so the replay does not guess by distance: it looks in the file.
 * This class remembers the sounds just played from the recording and finds those just ahead
 * ({@link #parse} on the records the replay reads ahead); a sound counts as recorded if one with the same name
 * (or name prefix) was near the place within a short time around it.
 *
 * <p>Measured timing (FarSoundScan): the hurt sound comes in the same millisecond as the hurt animation; the place
 * sound 0–47 ms before the block appears (the server sends changed blocks at the end of its tick).
 * Minecraft-independent, tested.
 */
public final class SoundGaps {
    /** A sound of the recording: time, name, position. */
    public record Heard(long timeUs, String name, double x, double y, double z) {}

    static final long KEEP_US = 2_000_000L;
    private static final int MAX = 512;

    private final ArrayDeque<Heard> recent = new ArrayDeque<>();

    /** A Sound Effect of the recording was just played. */
    public void recorded(long timeUs, String name, double x, double y, double z) {
        if (name == null) return;
        recent.addLast(new Heard(timeUs, name, x, y, z));
        while (recent.size() > MAX || !recent.isEmpty() && recent.peekFirst().timeUs() < timeUs - KEEP_US) recent.removeFirst();
    }

    /** After a jump: what was played before belongs to another time. */
    public void clear() {
        recent.clear();
    }

    /**
     * Is there a recorded sound like this one? {@code prefix}: name or start of the name (null = any sound);
     * within {@code radius} blocks of x/y/z and from {@code beforeUs} before to {@code afterUs} after
     * {@code timeUs}; {@code ahead}: the sounds still ahead in the file (may be empty).
     */
    public boolean heard(long timeUs, String prefix, double x, double y, double z, double radius, long beforeUs,
                         long afterUs, List<Heard> ahead) {
        for (Iterator<Heard> it = recent.descendingIterator(); it.hasNext(); ) {
            Heard h = it.next();
            if (h.timeUs() < timeUs - beforeUs) break;
            if (h.timeUs() <= timeUs + afterUs && like(h, prefix, x, y, z, radius)) return true;
        }
        for (Heard h : ahead) {
            if (h.timeUs() >= timeUs - beforeUs && h.timeUs() <= timeUs + afterUs && like(h, prefix, x, y, z, radius)) return true;
        }
        return false;
    }

    private static boolean like(Heard h, String prefix, double x, double y, double z, double radius) {
        if (prefix != null && !h.name().startsWith(prefix)) return false;
        double dx = h.x() - x, dy = h.y() - y, dz = h.z() - z;
        return dx * dx + dy * dy + dz * dz <= radius * radius;
    }

    /**
     * A Sound Effect packet ({@code [0x29][String name][int x·8][int y·8][int z·8][float volume][u8 pitch]}) read
     * ahead in the file, or null if the record is something else.
     */
    public static Heard parse(long timeUs, ByteBuffer buf, int index, int length) {
        if (length < 14 || buf.get(index) != 0x29) return null;
        int at = index + 1, len = 0, shift = 0;
        while (at < index + length && shift < 35) {
            int b = buf.get(at++) & 0xFF;
            len |= (b & 0x7F) << shift;
            shift += 7;
            if ((b & 0x80) == 0) break;
        }
        if (len <= 0 || at + len + 12 > index + length) return null;
        byte[] name = new byte[len];
        buf.get(at, name);
        at += len;
        return new Heard(timeUs, new String(name, StandardCharsets.UTF_8), buf.getInt(at) / 8.0, buf.getInt(at + 4) / 8.0,
            buf.getInt(at + 8) / 8.0);
    }

    /** {@code ItemBow.onPlayerStoppedUsing}: pitch {@code 1 / (r·0.4 + 1.2) + f·0.5}, f = draw (arrow speed / 3). */
    public static float bowPitch(double arrowBlocksPerTick, float random) {
        double f = Math.min(1.0, Math.max(0.0, arrowBlocksPerTick / 3.0));
        return (float) (1.0 / (random * 0.4 + 1.2) + f * 0.5);
    }
}

package dev.gamerewind.replay;

import dev.gamerewind.core.Log;
import dev.gamerewind.format.GrwReader;
import dev.gamerewind.format.MarkerKind;
import dev.gamerewind.format.RecordCursor;
import dev.gamerewind.format.RecordType;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * The timeline markers of a recording (game start, kills, deaths, beds – written by the game detection, M6),
 * read once in the background when a replay opens (its own reader and thread, so playback is not delayed).
 */
public final class TimelineMarkers {
    public record Marker(long timeUs, int kind, String label) {
        /** Colour on the timeline (ARGB). */
        public int color() {
            return switch (kind) {
                case MarkerKind.KILL -> 0xFF55FF55;
                case MarkerKind.DEATH -> 0xFFFF5555;
                case MarkerKind.OBJECTIVE -> 0xFFFFAA00;
                case MarkerKind.GAME_START -> 0xFFFFFFFF;
                default -> 0xFFAAAAAA;
            };
        }
    }

    private volatile List<Marker> markers = List.of();

    public List<Marker> markers() {
        return markers;
    }

    public static TimelineMarkers load(Path file) {
        TimelineMarkers t = new TimelineMarkers();
        Thread th = new Thread(() -> {
            List<Marker> found = new ArrayList<>();
            try (GrwReader r = GrwReader.openLenient(file)) {
                RecordCursor c = new RecordCursor();
                for (int i = 0; i < r.segments().size(); i++) {
                    c.reset(r.readPayload(i), r.segments().get(i).startUs());
                    while (c.next()) {
                        if (c.type() != RecordType.MARKER || c.length() < 1) continue;
                        ByteBuffer b = c.buffer();
                        int kind = b.get(c.payloadIndex()) & 0xFF;
                        byte[] label = new byte[c.length() - 1];
                        b.get(c.payloadIndex() + 1, label);
                        found.add(new Marker(c.timeUs(), kind, new String(label, StandardCharsets.UTF_8)));
                    }
                }
            } catch (Exception e) {
                Log.warn("Could not read the timeline markers of " + file.getFileName() + ": " + e.getMessage());
            }
            t.markers = List.copyOf(found);
            if (!found.isEmpty()) Log.info("Replay: " + found.size() + " timeline markers");
        }, "GameRewind-Markers");
        th.setDaemon(true);
        th.setPriority(Thread.MIN_PRIORITY);
        th.start();
        return t;
    }
}

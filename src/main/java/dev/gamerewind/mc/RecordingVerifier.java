package dev.gamerewind.mc;

import dev.gamerewind.format.GrwReader;
import dev.gamerewind.format.RecordCursor;
import dev.gamerewind.format.RecordType;
import io.netty.buffer.Unpooled;
import net.minecraft.network.NetworkProtocol;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.PacketFlow;
import net.minecraft.network.packet.Packet;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Milestone M1 acceptance check with real data: reads a recording and decodes EVERY recorded packet with
 * Minecraft's own packet classes, exactly like the client does. Any packet that fails to decode, or that
 * leaves bytes unread, is reported. Runs on the IO thread.
 */
public final class RecordingVerifier {
    private RecordingVerifier() {}

    public record Report(Path file, long fileBytes, int segments, int keyframeSegments, boolean scanned,
                         long durationMs, long records, long packets, long selfCamera, long otherRecords,
                         long keyframes, long keyframeBytes, long failures, long timeBackwards,
                         Map<Integer, long[]> perPacket, List<String> errors, String metadata) {
        public boolean ok() {
            return failures == 0 && timeBackwards == 0 && packets > 0;
        }

        public String toText() {
            StringBuilder sb = new StringBuilder();
            sb.append("GameRewind - Pruefbericht\n");
            sb.append("Datei: ").append(file).append('\n');
            sb.append(String.format("Groesse: %.2f MB, Segmente: %d (davon mit Keyframe: %d)%s%n",
                fileBytes / 1e6, segments, keyframeSegments, scanned ? ", Index per Scan rekonstruiert" : ""));
            sb.append(String.format("Dauer: %.1f s%n", durationMs / 1000.0));
            sb.append(String.format("Datensaetze: %d (Pakete %d, Eigen-Kamera %d, sonstige %d)%n",
                records, packets, selfCamera, otherRecords));
            sb.append(String.format("Keyframes: %d (zusammen %.2f MB unkomprimiert)%n", keyframes, keyframeBytes / 1e6));
            sb.append(String.format("Fehlerhafte Pakete: %d, Zeit rueckwaerts: %d%n", failures, timeBackwards));
            sb.append("Ergebnis: ").append(ok() ? "OK" : "FEHLER").append("\n\n");
            sb.append("Pakete nach Typ (Anzahl, Bytes):\n");
            perPacket.forEach((id, v) -> sb.append(String.format("  %-40s %8d %12d%n", PacketIds.name(id), v[0], v[1])));
            if (!errors.isEmpty()) {
                sb.append("\nErste Fehler:\n");
                for (String e : errors) sb.append("  ").append(e).append('\n');
            }
            sb.append("\nMetadaten:\n").append(metadata).append('\n');
            return sb.toString();
        }
    }

    public static Report verify(Path file) throws IOException {
        long fileBytes = Files.size(file);
        try (GrwReader reader = GrwReader.openLenient(file)) {
            RecordCursor c = new RecordCursor();
            Map<Integer, long[]> perPacket = new TreeMap<>();
            List<String> errors = new ArrayList<>();
            long records = 0, packets = 0, selfCam = 0, other = 0, failures = 0, backwards = 0;
            long keyframeRecords = 0, keyframeBytes = 0;
            boolean inKeyframe = false;
            long lastTime = Long.MIN_VALUE;
            int keyframes = 0;
            for (int s = 0; s < reader.segments().size(); s++) {
                boolean flagged = reader.segments().get(s).hasKeyframe();
                if (flagged) keyframes++;
                boolean first = true;
                ByteBuffer payload;
                try {
                    payload = reader.readPayload(s);
                } catch (IOException e) {
                    failures++;
                    errors.add("Segment " + s + ": " + e.getMessage());
                    continue;
                }
                c.reset(payload, reader.segments().get(s).startUs());
                while (c.next()) {
                    records++;
                    if (c.timeUs() < lastTime) backwards++;
                    lastTime = c.timeUs();
                    if (inKeyframe) keyframeBytes += c.length();
                    switch (c.type()) {
                        case RecordType.KEYFRAME_BEGIN -> {
                            keyframeRecords++;
                            // a keyframe must start a segment that is marked as keyframe (seeking relies on it)
                            if (!first || !flagged || inKeyframe) {
                                failures++;
                                if (errors.size() < 25) errors.add(String.format("t=%.3fs Keyframe-Anfang an falscher Stelle", c.timeUs() / 1e6));
                            }
                            inKeyframe = true;
                        }
                        case RecordType.KEYFRAME_END -> {
                            if (!inKeyframe) {
                                failures++;
                                if (errors.size() < 25) errors.add(String.format("t=%.3fs Keyframe-Ende ohne Anfang", c.timeUs() / 1e6));
                            }
                            inKeyframe = false;
                        }
                        case RecordType.MC_PACKET -> {
                            packets++;
                            String err = decode(c.buffer(), c.payloadIndex(), c.length(), perPacket);
                            if (err != null) {
                                failures++;
                                if (errors.size() < 25) errors.add(String.format("t=%.3fs %s", c.timeUs() / 1e6, err));
                            }
                        }
                        case RecordType.SELF_CAMERA -> selfCam++;
                        default -> other++;
                    }
                    first = false;
                }
            }
            long duration = (reader.lastEndUs() - reader.firstStartUs()) / 1000;
            return new Report(file, fileBytes, reader.segments().size(), keyframes, reader.wasScanned(), duration,
                records, packets, selfCam, other, keyframeRecords, keyframeBytes, failures, backwards, perPacket, errors,
                reader.metadataJson());
        }
    }

    private static String decode(ByteBuffer buf, int index, int len, Map<Integer, long[]> perPacket) {
        ByteBuffer slice = buf.duplicate();
        slice.limit(index + len).position(index);
        PacketByteBuf pb = new PacketByteBuf(Unpooled.wrappedBuffer(slice));
        int id = -1;
        try {
            id = pb.readVarInt();
            long[] stat = perPacket.computeIfAbsent(id, k -> new long[2]);
            stat[0]++;
            stat[1] += len;
            Packet<?> p = NetworkProtocol.PLAY.createPacket(PacketFlow.CLIENTBOUND, id);
            if (p == null) return String.format("unbekannte Paket-ID 0x%02X", id);
            p.read(pb);
            if (pb.readableBytes() > 0) {
                return PacketIds.name(id) + ": " + pb.readableBytes() + " Bytes nicht gelesen";
            }
            return null;
        } catch (Throwable t) {
            return (id >= 0 ? PacketIds.name(id) : "?") + ": " + t;
        }
    }

    public static void writeText(Report r, Path target) throws IOException {
        Files.createDirectories(target.getParent());
        Files.write(target, r.toText().getBytes(StandardCharsets.UTF_8));
    }
}

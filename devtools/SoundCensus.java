import dev.gamerewind.format.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.*;

/** Which sound names, world events, object types and other packets appear in recordings. */
public class SoundCensus {
    static int at;
    static int varInt(byte[] b) { int v = 0; for (int k = 0; k < 5 && at < b.length; k++) { int c = b[at++] & 0xFF; v |= (c & 0x7F) << (7 * k); if ((c & 0x80) == 0) break; } return v; }
    public static void main(String[] a) throws Exception {
        Map<String, Integer> names = new TreeMap<>(), events = new TreeMap<>(), objects = new TreeMap<>(), ids = new TreeMap<>();
        for (String f : a) {
            int kf = 0;
            try (GrwReader r = GrwReader.openLenient(Path.of(f))) {
                RecordCursor c = new RecordCursor();
                for (int i = 0; i < r.segments().size(); i++) {
                    c.reset(r.readPayload(i), r.segments().get(i).startUs());
                    while (c.next()) {
                        if (c.type() == RecordType.KEYFRAME_BEGIN) { kf = 1; continue; }
                        if (c.type() == RecordType.KEYFRAME_END) { kf = 0; continue; }
                        if (c.type() == RecordType.OWN_EFFECT) { byte[] b = c.copyBytes(); ids.merge(String.format("own 0x%02X", b[0]), 1, Integer::sum); continue; }
                        if (c.type() != RecordType.MC_PACKET || kf > 0) continue;
                        byte[] b = c.copyBytes();
                        int id = b[0] & 0xFF;
                        ids.merge(String.format("0x%02X", id), 1, Integer::sum);
                        at = 1;
                        if (id == 0x29) { int n = varInt(b); names.merge(new String(b, at, n, StandardCharsets.UTF_8), 1, Integer::sum); }
                        if (id == 0x28) { events.merge("event " + ByteBuffer.wrap(b).getInt(1), 1, Integer::sum); }
                        if (id == 0x0E) { varInt(b); objects.merge("object type " + b[at], 1, Integer::sum); }
                        if (id == 0x24) { at = 9; varInt(b); /* skip */ events.merge("block action", 1, Integer::sum); }
                        if (id == 0x27) events.merge("explosion", 1, Integer::sum);
                        if (id == 0x0D) events.merge("collect item", 1, Integer::sum);
                    }
                }
            }
        }
        System.out.println("sounds: " + names);
        System.out.println("events: " + events);
        System.out.println("objects: " + objects);
        System.out.println("packets: " + ids);
    }
}

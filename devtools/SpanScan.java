import dev.gamerewind.format.*;

import java.nio.file.Path;
import java.util.regex.*;

/**
 * Where a recording's view starts and what comes after it (0.6.1 investigation, "game recordings 0 s long"):
 * file start/end, metadata view start, segments, packets/self samples/markers before and after the view start.
 * Usage: SpanScan file.grw...
 */
public class SpanScan {
    public static void main(String[] a) throws Exception {
        for (String f : a) {
            try (GrwReader r = GrwReader.openLenient(Path.of(f))) {
                String meta = r.metadataJson();
                Matcher m = Pattern.compile("\"viewStartUs\"\\s*:\\s*(-?\\d+)").matcher(meta);
                long view = m.find() ? Long.parseLong(m.group(1)) : Long.MIN_VALUE;
                long first = Long.MAX_VALUE, last = Long.MIN_VALUE;
                int before = 0, after = 0, selfAfter = 0, kf = 0, markers = 0;
                long lastKf = Long.MIN_VALUE;
                RecordCursor c = new RecordCursor();
                for (int i = 0; i < r.segments().size(); i++) {
                    c.reset(r.readPayload(i), r.segments().get(i).startUs());
                    while (c.next()) {
                        first = Math.min(first, c.timeUs());
                        last = Math.max(last, c.timeUs());
                        if (c.type() == RecordType.KEYFRAME_BEGIN) { kf++; lastKf = c.timeUs(); }
                        if (c.type() == RecordType.MARKER) markers++;
                        if (c.type() == RecordType.MC_PACKET) { if (c.timeUs() <= view) before++; else after++; }
                        if (c.type() == RecordType.SELF_CAMERA && c.timeUs() > view) selfAfter++;
                    }
                }
                Matcher t = Pattern.compile("\"type\"\\s*:\\s*\"(\\w+)\"").matcher(meta);
                Matcher d = Pattern.compile("\"durationMs\"\\s*:\\s*(\\d+)").matcher(meta);
                System.out.printf("%s: type %s, %d segments, file %.1f s, view start at %.1f s, after it %.1f s; packets before %d / after %d, self samples after %d, keyframes %d (last at %.1f s), markers %d, durationMs %s, end %s%n",
                    Path.of(f).getFileName(), t.find() ? t.group(1) : "?", r.segments().size(), (last - first) / 1e6,
                    (view - first) / 1e6, (last - view) / 1e6, before, after, selfAfter, kf, (lastKf - first) / 1e6, markers,
                    d.find() ? d.group(1) : "?", meta.replaceAll(".*\"endReason\"\\s*:\\s*\"([^\"]*)\".*", "$1"));
            }
        }
    }
}

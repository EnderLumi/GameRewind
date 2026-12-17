package dev.gamerewind.record;

import dev.gamerewind.capture.SpscByteRing;
import dev.gamerewind.format.*;

import java.lang.management.*;
import java.nio.file.Path;
import java.util.*;

/**
 * Offline load test: feeds a real recording again and again (Join Game only the first time, like one long
 * connection with many matches) through the real recorder code (rings -> merge -> segments -> WorldState ->
 * keyframes every 30 s -> RAM ring with clip trimming), driven on this thread with simulated time.
 * Prints per simulated 5 minutes: CPU and allocations of the recorder work, heap after GC, direct memory,
 * RAM ring, cached chunks/entities, keyframe size/time.
 */
public class LongSession {
    record Rec(byte type, long t, byte[] b) {}

    public static void main(String[] a) throws Exception {
        long minutes = a.length > 1 ? Long.parseLong(a[1]) : 45;
        List<Rec> recs = new ArrayList<>();
        try (GrwReader r = GrwReader.openLenient(Path.of(a[0]))) {
            RecordCursor c = new RecordCursor();
            for (int i = 0; i < r.segments().size(); i++) {
                c.reset(r.readPayload(i), r.segments().get(i).startUs());
                boolean inKf = false;
                while (c.next()) {
                    if (c.type() == RecordType.KEYFRAME_BEGIN) inKf = true;
                    if (c.type() == RecordType.KEYFRAME_END) { inKf = false; continue; }
                    if (inKf) continue; // only the live stream, not keyframes written by the old recorder
                    if (c.type() != RecordType.MC_PACKET && c.type() != RecordType.SELF_CAMERA) continue;
                    byte[] b = new byte[c.length()];
                    c.buffer().get(c.payloadIndex(), b);
                    recs.add(new Rec(c.type(), c.timeUs(), b));
                }
            }
        }
        long t0 = recs.getFirst().t, len = recs.getLast().t - t0 + 50_000;
        long testBytes = 0;
        for (Rec r : recs) testBytes += r.b.length + 32; // array header + record object, roughly
        System.gc();
        System.out.printf("%s: %d records, %.1f s per loop, simulating %d min; test data %.1f MB, heap before the recorder %.1f MB%n",
            Path.of(a[0]).getFileName(), recs.size(), len / 1e6, minutes, testBytes / 1e6,
            ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed() / 1e6);

        SpscByteRing net = new SpscByteRing("net", 8 << 20);
        SpscByteRing main = new SpscByteRing("main", 4 << 20);
        SegmentRing ring = new SegmentRing(256L << 20, 30_000_000L);
        long start = 0; // nanoTime origin of the simulated session
        RecorderSettings s = RecorderSettings.defaults();
        Recorder rec = new Recorder(net, main, new DeflateCodec(3), s, start, ring::add);

        com.sun.management.ThreadMXBean mx = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        long tid = Thread.currentThread().threadId();
        MemoryMXBean mem = ManagementFactory.getMemoryMXBean();
        BufferPoolMXBean direct = ManagementFactory.getPlatformMXBeans(BufferPoolMXBean.class).stream()
            .filter(b -> b.getName().equals("direct")).findFirst().orElseThrow();

        long endUs = minutes * 60_000_000L;
        long nextReport = 5 * 60_000_000L;
        long cpu0 = mx.getCurrentThreadCpuTime(), alloc0 = mx.getThreadAllocatedBytes(tid);
        long maxDrainNs = 0;
        int loop = 0;
        outer:
        while (true) {
            long base = loop * len;
            for (Rec r : recs) {
                long simUs = base + (r.t - t0);
                if (simUs >= endUs) break outer;
                if (loop > 0 && r.type == RecordType.MC_PACKET && r.b.length > 0 && r.b[0] == 0x01) continue; // Join Game once
                SpscByteRing target = r.type == RecordType.MC_PACKET ? net : main;
                while (!target.tryWrite(r.type, (byte) 0, start + simUs * 1000L, r.b, 0, r.b.length)) drain(rec);
                if (simUs >= nextReport) {
                    long d0 = System.nanoTime();
                    rec.drain(true);
                    maxDrainNs = Math.max(maxDrainNs, System.nanoTime() - d0);
                    long cpu = mx.getCurrentThreadCpuTime(), alloc = mx.getThreadAllocatedBytes(tid);
                    System.gc();
                    Thread.sleep(200);
                    RecorderMetrics m = rec.metrics();
                    System.out.printf("%3d min: recorder CPU %6.0f ms/5min (%.2f %% of one core), alloc %5.0f MB/5min | heap after GC %5.1f MB, direct %5.1f MB | ring %d seg %.1f MB | chunks %d (%.1f MB) entities %d | keyframes %d, last %.2f MB raw in %.1f ms%n",
                        simUs / 60_000_000L, (cpu - cpu0) / 1e6, (cpu - cpu0) / 1e6 / 3000.0,
                        (alloc - alloc0) / 1e6, mem.getHeapMemoryUsage().getUsed() / 1e6, direct.getMemoryUsed() / 1e6,
                        ring.size(), ring.bytes() / 1e6, m.keyframeChunks, m.keyframeCacheBytes / 1e6,
                        m.keyframeEntities, m.keyframes, m.lastKeyframeBytes / 1e6, m.lastKeyframeMicros / 1000.0);
                    cpu0 = mx.getCurrentThreadCpuTime();
                    alloc0 = mx.getThreadAllocatedBytes(tid);
                    nextReport += 5 * 60_000_000L;
                }
            }
            loop++;
        }
        System.out.printf("loops: %d, dropped records: %d, parse errors: %d%n", loop, rec.metrics().droppedRecords,
            rec.metrics().stateParseErrors);
    }

    private static void drain(Recorder rec) {
        rec.drain(true);
    }
}

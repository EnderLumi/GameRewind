import dev.gamerewind.capture.SpscByteRing;
import dev.gamerewind.format.*;
import dev.gamerewind.mc.CaptureHandler;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.PooledByteBufAllocator;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.util.ReferenceCountUtil;

import java.lang.management.ManagementFactory;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * M9 performance report (spec 10.1 "Netty thread ≤ ~1 µs per packet, never block, no allocation"): the real
 * {@link CaptureHandler} on the real packets of recordings, in a Netty pipeline like the game's (decompressed
 * packets as pooled direct buffers, our handler before "decoder"). Measured twice – the same pipeline with and
 * without our handler – so the difference is GameRewind's own cost per packet; allocations from the JVM's
 * per-thread counter. A second thread drains the ring like the recorder does.
 * Usage: NettyBench recording.grw ...
 */
public class NettyBench {
    static volatile boolean draining = true;

    public static void main(String[] a) throws Exception {
        List<byte[]> packets = new ArrayList<>();
        long bytes = 0;
        for (String f : a) {
            try (GrwReader r = GrwReader.openLenient(Path.of(f))) {
                RecordCursor c = new RecordCursor();
                int kf = 0;
                for (int i = 0; i < r.segments().size(); i++) {
                    c.reset(r.readPayload(i), r.segments().get(i).startUs());
                    while (c.next()) {
                        if (c.type() == RecordType.KEYFRAME_BEGIN) kf = 1;
                        else if (c.type() == RecordType.KEYFRAME_END) kf = 0;
                        else if (kf == 0 && c.type() == RecordType.MC_PACKET) {
                            byte[] p = new byte[c.length()];
                            c.buffer().get(c.payloadIndex(), p);
                            packets.add(p);
                            bytes += p.length;
                        }
                    }
                }
            }
        }
        System.out.printf("%d real packets, %.1f MB, average %d bytes%n", packets.size(), bytes / 1e6, bytes / packets.size());

        SpscByteRing ring = new SpscByteRing("bench", 64 << 20);
        Thread drain = new Thread(() -> {
            while (draining) {
                if (ring.peek()) ring.advance();
                else Thread.onSpinWait();
            }
        });
        drain.setDaemon(true);
        drain.start();

        var mx = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        long tid = Thread.currentThread().threadId();
        double[] with = null, without = null;
        for (int round = 0; round < 7; round++) { // the first rounds warm up the JIT
            without = run(packets, null, mx, tid);
            with = run(packets, new CaptureHandler(ring, () -> { }), mx, tid);
            System.out.printf("round %d: pipeline alone %.0f ns/packet (%.2f B alloc/packet), with GameRewind %.0f ns/packet (%.2f B)%n",
                round, without[0], without[1], with[0], with[1]);
        }
        System.out.printf("== GameRewind's own cost: %.0f ns per packet (%.3f µs), extra allocation %.2f bytes per packet, dropped %d%n",
            with[0] - without[0], (with[0] - without[0]) / 1000, with[1] - without[1], ring.droppedRecords());
        draining = false;
    }

    /** Sends every packet through a pipeline [our handler?] → "decoder" stand-in that releases it. */
    static double[] run(List<byte[]> packets, CaptureHandler ours, com.sun.management.ThreadMXBean mx, long tid) {
        var decoder = new ChannelInboundHandlerAdapter() {
            @Override
            public void channelRead(ChannelHandlerContext ctx, Object msg) {
                ReferenceCountUtil.release(msg); // the real decoder reads and releases it
            }
        };
        EmbeddedChannel ch = ours != null ? new EmbeddedChannel(ours, decoder) : new EmbeddedChannel(decoder);
        // like the game: each decompressed packet arrives as a pooled direct buffer – made before timing
        PooledByteBufAllocator alloc = PooledByteBufAllocator.DEFAULT;
        int n = packets.size();
        long nanos = 0, allocated = 0;
        int batch = 20_000;
        for (int from = 0; from < n; from += batch) {
            int to = Math.min(n, from + batch);
            ByteBuf[] bufs = new ByteBuf[to - from];
            for (int i = from; i < to; i++) {
                ByteBuf b = alloc.directBuffer(packets.get(i).length);
                b.writeBytes(packets.get(i));
                bufs[i - from] = b;
            }
            long a0 = mx.getThreadAllocatedBytes(tid);
            long t0 = System.nanoTime();
            for (ByteBuf b : bufs) ch.pipeline().fireChannelRead(b);
            nanos += System.nanoTime() - t0;
            allocated += mx.getThreadAllocatedBytes(tid) - a0;
        }
        ch.finish();
        return new double[] {(double) nanos / n, (double) allocated / n};
    }
}

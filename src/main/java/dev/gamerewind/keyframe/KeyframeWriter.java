package dev.gamerewind.keyframe;

import dev.gamerewind.format.RecordType;

/** Builds keyframe packets in a reused buffer and passes each one to the {@link KeyframeSink}. */
final class KeyframeWriter {
    private final Wr w = new Wr();
    private KeyframeSink sink;
    int packets;
    long bytes;

    KeyframeWriter start(KeyframeSink sink) {
        this.sink = sink;
        packets = 0;
        bytes = 0;
        return this;
    }

    /** Starts a packet with the given id; finish it with {@link #end()}. */
    Wr begin(int packetId) {
        return w.reset().varInt(packetId);
    }

    /** Starts a packet whose id the caller writes itself (copied spawn packets). */
    Wr beginRaw() {
        return w.reset();
    }

    void end() {
        sink.record(RecordType.MC_PACKET, w.a, 0, w.n);
        packets++;
        bytes += w.n;
    }

    /** A complete packet as received (incl. id). */
    void raw(byte[] packet) {
        sink.record(RecordType.MC_PACKET, packet, 0, packet.length);
        packets++;
        bytes += packet.length;
    }

    void record(byte type, byte[] data, int off, int len) {
        sink.record(type, data, off, len);
        bytes += len;
    }
}

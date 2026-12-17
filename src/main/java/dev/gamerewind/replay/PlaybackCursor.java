package dev.gamerewind.replay;

import dev.gamerewind.format.RecordType;

import java.nio.ByteBuffer;

/**
 * Decides which recorded packets reach the replay client (Minecraft-independent, so it is tested offline):
 * <ul>
 *   <li>a keyframe is applied only when playback starts at it (file start, after {@link #restartAt}),</li>
 *   <li>every later keyframe is skipped – it only repeats state the client already has,</li>
 *   <li>a start at the beginning of a session (no keyframe record, Join Game comes first) works as well.</li>
 * </ul>
 * Client thread only.
 */
public final class PlaybackCursor {
    /** Receives a packet ({@code [VarInt id][fields]}) to apply. */
    @FunctionalInterface
    public interface PacketSink {
        void packet(ByteBuffer buffer, int index, int length);
    }

    private final ReplayStream stream;
    private boolean applyNextKeyframe = true;
    private boolean inSkippedKeyframe;
    private PacketSink ownEffects;

    public PlaybackCursor(ReplayStream stream) {
        this.stream = stream;
    }

    /** Receives the {@code OWN_EFFECT} records (own sounds, block breaking, cracks), in stream order. */
    public void setOwnEffects(PacketSink sink) {
        this.ownEffects = sink;
    }

    /** Hands every packet with a time up to {@code targetUs} to {@code sink}, in order. */
    public void applyUntil(long targetUs, PacketSink sink) {
        applyUntil(targetUs, sink, null);
    }

    /**
     * Like {@link #applyUntil(long, PacketSink)}; {@code selfCamera} (may be null) also gets the
     * {@code SELF_CAMERA} records (the exact own position of every tick), in stream order.
     */
    public void applyUntil(long targetUs, PacketSink sink, PacketSink selfCamera) {
        while (stream.peek() && stream.timeUs() <= targetUs) {
            byte type = stream.type();
            if (type == RecordType.KEYFRAME_BEGIN) {
                inSkippedKeyframe = !applyNextKeyframe;
                applyNextKeyframe = false;
            } else if (type == RecordType.KEYFRAME_END) {
                inSkippedKeyframe = false;
            } else {
                applyNextKeyframe = false;
                if (type == RecordType.MC_PACKET && !inSkippedKeyframe) {
                    sink.packet(stream.buffer(), stream.index(), stream.length());
                } else if (type == RecordType.SELF_CAMERA && selfCamera != null && !inSkippedKeyframe) {
                    selfCamera.packet(stream.buffer(), stream.index(), stream.length());
                } else if (type == RecordType.OWN_EFFECT && ownEffects != null && !inSkippedKeyframe) {
                    ownEffects.packet(stream.buffer(), stream.index(), stream.length());
                }
            }
            stream.advance();
        }
    }

    /**
     * Right after {@link #restartAt}: applies only the keyframe there ({@code KEYFRAME_BEGIN} up to and including
     * {@code KEYFRAME_END}), so the caller can finish it before playing on. Returns false – and consumes nothing –
     * if the segment does not start with a keyframe (the start of a session); {@link #applyUntil} then works as
     * usual.
     */
    public boolean applyKeyframe(PacketSink sink, PacketSink selfCamera) {
        if (!stream.peek() || stream.type() != RecordType.KEYFRAME_BEGIN) return false;
        stream.advance();
        applyNextKeyframe = false;
        inSkippedKeyframe = false;
        while (stream.peek()) {
            byte type = stream.type();
            if (type == RecordType.KEYFRAME_END) {
                stream.advance();
                break;
            }
            if (type == RecordType.MC_PACKET) {
                sink.packet(stream.buffer(), stream.index(), stream.length());
            } else if (type == RecordType.SELF_CAMERA && selfCamera != null) {
                selfCamera.packet(stream.buffer(), stream.index(), stream.length());
            }
            stream.advance();
        }
        return true;
    }

    /** Continues at segment {@code segment} (a keyframe segment); its keyframe will be applied. */
    public void restartAt(int segment) {
        stream.seekToSegment(segment);
        applyNextKeyframe = true;
        inSkippedKeyframe = false;
    }

    /** True once everything up to the end of the file was handed out. */
    public boolean atEnd() {
        return !stream.peek();
    }
}

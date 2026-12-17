package dev.gamerewind.keyframe;

/** Receives the records of a keyframe, in order (record type + bytes, see {@code RecordType}). */
@FunctionalInterface
public interface KeyframeSink {
    /** The array may be reused after the call returns: copy what you keep. */
    void record(byte type, byte[] data, int off, int len);
}

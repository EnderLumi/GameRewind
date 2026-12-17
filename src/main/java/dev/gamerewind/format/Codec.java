package dev.gamerewind.format;

import java.nio.ByteBuffer;

/**
 * Compression of whole segments. Instances are NOT thread-safe: every thread uses its own instance
 * (see {@link Codecs#create(int)}). Implementations reuse their native state between calls.
 */
public interface Codec extends AutoCloseable {
    /** Stored in every segment header so readers pick the matching codec. */
    int id();

    String name();

    /** Upper bound of the compressed size for {@code srcLen} input bytes. */
    int maxCompressedLength(int srcLen);

    /**
     * Compresses {@code src} (position..limit) into {@code dst} (from its position).
     * {@code dst} must have at least {@link #maxCompressedLength} bytes remaining.
     * Advances both positions. Returns the number of bytes written.
     */
    int compress(ByteBuffer src, ByteBuffer dst);

    /**
     * Decompresses {@code src} (position..limit) into {@code dst} (from its position), expecting exactly
     * {@code uncompressedLen} bytes. Advances both positions.
     */
    void decompress(ByteBuffer src, ByteBuffer dst, int uncompressedLen) throws GrwFormatException;

    @Override
    void close();
}

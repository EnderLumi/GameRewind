package dev.gamerewind.format;

import java.nio.ByteBuffer;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/**
 * Raw DEFLATE (no zlib header/checksum: every segment already has its own CRC32) using the JDK's
 * native zlib. Works directly on (direct) ByteBuffers, so no copies to byte[] are needed.
 */
public final class DeflateCodec implements Codec {
    public static final int ID = 1;

    private final Deflater deflater;
    private final Inflater inflater;
    private final int level;

    public DeflateCodec(int level) {
        if (level < 0 || level > 9) throw new IllegalArgumentException("level " + level);
        this.level = level;
        this.deflater = new Deflater(level, true);
        this.inflater = new Inflater(true);
    }

    @Override
    public int id() {
        return ID;
    }

    @Override
    public String name() {
        return "deflate-" + level;
    }

    @Override
    public int maxCompressedLength(int srcLen) {
        // zlib's deflateBound for raw streams plus generous slack
        return srcLen + (srcLen >>> 12) + (srcLen >>> 14) + (srcLen >>> 25) + 64;
    }

    @Override
    public int compress(ByteBuffer src, ByteBuffer dst) {
        int start = dst.position();
        deflater.reset();
        deflater.setInput(src);
        deflater.finish();
        while (!deflater.finished()) {
            if (!dst.hasRemaining()) {
                throw new IllegalStateException("destination too small for compressed segment");
            }
            deflater.deflate(dst, Deflater.NO_FLUSH);
        }
        return dst.position() - start;
    }

    @Override
    public void decompress(ByteBuffer src, ByteBuffer dst, int uncompressedLen) throws GrwFormatException {
        if (dst.remaining() < uncompressedLen) throw new IllegalArgumentException("destination too small");
        int start = dst.position();
        int limit = dst.limit();
        dst.limit(start + uncompressedLen);
        inflater.reset();
        inflater.setInput(src);
        try {
            while (dst.hasRemaining()) {
                // 0 means finished, needs more input or needs a dictionary: all are "stop" for us
                if (inflater.inflate(dst) == 0) break;
            }
        } catch (DataFormatException e) {
            throw new GrwFormatException("Corrupt segment data: " + e.getMessage());
        } finally {
            dst.limit(limit);
        }
        if (dst.position() - start != uncompressedLen) {
            throw new GrwFormatException("Segment decompressed to " + (dst.position() - start)
                + " bytes, expected " + uncompressedLen);
        }
    }

    @Override
    public void close() {
        deflater.end();
        inflater.end();
    }
}

package dev.gamerewind.format;

import java.nio.ByteBuffer;

/** No compression (debugging, benchmarks). */
public final class StoreCodec implements Codec {
    public static final int ID = 0;

    @Override
    public int id() {
        return ID;
    }

    @Override
    public String name() {
        return "store";
    }

    @Override
    public int maxCompressedLength(int srcLen) {
        return srcLen;
    }

    @Override
    public int compress(ByteBuffer src, ByteBuffer dst) {
        int n = src.remaining();
        dst.put(src);
        return n;
    }

    @Override
    public void decompress(ByteBuffer src, ByteBuffer dst, int uncompressedLen) throws GrwFormatException {
        if (src.remaining() != uncompressedLen) {
            throw new GrwFormatException("Stored segment has " + src.remaining() + " bytes, expected " + uncompressedLen);
        }
        dst.put(src);
    }

    @Override
    public void close() {}
}

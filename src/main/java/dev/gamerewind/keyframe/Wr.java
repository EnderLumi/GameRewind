package dev.gamerewind.keyframe;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** Growable writer for protocol-47 packet bytes. Reused by the keyframe writer (recorder thread only). */
final class Wr {
    byte[] a = new byte[256];
    int n;

    Wr reset() {
        n = 0;
        return this;
    }

    private void ensure(int more) {
        if (n + more > a.length) a = Arrays.copyOf(a, Math.max(a.length * 2, n + more));
    }

    Wr u8(int v) {
        ensure(1);
        a[n++] = (byte) v;
        return this;
    }

    Wr bool(boolean v) {
        return u8(v ? 1 : 0);
    }

    Wr i16(int v) {
        ensure(2);
        a[n++] = (byte) (v >>> 8);
        a[n++] = (byte) v;
        return this;
    }

    Wr i32(int v) {
        ensure(4);
        a[n++] = (byte) (v >>> 24);
        a[n++] = (byte) (v >>> 16);
        a[n++] = (byte) (v >>> 8);
        a[n++] = (byte) v;
        return this;
    }

    Wr i64(long v) {
        i32((int) (v >>> 32));
        return i32((int) v);
    }

    Wr f32(float v) {
        return i32(Float.floatToIntBits(v));
    }

    Wr f64(double v) {
        return i64(Double.doubleToLongBits(v));
    }

    Wr varInt(int v) {
        ensure(5);
        while ((v & ~0x7F) != 0) {
            a[n++] = (byte) ((v & 0x7F) | 0x80);
            v >>>= 7;
        }
        a[n++] = (byte) v;
        return this;
    }

    Wr varLong(long v) {
        ensure(10);
        while ((v & ~0x7FL) != 0) {
            a[n++] = (byte) ((v & 0x7F) | 0x80);
            v >>>= 7;
        }
        a[n++] = (byte) v;
        return this;
    }

    Wr string(String s) {
        byte[] bytes = s.getBytes(StandardCharsets.UTF_8);
        varInt(bytes.length);
        return bytes(bytes, 0, bytes.length);
    }

    Wr bytes(byte[] src) {
        return bytes(src, 0, src.length);
    }

    Wr bytes(byte[] src, int off, int len) {
        ensure(len);
        System.arraycopy(src, off, a, n, len);
        n += len;
        return this;
    }

    Wr bytes(ByteBuffer src, int index, int len) {
        ensure(len);
        src.get(index, a, n, len);
        n += len;
        return this;
    }

    byte[] toByteArray() {
        return Arrays.copyOf(a, n);
    }

    /** Overwrites 4 bytes at {@code at} (patching a position field). */
    void putI32(int at, int v) {
        a[at] = (byte) (v >>> 24);
        a[at + 1] = (byte) (v >>> 16);
        a[at + 2] = (byte) (v >>> 8);
        a[at + 3] = (byte) v;
    }
}

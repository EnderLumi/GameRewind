package dev.gamerewind.mc;

import dev.gamerewind.capture.SpscByteRing;
import dev.gamerewind.format.RecordType;
import net.minecraft.entity.Entity;
import net.minecraft.entity.living.player.PlayerEntity;

import java.nio.ByteBuffer;

/**
 * SELF_CAMERA records (spec 4.3): the exact own camera, because vanilla packets round rotations to 1.4°.
 * Payload, big-endian, 33 bytes: float yaw, float pitch, double x, double y, double z,
 * u8 flags (1 = onGround, 2 = sneaking, 4 = sprinting). Client thread only.
 */
public final class SelfCamera {
    public static final int SIZE = 33;
    private final byte[] scratch = new byte[SIZE];
    private final ByteBuffer out = ByteBuffer.wrap(scratch);

    public boolean write(SpscByteRing mainRing, Entity player) {
        out.clear();
        out.putFloat(player.yaw);
        out.putFloat(player.pitch);
        out.putDouble(player.x);
        out.putDouble(player.y);
        out.putDouble(player.z);
        int flags = (player.onGround ? 1 : 0) | (player.isSneaking() ? 2 : 0) | (player.isSprinting() ? 4 : 0)
            | (player instanceof PlayerEntity p && p.abilities.flying ? 8 : 0); // 8: since 0.5.4
        out.put((byte) flags);
        return mainRing.tryWrite(RecordType.SELF_CAMERA, (byte) 0, System.nanoTime(), scratch, 0, SIZE);
    }

    /** Decoded record (tools, verifier, later the player camera). */
    public record Sample(float yaw, float pitch, double x, double y, double z, int flags) {
        public static Sample read(ByteBuffer buf, int index) {
            return new Sample(buf.getFloat(index), buf.getFloat(index + 4), buf.getDouble(index + 8),
                buf.getDouble(index + 16), buf.getDouble(index + 24), buf.get(index + 32) & 0xFF);
        }
    }
}

import dev.gamerewind.format.*;
import dev.gamerewind.mc.SelfCamera;
import io.netty.buffer.Unpooled;
import net.minecraft.network.NetworkProtocol;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.PacketFlow;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.s2c.play.*;

import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.*;

/**
 * Who broke which block and which effects the server sent for it (0.5.3 investigation): for every block that
 * became air, the nearest dig sound, whether another player's mining cracks were on it, and how far the
 * recording player was away. Tells whether the server sends break effects (World Event 2001) or only sounds.
 * Usage: BreakScan recording.grw
 */
public class BreakScan {
    static Packet<?> decode(byte[] b) {
        try {
            PacketByteBuf pb = new PacketByteBuf(Unpooled.wrappedBuffer(b));
            int id = pb.readVarInt();
            Packet<?> p = NetworkProtocol.PLAY.createPacket(PacketFlow.CLIENTBOUND, id);
            if (p == null) return null;
            p.read(pb);
            return p;
        } catch (Exception e) {
            return null;
        }
    }

    static long key(int x, int y, int z) { return ((long) x << 38) | ((long) (y & 0xFFF) << 26) | (z & 0x3FFFFFFL); }

    record Event(long t, int x, int y, int z, double sx, double sy, double sz) {}
    record Sound(long t, String name, double x, double y, double z) {}

    public static void main(String[] a) throws Exception {
        List<Event> airs = new ArrayList<>(), places = new ArrayList<>();
        List<Sound> sounds = new ArrayList<>();
        Map<Long, Long> lastCrack = new HashMap<>();
        Map<Long, Long> crackAtAir = new HashMap<>();
        double sx = 0, sy = 0, sz = 0;
        int kfDepth = 0;
        try (GrwReader r = GrwReader.openLenient(Path.of(a[0]))) {
            RecordCursor c = new RecordCursor();
            for (int i = 0; i < r.segments().size(); i++) {
                c.reset(r.readPayload(i), r.segments().get(i).startUs());
                while (c.next()) {
                    if (c.type() == RecordType.KEYFRAME_BEGIN) { kfDepth = 1; continue; }
                    if (c.type() == RecordType.KEYFRAME_END) { kfDepth = 0; continue; }
                    if (c.type() == RecordType.SELF_CAMERA) {
                        SelfCamera.Sample s = SelfCamera.Sample.read(c.buffer(), c.payloadIndex());
                        sx = s.x(); sy = s.y(); sz = s.z();
                        continue;
                    }
                    if (c.type() != RecordType.MC_PACKET || kfDepth > 0) continue;
                    byte[] b = new byte[c.length()];
                    c.buffer().get(c.payloadIndex(), b);
                    int id = b[0] & 0xFF;
                    long t = c.timeUs();
                    if (id == 0x25) {
                        Packet<?> p = decode(b);
                        if (p instanceof BlockMiningProgressS2CPacket m) {
                            var pos = m.getPos();
                            lastCrack.put(key(pos.getX(), pos.getY(), pos.getZ()), t);
                        }
                    } else if (id == 0x29) {
                        Packet<?> p = decode(b);
                        if (p instanceof SoundEventS2CPacket se && se.getSound().startsWith("dig."))
                            sounds.add(new Sound(t, se.getSound(), se.getX(), se.getY(), se.getZ()));
                    } else if (id == 0x23 && b.length >= 10) {
                        long v = ByteBuffer.wrap(b).getLong(1);
                        int x = (int) (v >> 38), y = (int) ((v >> 26) & 0xFFF), z = (int) (v << 38 >> 38);
                        Event e = new Event(t, x, y, z, sx, sy, sz);
                        if (b[9] == 0) {
                            airs.add(e);
                            Long ct = lastCrack.get(key(x, y, z));
                            if (ct != null && t - ct < 3_000_000) crackAtAir.put(key(x, y, z) ^ t, ct);
                        } else places.add(e);
                    }
                }
            }
        }
        int withSound = 0, byOther = 0, byOtherWithSound = 0, ownWithSound = 0, own = 0;
        for (Event e : airs) {
            boolean other = crackAtAir.containsKey(key(e.x, e.y, e.z) ^ e.t);
            Sound near = nearest(sounds, e.t, e.x + 0.5, e.y + 0.5, e.z + 0.5);
            double dist = Math.sqrt(sq(e.sx - e.x - 0.5) + sq(e.sy + 1.62 - e.y - 0.5) + sq(e.sz - e.z - 0.5));
            if (near != null) withSound++;
            if (other) { byOther++; if (near != null) byOtherWithSound++; }
            else { own++; if (near != null) ownWithSound++; }
            System.out.printf("  air %d,%d,%d  t=%.2fs  cracks by other: %s  self distance %.1f  dig sound: %s%n", e.x, e.y, e.z,
                    e.t / 1e6, other, dist, near == null ? "-" : near.name + " dt=" + (near.t - e.t) / 1000 + "ms");
        }
        int placeSound = 0;
        for (Event e : places) if (nearest(sounds, e.t, e.x + 0.5, e.y + 0.5, e.z + 0.5) != null) placeSound++;
        System.out.println("== " + Path.of(a[0]).getFileName());
        System.out.printf("  blocks to air: %d (cracked by another player: %d, %d with a dig sound; no cracks: %d, %d with a dig sound)%n",
                airs.size(), byOther, byOtherWithSound, own, ownWithSound);
        System.out.printf("  blocks placed/changed: %d, %d with a dig sound; dig sounds total: %d%n", places.size(), placeSound, sounds.size());
    }

    static double sq(double d) { return d * d; }

    static Sound nearest(List<Sound> sounds, long t, double x, double y, double z) {
        Sound best = null;
        for (Sound s : sounds) {
            if (Math.abs(s.t - t) > 300_000) continue;
            if (sq(s.x - x) + sq(s.y - y) + sq(s.z - z) > 1.0) continue;
            if (best == null || Math.abs(s.t - t) < Math.abs(best.t - t)) best = s;
        }
        return best;
    }
}

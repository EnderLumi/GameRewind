import dev.gamerewind.format.*;
import io.netty.buffer.Unpooled;
import net.minecraft.entity.living.attribute.AttributeModifier;
import net.minecraft.network.NetworkProtocol;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.PacketFlow;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.s2c.play.*;

import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.*;

/**
 * How other players move in a recording (0.5.4 investigation, "the view of another player lags"): movement
 * packets per player and the gaps between them, look-only packets, head-look packets, and whether the server
 * sends their speed (movement speed attribute incl. the sprint modifier) or only the sprint flag.
 * Usage: MoveScan recording.grw
 */
public class MoveScan {
    static final UUID SPRINT = UUID.fromString("662A6B8D-DA3E-4C1C-8813-96EA6097278D");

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

    static int varInt(byte[] b, int at) {
        int v = 0;
        for (int k = 0; k < 5; k++) { int c = b[at + k] & 0xFF; v |= (c & 0x7F) << (7 * k); if ((c & 0x80) == 0) break; }
        return v;
    }

    public static void main(String[] a) throws Exception {
        Set<Integer> players = new HashSet<>();
        Map<Integer, Integer> moves = new TreeMap<>(), looks = new TreeMap<>(), heads = new TreeMap<>(), teleports = new TreeMap<>();
        Map<Integer, Integer> speedPackets = new TreeMap<>(), sprintModifier = new TreeMap<>(), sprintFlag = new TreeMap<>();
        Map<Integer, Long> lastMove = new HashMap<>();
        Map<Integer, int[]> gaps = new TreeMap<>(); // ≤55 ms, ≤105, ≤155, more
        Map<Integer, Boolean> sprinting = new HashMap<>();
        int self = Integer.MIN_VALUE, kf = 0;
        try (GrwReader r = GrwReader.openLenient(Path.of(a[0]))) {
            RecordCursor c = new RecordCursor();
            for (int i = 0; i < r.segments().size(); i++) {
                c.reset(r.readPayload(i), r.segments().get(i).startUs());
                while (c.next()) {
                    if (c.type() == RecordType.KEYFRAME_BEGIN) { kf = 1; continue; }
                    if (c.type() == RecordType.KEYFRAME_END) { kf = 0; continue; }
                    if (c.type() != RecordType.MC_PACKET || kf > 0) continue;
                    byte[] b = new byte[c.length()];
                    c.buffer().get(c.payloadIndex(), b);
                    int id = b[0] & 0xFF;
                    long t = c.timeUs();
                    if (id == 0x01) { self = ByteBuffer.wrap(b).getInt(1); continue; }
                    if (id == 0x0C) { players.add(varInt(b, 1)); continue; }
                    if (id < 0x14 || id > 0x20 || id == 0x1A || id == 0x1B || id == 0x1C || id == 0x1D || id == 0x1E || id == 0x1F) {
                        if (id == 0x1C) {
                            Packet<?> p = decode(b);
                            if (p instanceof EntityDataS2CPacket d && players.contains(d.getId()) && d.getDataEntries() != null) {
                                for (var e : d.getDataEntries()) {
                                    if (e.getId() == 0 && e.getValue() instanceof Byte f) {
                                        boolean s = (f & 8) != 0;
                                        if (!Objects.equals(sprinting.put(d.getId(), s), s)) sprintFlag.merge(d.getId(), 1, Integer::sum);
                                    }
                                }
                            }
                        }
                        continue;
                    }
                    int eid = varInt(b, 1);
                    if (!players.contains(eid)) continue;
                    if (id == 0x20) {
                        Packet<?> p = decode(b);
                        if (p instanceof EntityAttributesS2CPacket at) {
                            for (var en : at.getEntries()) {
                                if (!en.getId().equals("generic.movementSpeed")) continue;
                                speedPackets.merge(eid, 1, Integer::sum);
                                for (AttributeModifier m : en.getModifiers()) if (SPRINT.equals(m.getId())) sprintModifier.merge(eid, 1, Integer::sum);
                            }
                        }
                        continue;
                    }
                    if (id == 0x19) { heads.merge(eid, 1, Integer::sum); continue; }
                    if (id == 0x16) { looks.merge(eid, 1, Integer::sum); continue; }
                    if (id == 0x14) continue;
                    if (id == 0x18) teleports.merge(eid, 1, Integer::sum); else moves.merge(eid, 1, Integer::sum);
                    Long last = lastMove.put(eid, t);
                    if (last != null) {
                        long g = (t - last) / 1000;
                        int[] h = gaps.computeIfAbsent(eid, k -> new int[4]);
                        h[g <= 55 ? 0 : g <= 105 ? 1 : g <= 155 ? 2 : 3]++;
                    }
                }
            }
        }
        System.out.println("== " + Path.of(a[0]).getFileName() + " (own " + self + ")");
        for (int p : players) {
            if (!moves.containsKey(p)) continue;
            int[] h = gaps.getOrDefault(p, new int[4]);
            System.out.printf("  %d: moves %d, teleports %d, look-only %d, head-look %d; gaps ≤55ms %d, ≤105 %d, ≤155 %d, more %d; speed attribute %d (sprint modifier in %d), sprint flag changes %d%n",
                p, moves.get(p), teleports.getOrDefault(p, 0), looks.getOrDefault(p, 0), heads.getOrDefault(p, 0), h[0], h[1], h[2], h[3],
                speedPackets.getOrDefault(p, 0), sprintModifier.getOrDefault(p, 0), sprintFlag.getOrDefault(p, 0));
        }
    }
}

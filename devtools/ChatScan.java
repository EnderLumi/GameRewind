import dev.gamerewind.format.*;
import io.netty.buffer.Unpooled;
import net.minecraft.network.NetworkProtocol;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.PacketFlow;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.s2c.play.*;

import java.nio.file.Path;
import java.util.*;

/**
 * What the game detection can see in a recording (M6/M7): every chat line (plain text, type), title/subtitle,
 * world change (Join Game/Respawn) and sidebar line change (team prefix+suffix), with the time from the start.
 * Same strings the live detection gets. Usage: ChatScan recording.grw [sidebar]
 */
public class ChatScan {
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

    static String plain(String s) {
        return s == null ? "" : s.replaceAll("§.", "");
    }

    public static void main(String[] a) throws Exception {
        boolean sidebar = a.length > 1 && a[1].equals("sidebar");
        long t0 = Long.MIN_VALUE;
        int kf = 0;
        System.out.println("== " + Path.of(a[0]).getFileName());
        try (GrwReader r = GrwReader.openLenient(Path.of(a[0]))) {
            RecordCursor c = new RecordCursor();
            for (int i = 0; i < r.segments().size(); i++) {
                c.reset(r.readPayload(i), r.segments().get(i).startUs());
                while (c.next()) {
                    if (t0 == Long.MIN_VALUE) t0 = c.timeUs();
                    if (c.type() == RecordType.KEYFRAME_BEGIN) { kf = 1; continue; }
                    if (c.type() == RecordType.KEYFRAME_END) { kf = 0; continue; }
                    if (c.type() != RecordType.MC_PACKET || kf > 0) continue;
                    byte[] b = c.copyBytes();
                    int id = b[0] & 0xFF;
                    String time = String.format("%7.2f", (c.timeUs() - t0) / 1e6);
                    if (id == 0x01) System.out.println(time + "  [join game]");
                    else if (id == 0x07) System.out.println(time + "  [respawn dim " + java.nio.ByteBuffer.wrap(b).getInt(1) + "]");
                    else if (id == 0x02) {
                        Packet<?> p = decode(b);
                        if (p instanceof ChatMessageS2CPacket m && m.getMessage() != null) {
                            String txt = plain(m.getMessage().getString());
                            if (m.getType() == 2) System.out.println(time + "  actionbar: " + txt);
                            else if (!txt.isBlank()) System.out.println(time + "  chat: " + txt);
                        }
                    } else if (id == 0x45) {
                        Packet<?> p = decode(b);
                        if (p instanceof TitlesS2CPacket t && t.getText() != null) {
                            System.out.println(time + "  " + t.getType().name().toLowerCase() + ": " + plain(t.getText().getString()));
                        }
                    } else if (id == 0x3E && sidebar) {
                        Packet<?> p = decode(b);
                        if (p instanceof TeamS2CPacket t && (t.getAction() == 0 || t.getAction() == 2)) {
                            String line = plain(t.getPrefix() + t.getSuffix());
                            if (!line.isBlank()) System.out.println(time + "  sidebar " + t.getName() + ": " + line);
                        }
                    }
                }
            }
        }
    }
}

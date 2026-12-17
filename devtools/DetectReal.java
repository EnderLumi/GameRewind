import dev.gamerewind.detect.*;
import dev.gamerewind.format.*;
import io.netty.buffer.Unpooled;
import net.minecraft.network.NetworkProtocol;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.PacketFlow;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.s2c.play.*;

import java.nio.file.Path;

/**
 * The game detection (shipped rules) over a real recording: feeds every chat line, title and world change in
 * order with its time, prints game starts, markers and ends. Usage: DetectReal recording.grw [server address]
 */
public class DetectReal {
    public static void main(String[] a) throws Exception {
        String address = a.length > 1 ? a[1] : "eu.minemen.club";
        RuleSet set = RuleSet.defaults();
        ServerRules rules = set.forAddress(address);
        String[] self = {"?"};
        long[] t0 = {Long.MIN_VALUE};
        long[] now = {0};
        System.out.println("== " + Path.of(a[0]).getFileName() + " rules: " + (rules == null ? "none" : rules.name()));
        GameDetector.Listener l = new GameDetector.Listener() {
            public void gameStarted(GameInfo info, String cause) { System.out.printf("%7.2f  START  %s%n", now[0] / 1e3, cause); }
            public void gameEnded(GameInfo info, String reason) { System.out.printf("%7.2f  END    %s  → %s%n", now[0] / 1e3, reason, info); }
            public void gameCancelled(GameInfo info, String reason) { System.out.printf("%7.2f  NEVER BEGAN  %s  → %s%n", now[0] / 1e3, reason, info); }
            public void marker(String type, String label) { System.out.printf("%7.2f  %-9s %s%n", now[0] / 1e3, type, label); }
        };
        GameDetector d = null;
        try (GrwReader r = GrwReader.openLenient(Path.of(a[0]))) {
            String meta = r.metadataJson();
            var m = java.util.regex.Pattern.compile("\"name\"\\s*:\\s*\"([^\"]+)\"").matcher(meta);
            if (m.find()) self[0] = m.group(1);
            d = new GameDetector(rules == null ? null : rules.forPlayer(self[0]), GameDetector.Fallback.NONE, l, null);
            RecordCursor c = new RecordCursor();
            int kf = 0;
            for (int i = 0; i < r.segments().size(); i++) {
                c.reset(r.readPayload(i), r.segments().get(i).startUs());
                while (c.next()) {
                    if (t0[0] == Long.MIN_VALUE) t0[0] = c.timeUs();
                    now[0] = (c.timeUs() - t0[0]) / 1000;
                    d.tick(now[0]);
                    if (c.type() == RecordType.KEYFRAME_BEGIN) { kf = 1; continue; }
                    if (c.type() == RecordType.KEYFRAME_END) { kf = 0; continue; }
                    if (c.type() != RecordType.MC_PACKET || kf > 0) continue;
                    byte[] b = c.copyBytes();
                    int id = b[0] & 0xFF;
                    if (id == 0x01) d.worldChange(now[0]);
                    else if (id == 0x02 || id == 0x45) {
                        PacketByteBuf pb = new PacketByteBuf(Unpooled.wrappedBuffer(b));
                        pb.readVarInt();
                        Packet<?> p = NetworkProtocol.PLAY.createPacket(PacketFlow.CLIENTBOUND, id);
                        try { p.read(pb); } catch (Exception e) { continue; }
                        if (p instanceof ChatMessageS2CPacket cm && cm.getMessage() != null) d.chat(cm.getMessage().getFormattedString(), cm.getType() == 2, now[0]);
                        if (p instanceof TitlesS2CPacket t && t.getText() != null) {
                            if (t.getType() == TitlesS2CPacket.Type.TITLE) d.title(t.getText().getFormattedString(), false, now[0]);
                            else if (t.getType() == TitlesS2CPacket.Type.SUBTITLE) d.title(t.getText().getFormattedString(), true, now[0]);
                        }
                    }
                }
            }
        }
        d.disconnect(now[0]);
    }
}

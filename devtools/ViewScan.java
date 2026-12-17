import dev.gamerewind.format.*;
import io.netty.buffer.Unpooled;
import net.minecraft.entity.data.SyncedData;
import net.minecraft.network.NetworkProtocol;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.PacketFlow;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.s2c.play.*;

import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.*;

/**
 * What a recording holds for the player views (0.5.2 investigation): own and other players' arm swings, health
 * of other players (synced data 6 and scoreboard), scoreboard objectives/slots, chunks loaded over loaded
 * chunks (1.8 "invisible player" bug), player spawns without a tab entry.
 * Usage: ViewScan recording.grw
 */
public class ViewScan {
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

    public static void main(String[] a) throws Exception {
        int selfId = Integer.MIN_VALUE;
        Set<Integer> players = new HashSet<>();
        Map<Integer, String> names = new HashMap<>();
        Map<UUID, String> tab = new HashMap<>();
        Map<Integer, Integer> swings = new TreeMap<>();
        Map<Integer, Integer> hurts = new TreeMap<>();
        Map<Integer, Integer> cracks = new TreeMap<>();
        int breakEvents = 0, blockToAir = 0;
        Map<Integer, Integer> worldEvents = new TreeMap<>();
        Map<String, Integer> soundNames = new TreeMap<>();
        Map<Integer, Integer> particles = new TreeMap<>();
        Map<Integer, Integer> health = new TreeMap<>();
        Map<Integer, Set<Float>> healthValues = new TreeMap<>();
        Map<String, String> objectives = new LinkedHashMap<>();
        Map<Integer, String> slots = new TreeMap<>();
        Map<String, Integer> scoreCount = new LinkedHashMap<>();
        Map<String, String> scoreSample = new LinkedHashMap<>();
        Set<Long> loaded = new HashSet<>();
        int reloadOverLoaded = 0, spawnsWithoutTab = 0, kfDepth = 0;
        long t0 = Long.MIN_VALUE;
        try (GrwReader r = GrwReader.openLenient(Path.of(a[0]))) {
            RecordCursor c = new RecordCursor();
            for (int i = 0; i < r.segments().size(); i++) {
                c.reset(r.readPayload(i), r.segments().get(i).startUs());
                while (c.next()) {
                    if (t0 == Long.MIN_VALUE) t0 = c.timeUs();
                    if (c.type() == RecordType.KEYFRAME_BEGIN) { kfDepth = 1; continue; }
                    if (c.type() == RecordType.KEYFRAME_END) { kfDepth = 0; continue; }
                    if (c.type() != RecordType.MC_PACKET || kfDepth > 0) continue;
                    byte[] b = new byte[c.length()];
                    c.buffer().get(c.payloadIndex(), b);
                    int id = b[0] & 0xFF;
                    if (id == 0x01) { selfId = ByteBuffer.wrap(b).getInt(1); loaded.clear(); continue; }
                    if (id == 0x07) { int dim = ByteBuffer.wrap(b).getInt(1); continue; }
                    if (id == 0x21) {
                        ByteBuffer bb = ByteBuffer.wrap(b);
                        int x = bb.getInt(1), z = bb.getInt(5);
                        boolean full = b[9] != 0;
                        int mask = bb.getShort(10) & 0xFFFF;
                        long k = ((long) x << 32) | (z & 0xFFFFFFFFL);
                        if (full && mask == 0) loaded.remove(k);
                        else if (full) { if (!loaded.add(k)) reloadOverLoaded++; }
                        continue;
                    }
                    if (id == 0x26) {
                        Packet<?> p = decode(b);
                        if (p instanceof WorldChunksS2CPacket w) {
                            for (int j = 0; j < w.getChunkCount(); j++) {
                                long k = ((long) w.getChunkX(j) << 32) | (w.getChunkZ(j) & 0xFFFFFFFFL);
                                if (!loaded.add(k)) reloadOverLoaded++;
                            }
                        }
                        continue;
                    }
                    if (id == 0x1A && b.length >= 6) {
                        int eid = ByteBuffer.wrap(b).getInt(1);
                        if (b[5] == 2) hurts.merge(eid, 1, Integer::sum);
                        continue;
                    }
                    if (id == 0x25) {
                        Packet<?> p = decode(b);
                        if (p instanceof BlockMiningProgressS2CPacket m) cracks.merge(m.getPlayerId(), 1, Integer::sum);
                        continue;
                    }
                    if (id == 0x28) {
                        int ev = ByteBuffer.wrap(b).getInt(1);
                        worldEvents.merge(ev, 1, Integer::sum);
                        if (ev == 2001) breakEvents++;
                        continue;
                    }
                    if (id == 0x29) {
                        Packet<?> p = decode(b);
                        if (p instanceof net.minecraft.network.packet.s2c.play.SoundEventS2CPacket se) {
                            String n = se.getSound();
                            int dot = n.indexOf('.');
                            soundNames.merge(dot > 0 ? n.substring(0, dot) + ".*" : n, 1, Integer::sum);
                        }
                        continue;
                    }
                    if (id == 0x2A && b.length >= 5) { particles.merge(ByteBuffer.wrap(b).getInt(1), 1, Integer::sum); continue; }
                    if (id == 0x23) { // [id][i64 position][VarInt block state]; 0 = air
                        if (b.length >= 10 && b[9] == 0) blockToAir++;
                        continue;
                    }
                    if (id != 0x0B && id != 0x1C && id != 0x0C && id != 0x38 && id != 0x3B && id != 0x3C && id != 0x3D) continue;
                    Packet<?> p = decode(b);
                    if (p instanceof AddPlayerS2CPacket s) {
                        players.add(s.getId());
                        names.put(s.getId(), tab.getOrDefault(s.getUuid(), "?" + s.getUuid()));
                        if (!tab.containsKey(s.getUuid())) spawnsWithoutTab++;
                        if (s.getDataEntries() != null) for (SyncedData.Entry e : s.getDataEntries()) {
                            if (e.getId() == 6) { health.merge(s.getId(), 1, Integer::sum); healthValues.computeIfAbsent(s.getId(), x -> new TreeSet<>()).add((Float) e.getValue()); }
                        }
                    } else if (p instanceof PlayerInfoS2CPacket info) {
                        for (var e : info.getEntries()) {
                            if (info.getAction() == PlayerInfoS2CPacket.Action.ADD_PLAYER) tab.put(e.getProfile().getId(), e.getProfile().getName());
                            else if (info.getAction() == PlayerInfoS2CPacket.Action.REMOVE_PLAYER) tab.remove(e.getProfile().getId());
                        }
                    } else if (p instanceof EntityAnimationS2CPacket an && an.getAction() == 0) {
                        swings.merge(an.getId(), 1, Integer::sum);
                    } else if (p instanceof EntityDataS2CPacket d && d.getDataEntries() != null) {
                        for (SyncedData.Entry e : d.getDataEntries()) {
                            if (e.getId() == 6 && players.contains(d.getId())) {
                                health.merge(d.getId(), 1, Integer::sum);
                                healthValues.computeIfAbsent(d.getId(), x -> new TreeSet<>()).add((Float) e.getValue());
                            }
                        }
                    } else if (p instanceof ScoreboardObjectiveS2CPacket o) {
                        objectives.put(o.getName(), "display '" + o.getDisplayName() + "' action " + o.getAction() + " type " + o.getRenderType());
                    } else if (p instanceof ScoreboardDisplayS2CPacket d) {
                        slots.put(d.getSlot(), d.getObjective());
                    } else if (p instanceof ScoreboardScoreS2CPacket s) {
                        scoreCount.merge(s.getObjective(), 1, Integer::sum);
                        scoreSample.merge(s.getObjective(), s.getOwner() + "=" + s.getScore(), (x, y) -> x.length() > 150 ? x : x + ", " + y);
                    }
                }
            }
        }
        System.out.println("== " + Path.of(a[0]).getFileName() + "  (own entity " + selfId + ")");
        System.out.println("  arm swings per entity: " + swings + (swings.containsKey(selfId) ? "" : "  (none for the own entity)"));
        System.out.println("  hurt (entity status 2) per entity: " + hurts);
        System.out.println("  mining cracks per breaker: " + cracks + ", block-break effects: " + breakEvents + ", single blocks set to air: " + blockToAir);
        System.out.println("  world events: " + worldEvents + "  sound groups: " + soundNames + "  particles: " + particles);
        System.out.println("  synced-data health (index 6) per player entity: " + health);
        for (var e : healthValues.entrySet()) {
            Set<Float> v = e.getValue();
            System.out.println("    " + e.getKey() + " " + names.get(e.getKey()) + ": " + v.size() + " values " + (v.size() > 12 ? new ArrayList<>(v).subList(0, 12) + "…" : v));
        }
        System.out.println("  objectives: " + objectives);
        System.out.println("  display slots (0 list, 1 sidebar, 2 below name): " + slots);
        System.out.println("  score updates per objective: " + scoreCount);
        for (var e : scoreSample.entrySet()) System.out.println("    " + e.getKey() + ": " + e.getValue());
        System.out.println("  full chunks loaded over a loaded chunk: " + reloadOverLoaded + ", player spawns without tab entry: " + spawnsWithoutTab);
    }
}

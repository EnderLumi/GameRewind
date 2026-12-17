package dev.gamerewind.keyframe;

import java.util.LinkedHashMap;

/**
 * Map items (0x34): scale, icons and the 128×128 colors, merged from the partial updates the server sends,
 * so maps in item frames or in hands look right after a keyframe. Like the client, maps belong to the world
 * and are forgotten on a world change.
 */
final class Maps {
    private static final class MapData {
        byte scale;
        byte[] icons = new byte[] {0}; // VarInt n + n×3 bytes, as received
        byte[] colors;                 // 128×128 or null until the first column update
    }

    private final LinkedHashMap<Integer, MapData> maps = new LinkedHashMap<>();

    int size() {
        return maps.size();
    }

    void clear() {
        maps.clear();
    }

    /**
     * {@code VarInt id, byte scale, VarInt n, n×(byte dirType, byte x, byte z), ubyte columns,
     * [byte rows, byte x, byte z, VarInt len, bytes]}.
     */
    void packet(Rd r) {
        int id = r.varInt();
        byte scale = r.i8();
        int iconsAt = r.pos();
        int n = r.varInt();
        r.skip(n * 3);
        byte[] icons = r.copy(iconsAt, r.pos());
        int columns = r.u8();
        MapData m = maps.computeIfAbsent(id, k -> new MapData());
        m.scale = scale;
        m.icons = icons;
        if (columns == 0) return;
        int rows = r.u8();
        int x0 = r.u8();
        int z0 = r.u8();
        int len = r.varInt();
        int dataAt = r.pos();
        r.skip(len);
        if (m.colors == null) m.colors = new byte[128 * 128];
        // same loop as the client (MapUpdateS2CPacket.apply)
        for (int i = 0; i < columns; i++) {
            for (int j = 0; j < rows; j++) {
                int src = i + j * columns;
                int dst = x0 + i + (z0 + j) * 128;
                if (src < len && dst >= 0 && dst < m.colors.length) {
                    m.colors[dst] = r.buffer().get(dataAt + src);
                }
            }
        }
    }

    void write(KeyframeWriter out) {
        for (var e : maps.entrySet()) {
            MapData m = e.getValue();
            Wr w = out.begin(Proto.MAP).varInt(e.getKey()).u8(m.scale).bytes(m.icons);
            if (m.colors == null) {
                w.u8(0);
            } else {
                w.u8(128).u8(128).u8(0).u8(0).varInt(m.colors.length).bytes(m.colors);
            }
            out.end();
        }
    }
}

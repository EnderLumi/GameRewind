package dev.gamerewind.mc;

import dev.gamerewind.core.Log;
import net.minecraft.network.NetworkProtocol;
import net.minecraft.network.PacketFlow;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.s2c.play.DisconnectS2CPacket;
import net.minecraft.network.packet.s2c.play.KeepAliveS2CPacket;

/** Startup self-check of the hard-coded packet ids used on the Netty thread. */
public final class PacketIds {
    private PacketIds() {}

    public static void verify() {
        try {
            Packet<?> keepAlive = NetworkProtocol.PLAY.createPacket(PacketFlow.CLIENTBOUND, 0x00);
            Packet<?> disconnect = NetworkProtocol.PLAY.createPacket(PacketFlow.CLIENTBOUND, 0x40);
            if (!(keepAlive instanceof KeepAliveS2CPacket) || !(disconnect instanceof DisconnectS2CPacket)) {
                Log.warn("Unexpected packet ids for KeepAlive/Disconnect: " + keepAlive + ", " + disconnect);
            }
        } catch (Exception e) {
            Log.warn("Packet id self-check failed", e);
        }
    }

    /** Clientbound PLAY packets of protocol 47 (wiki.vg names; runtime class names are obfuscated). */
    private static final String[] NAMES = {
        "Keep Alive", "Join Game", "Chat Message", "Time Update", "Entity Equipment", "Spawn Position",
        "Update Health", "Respawn", "Player Position And Look", "Held Item Change", "Use Bed", "Animation",
        "Spawn Player", "Collect Item", "Spawn Object", "Spawn Mob", "Spawn Painting", "Spawn Experience Orb",
        "Entity Velocity", "Destroy Entities", "Entity", "Entity Relative Move", "Entity Look",
        "Entity Look And Relative Move", "Entity Teleport", "Entity Head Look", "Entity Status", "Attach Entity",
        "Entity Metadata", "Entity Effect", "Remove Entity Effect", "Set Experience", "Entity Properties",
        "Chunk Data", "Multi Block Change", "Block Change", "Block Action", "Block Break Animation",
        "Map Chunk Bulk", "Explosion", "Effect", "Sound Effect", "Particle", "Change Game State",
        "Spawn Global Entity", "Open Window", "Close Window", "Set Slot", "Window Items", "Window Property",
        "Confirm Transaction", "Update Sign", "Map", "Update Block Entity", "Open Sign Editor", "Statistics",
        "Player List Item", "Player Abilities", "Tab-Complete", "Scoreboard Objective", "Update Score",
        "Display Scoreboard", "Teams", "Plugin Message", "Disconnect", "Server Difficulty", "Combat Event",
        "Camera", "World Border", "Title", "Set Compression", "Player List Header And Footer",
        "Resource Pack Send", "Update Entity NBT",
    };

    /** Readable name for reports, e.g. {@code 0x21 Chunk Data}. */
    public static String name(int id) {
        return String.format("0x%02X %s", id, id >= 0 && id < NAMES.length ? NAMES[id] : "?");
    }
}

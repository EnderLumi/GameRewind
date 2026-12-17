package dev.gamerewind.mc;

import dev.gamerewind.capture.SpscByteRing;
import dev.gamerewind.format.RecordType;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.entity.living.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.network.NetworkProtocol;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.PacketFlow;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.s2c.play.AddPlayerS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityAnimationS2CPacket;
import net.minecraft.entity.data.SyncedData;
import net.minecraft.network.packet.s2c.play.EntityDataS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityEquipmentS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityHeadAnglesS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityTeleportS2CPacket;
import net.minecraft.network.packet.s2c.play.InventoryMenuContentS2CPacket;
import net.minecraft.network.packet.s2c.play.SelectSlotS2CPacket;

/**
 * Records the own player, which the server never sends to its own client (spec 4.3). Runs on the client
 * thread at the end of every tick and writes ordinary Minecraft packets into the main ring, so playback
 * can treat yourself like any other player:
 * <ul>
 *   <li>spawn ({@code AddPlayer}) after joining, respawning or changing worlds,</li>
 *   <li>position/rotation ({@code EntityTeleport}) and head rotation when they change,</li>
 *   <li>held item and armor ({@code EntityEquipment}), arm swings ({@code EntityAnimation}),
 *       sneaking/sprinting/using items ({@code EntityData}),</li>
 *   <li>own HUD state that only the client knows: selected hotbar slot ({@code SelectSlot}) and the full
 *       inventory ({@code InventoryMenuContent}, window 0) whenever it changes.</li>
 * </ul>
 * Plus a precise {@link SelfCamera} record every tick. Typical cost: a few microseconds per tick.
 */
public final class SelfRecorder {
    private final SelfCamera camera = new SelfCamera();
    private final ByteBuf buf = Unpooled.buffer(4096);
    private final PacketByteBuf writer = new PacketByteBuf(buf);

    private PlayerEntity spawnedFor;
    private Object spawnedWorld;
    private int lastPosX = Integer.MIN_VALUE, lastPosY, lastPosZ;
    private byte lastYaw, lastPitch, lastHead;
    private boolean lastOnGround;
    private final ItemStack[] lastEquipment = new ItemStack[5];
    private int lastFlags = -1;
    private int lastSlot = -1;
    private final ItemStack[] lastInventory = new ItemStack[40];
    /** After a (re)spawn: send equipment and inventory once even if empty. */
    private boolean forceSend;
    private long dropped;

    /** Number of synthesized records that did not fit into the ring. */
    public long dropped() {
        return dropped;
    }

    public void tick(SpscByteRing ring, PlayerEntity player) {
        if (player != spawnedFor || player.world != spawnedWorld) {
            spawnedFor = player;
            spawnedWorld = player.world;
            resetChangeTracking();
            emit(ring, new AddPlayerS2CPacket(player));
        }
        int id = player.getNetworkId();

        int px = floor32(player.x), py = floor32(player.y), pz = floor32(player.z);
        byte yaw = angle(player.yaw), pitch = angle(player.pitch), head = angle(player.getHeadYaw());
        if (px != lastPosX || py != lastPosY || pz != lastPosZ || yaw != lastYaw || pitch != lastPitch
            || player.onGround != lastOnGround) {
            emit(ring, new EntityTeleportS2CPacket(player));
            lastPosX = px;
            lastPosY = py;
            lastPosZ = pz;
            lastYaw = yaw;
            lastPitch = pitch;
            lastOnGround = player.onGround;
        }
        if (head != lastHead) {
            emit(ring, new EntityHeadAnglesS2CPacket(player, head));
            lastHead = head;
        }

        PlayerInventory inv = player.inventory;
        equipment(ring, id, 0, inv.getSelectedItem());
        for (int slot = 1; slot <= 4; slot++) equipment(ring, id, slot, inv.armor[slot - 1]);

        if (player.armSwinging && player.armSwingingTicks == 0) {
            emit(ring, new EntityAnimationS2CPacket(player, 0));
        }

        int flags = (player.isSneaking() ? 1 : 0) | (player.isSprinting() ? 2 : 0)
            | (player.getItemUseTimer() > 0 ? 4 : 0) | (player.isInvisible() ? 8 : 0);
        if (flags != lastFlags) {
            emitData(ring, id, player, (flags & 4) != 0);
            lastFlags = flags;
        }

        if (inv.selectedSlot != lastSlot) {
            emit(ring, new SelectSlotS2CPacket(inv.selectedSlot));
            lastSlot = inv.selectedSlot;
        }
        if (inventoryChanged(inv)) {
            emit(ring, new InventoryMenuContentS2CPacket(0, player.playerMenu.getItems()));
        }

        if (!camera.write(ring, player)) dropped++;
        forceSend = false;
    }

    private void equipment(SpscByteRing ring, int id, int slot, ItemStack stack) {
        if (!forceSend && ItemStack.matches(stack, lastEquipment[slot])) return;
        lastEquipment[slot] = stack == null ? null : stack.copy();
        emit(ring, new EntityEquipmentS2CPacket(id, slot, stack));
    }

    private boolean inventoryChanged(PlayerInventory inv) {
        boolean changed = forceSend;
        for (int i = 0; i < 40; i++) {
            ItemStack now = i < 36 ? inv.items[i] : inv.armor[i - 36];
            if (!ItemStack.matches(now, lastInventory[i])) {
                lastInventory[i] = now == null ? null : now.copy();
                changed = true;
            }
        }
        return changed;
    }

    private void resetChangeTracking() {
        lastPosX = Integer.MIN_VALUE;
        lastHead = (byte) 0x7F;
        lastFlags = -1;
        lastSlot = -1;
        java.util.Arrays.fill(lastEquipment, null);
        java.util.Arrays.fill(lastInventory, null);
        forceSend = true;
    }

    private void emit(SpscByteRing ring, Packet<?> packet) {
        emit(ring, packet, RecordType.MC_PACKET);
    }

    private int entityDataId = -1;

    /**
     * Your player's entity data with the "using an item" bit (0x10 of the flags byte) as your game knows it. The
     * server sets that bit in the data of the others only; your own game never has it in its own data (Minecraft
     * sets it on the server side only). So up to 0.8.0 your own bow, eating, drinking and sword blocking were not in
     * the recordings – measured in all 25 recordings of the client: the bit came 0 times for himself, 183 times for
     * others. The entries are copies: the live data of your player is never changed.
     */
    private void emitData(SpscByteRing ring, int id, PlayerEntity player, boolean using) {
        try {
            if (entityDataId < 0) {
                Integer pid = NetworkProtocol.PLAY.getPacketId(PacketFlow.CLIENTBOUND, new EntityDataS2CPacket());
                if (pid == null) return;
                entityDataId = pid;
            }
            java.util.List<SyncedData.Entry> copy = new java.util.ArrayList<>();
            for (SyncedData.Entry e : player.getSyncedData().getAll()) {
                Object value = e.getValue();
                if (e.getId() == 0 && value instanceof Byte b) value = (byte) (using ? b | 0x10 : b & ~0x10);
                copy.add(new SyncedData.Entry(e.getType(), e.getId(), value));
            }
            buf.clear();
            writer.writeVarInt(entityDataId);
            writer.writeVarInt(id);
            SyncedData.write(copy, writer);
            if (!ring.tryWrite(RecordType.MC_PACKET, (byte) 0, System.nanoTime(), buf.array(),
                buf.arrayOffset() + buf.readerIndex(), buf.readableBytes())) {
                dropped++;
            }
        } catch (Exception e) {
            dropped++;
        }
    }

    /** Something the own game made only for itself (sounds, block breaking, cracks), see {@link OwnEffects}. */
    public void emitOwn(SpscByteRing ring, Packet<?> packet) {
        emit(ring, packet, RecordType.OWN_EFFECT);
    }

    private void emit(SpscByteRing ring, Packet<?> packet, byte type) {
        try {
            Integer packetId = NetworkProtocol.PLAY.getPacketId(PacketFlow.CLIENTBOUND, packet);
            if (packetId == null) return;
            buf.clear();
            writer.writeVarInt(packetId);
            packet.write(writer);
            if (!ring.tryWrite(type, (byte) 0, System.nanoTime(), buf.array(),
                buf.arrayOffset() + buf.readerIndex(), buf.readableBytes())) {
                dropped++;
            }
        } catch (Exception e) {
            dropped++;
        }
    }

    private static int floor32(double v) {
        return (int) Math.floor(v * 32.0);
    }

    private static byte angle(float degrees) {
        return (byte) (int) (degrees * 256.0F / 360.0F);
    }
}

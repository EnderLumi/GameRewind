package dev.gamerewind.replay;

import net.minecraft.item.ArmorItem;
import net.minecraft.item.ItemStack;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.s2c.play.InventoryMenuContentS2CPacket;
import net.minecraft.network.packet.s2c.play.InventoryMenuSlotContentS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerHealthS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerXpS2CPacket;
import net.minecraft.network.packet.s2c.play.SelectSlotS2CPacket;

/**
 * Your own HUD state at the current moment of the replay (spec 8.3/8.4): health, hunger, XP, selected hotbar
 * slot and the full inventory. Fed with the recorded packets that the replay must not give to the camera
 * (Update Health, Set Experience, Held Item Change, Set Slot / Window Items of window 0 – from the server and
 * from GameRewind's own recording of what only the client knew). Client thread only.
 *
 * <p>Inventory slots use the numbering of the player's inventory window (window 0): 0 crafting result,
 * 1–4 crafting grid, 5–8 armor (head → feet), 9–35 main inventory, 36–44 hotbar.
 */
public final class RecordedSelfState {
    public static final int SLOTS = 45;
    public static final int ARMOR_FIRST = 5;
    public static final int MAIN_FIRST = 9;
    public static final int HOTBAR_FIRST = 36;

    /** Packet ids (protocol 47) that belong here instead of the camera. */
    public static final int UPDATE_HEALTH = 0x06;
    public static final int HELD_ITEM = 0x09;
    public static final int SET_EXPERIENCE = 0x1F;
    public static final int SET_SLOT = 0x2F;
    public static final int WINDOW_ITEMS = 0x30;

    public static boolean handles(int packetId) {
        return packetId == UPDATE_HEALTH || packetId == HELD_ITEM || packetId == SET_EXPERIENCE
            || packetId == SET_SLOT || packetId == WINDOW_ITEMS;
    }

    private final ItemStack[] slots = new ItemStack[SLOTS];
    private float health = 20f;
    private int food = 20;
    private float saturation = 5f;
    private boolean hasHealth;
    private float xpProgress;
    private int xpLevel;
    private boolean hasXp;
    private int selectedSlot;
    private boolean hasInventory;

    public void clear() {
        java.util.Arrays.fill(slots, null);
        health = 20f;
        food = 20;
        saturation = 5f;
        hasHealth = false;
        xpProgress = 0;
        xpLevel = 0;
        hasXp = false;
        selectedSlot = 0;
        hasInventory = false;
    }

    /** Takes over a decoded own-state packet (see {@link #handles}). */
    public void accept(Packet<?> packet) {
        if (packet instanceof PlayerHealthS2CPacket p) {
            health = p.getHealth();
            food = p.getHunger();
            saturation = p.getSaturation();
            hasHealth = true;
        } else if (packet instanceof PlayerXpS2CPacket p) {
            xpProgress = p.getLevelProgress();
            xpLevel = p.getLevel();
            hasXp = true;
        } else if (packet instanceof SelectSlotS2CPacket p) {
            int s = p.getSlot();
            if (s >= 0 && s < 9) selectedSlot = s;
        } else if (packet instanceof InventoryMenuContentS2CPacket p) {
            if (p.getMenuId() != 0) return;
            ItemStack[] items = p.getItems();
            for (int i = 0; i < SLOTS; i++) slots[i] = i < items.length ? copy(items[i]) : null;
            hasInventory = true;
        } else if (packet instanceof InventoryMenuSlotContentS2CPacket p) {
            int slot = p.getSlotId();
            if (p.getMenuId() == 0 && slot >= 0 && slot < SLOTS) {
                slots[slot] = copy(p.getItem());
                hasInventory = true;
            }
        }
    }

    private static ItemStack copy(ItemStack s) {
        return s == null ? null : s.copy();
    }

    public ItemStack slot(int windowSlot) {
        return windowSlot >= 0 && windowSlot < SLOTS ? slots[windowSlot] : null;
    }

    /** Hotbar slot 0–8. */
    public ItemStack hotbar(int i) {
        return slots[HOTBAR_FIRST + i];
    }

    /** Armor 0 = helmet … 3 = boots. */
    public ItemStack armor(int i) {
        return slots[ARMOR_FIRST + i];
    }

    public ItemStack heldItem() {
        return hotbar(selectedSlot);
    }

    /** Armor points like the vanilla armor bar (sum of the armor items' protection). */
    public int armorPoints() {
        int sum = 0;
        for (int i = 0; i < 4; i++) {
            ItemStack s = armor(i);
            if (s != null && s.getItem() instanceof ArmorItem a) sum += a.protection;
        }
        return sum;
    }

    public float health() {
        return health;
    }

    public int food() {
        return food;
    }

    public float saturation() {
        return saturation;
    }

    public boolean hasHealth() {
        return hasHealth;
    }

    public float xpProgress() {
        return xpProgress;
    }

    public int xpLevel() {
        return xpLevel;
    }

    public boolean hasXp() {
        return hasXp;
    }

    public int selectedSlot() {
        return selectedSlot;
    }

    public boolean hasInventory() {
        return hasInventory;
    }
}

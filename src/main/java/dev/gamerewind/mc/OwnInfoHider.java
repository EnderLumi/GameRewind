package dev.gamerewind.mc;

import dev.gamerewind.Replays;
import dev.gamerewind.mixin.ChatGuiAccessor;
import dev.gamerewind.mixin.GameGuiAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ChatMessage;
import net.minecraft.scoreboard.Scoreboard;
import net.minecraft.scoreboard.ScoreboardObjective;

import java.util.ArrayList;
import java.util.List;

/**
 * In another player's view, what only the recording player saw is hidden (client, 0.5.4: "Informationen die nur
 * mich betreffen in der View vom Gegner ausblenden"): chat, title/subtitle, action bar text and the sidebar
 * scoreboard (on Minemen it shows your opponent, your ping …). What the other player saw instead was never sent
 * to the recording player.
 *
 * <p>Hidden by the data, not by the drawing, for one frame at a time: at the start of a frame the chat lines,
 * title/action bar timers and the sidebar display slots are put aside, at its end they come back. So also HUD mods
 * that draw these themselves (VanillaHUD, Chatting …) show nothing, and nothing is lost when the view changes.
 * Below-name scores (hearts) and the tab list stay. An open chat (T) shows the chat. Client thread only.
 */
public final class OwnInfoHider {
    private OwnInfoHider() {}

    /** Scoreboard display slots: 0 tab list, 1 sidebar, 2 below the name, 3–18 sidebar per team colour. */
    private static final int SLOTS = 19;

    private static boolean active;
    private static int titleTime, overlayTime;
    private static boolean chatHidden;
    private static List<ChatMessage> chatList;
    private static final List<ChatMessage> chatLines = new ArrayList<>();
    private static Scoreboard board;
    private static final ScoreboardObjective[] sidebar = new ScoreboardObjective[SLOTS];

    /** Start of a frame (GameRenderer.render HEAD). */
    public static void begin() {
        if (active) end(); // the last frame did not finish
        if (!Replays.hidesOwnInfo()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui == null) return;
        active = true;
        GameGuiAccessor gui = (GameGuiAccessor) mc.gui;
        titleTime = gui.gamerewind$getTitleTime();
        gui.gamerewind$setTitleTime(0);
        overlayTime = gui.gamerewind$getOverlayMessageCooldown();
        gui.gamerewind$setOverlayMessageCooldown(0);
        var chat = mc.gui.getChat();
        chatHidden = chat != null && !chat.isChatFocused();
        if (chatHidden) {
            chatList = ((ChatGuiAccessor) chat).gamerewind$trimmedMessages();
            chatLines.addAll(chatList);
            chatList.clear();
        }
        board = mc.world == null ? null : mc.world.getScoreboard();
        if (board != null) {
            for (int slot = 1; slot < SLOTS; slot++) {
                if (slot == 2) continue;
                sidebar[slot] = board.getDisplayObjective(slot);
                if (sidebar[slot] != null) board.setDisplayObjective(slot, null);
            }
        }
    }

    /** End of a frame (GameRenderer.render RETURN). */
    public static void end() {
        if (!active) return;
        active = false;
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui != null) {
            GameGuiAccessor gui = (GameGuiAccessor) mc.gui;
            if (gui.gamerewind$getTitleTime() == 0) gui.gamerewind$setTitleTime(titleTime);
            if (gui.gamerewind$getOverlayMessageCooldown() == 0) gui.gamerewind$setOverlayMessageCooldown(overlayTime);
        }
        if (chatHidden && chatList != null) {
            chatList.addAll(chatLines); // newer lines (none expected during a frame) stay in front
        }
        chatHidden = false;
        chatList = null;
        chatLines.clear();
        if (board != null) {
            for (int slot = 1; slot < SLOTS; slot++) {
                if (sidebar[slot] != null && board.getDisplayObjective(slot) == null) {
                    board.setDisplayObjective(slot, sidebar[slot]);
                }
                sidebar[slot] = null;
            }
        }
        board = null;
    }
}

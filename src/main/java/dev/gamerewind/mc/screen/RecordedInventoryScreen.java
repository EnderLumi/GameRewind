package dev.gamerewind.mc.screen;

import dev.gamerewind.replay.RecordedSelfState;
import dev.gamerewind.replay.ReplayPlayer;
import dev.gamerewind.ui.Lang;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.game.inventory.SurvivalInventoryScreen;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.client.render.platform.Lighting;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.resource.Identifier;

/**
 * Your recorded inventory at the current moment of the replay (decision 2026-12-08: open with E at any time),
 * drawn like Minecraft's own inventory: armor, 27 slots, hotbar, crafting grid and your recorded player.
 * Read only – nothing can be moved. The replay keeps running behind it; E or Esc closes it.
 */
public final class RecordedInventoryScreen extends Screen {
    private static final Identifier BACKGROUND = new Identifier("textures/gui/container/inventory.png");
    private static final int W = 176;
    private static final int H = 166;

    private final ReplayPlayer replay;
    private int left;
    private int top;

    public RecordedInventoryScreen(ReplayPlayer replay) {
        this.replay = replay;
    }

    @Override
    public boolean shouldPauseGame() {
        return false;
    }

    @Override
    public void init() {
        left = (width - W) / 2;
        top = (height - H) / 2;
    }

    /** Position of a slot of the inventory window (window 0 numbering), or null. */
    private static int[] slotPos(int slot) {
        if (slot == 0) return new int[] {144, 36}; // positions of Minecraft 1.8.9's inventory window
        if (slot >= 1 && slot <= 4) return new int[] {88 + (slot - 1) % 2 * 18, 26 + (slot - 1) / 2 * 18};
        if (slot >= 5 && slot <= 8) return new int[] {8, 8 + (slot - 5) * 18};
        if (slot >= 9 && slot <= 35) return new int[] {8 + (slot - 9) % 9 * 18, 84 + (slot - 9) / 9 * 18};
        if (slot >= 36 && slot <= 44) return new int[] {8 + (slot - 36) * 18, 142};
        return null;
    }

    @Override
    public void render(int mx, int my, float delta) {
        renderBackground();
        GlStateManager.color4f(1f, 1f, 1f, 1f);
        minecraft.getTextureManager().bind(BACKGROUND);
        drawTexture(left, top, 0, 0, W, H);
        textRenderer.draw(Lang.INSTANCE.t("inventory.title"), left + 8, top - 12, 0xFFFFFF);

        PlayerEntity self = replay.recordedSelf();
        if (self != null) {
            SurvivalInventoryScreen.renderEntity(left + 51, top + 75, 30, left + 51 - mx, top + 75 - 50 - my, self);
        }

        RecordedSelfState state = replay.selfState();
        ItemStack hovered = null;
        GlStateManager.enableRescaleNormal();
        Lighting.turnOnGui();
        for (int slot = 0; slot < RecordedSelfState.SLOTS; slot++) {
            int[] p = slotPos(slot);
            if (p == null) continue;
            int x = left + p[0];
            int y = top + p[1];
            ItemStack s = state.slot(slot);
            if (s != null) {
                itemRenderer.renderGuiItem(s, x, y);
                itemRenderer.renderGuiItemDecoration(textRenderer, s, x, y);
            }
            if (mx >= x - 1 && mx < x + 17 && my >= y - 1 && my < y + 17) {
                GlStateManager.disableLighting();
                GlStateManager.disableDepthTest();
                fillGradient(x, y, x + 16, y + 16, 0x80FFFFFF, 0x80FFFFFF);
                GlStateManager.enableDepthTest();
                hovered = s;
            }
        }
        Lighting.turnOff();
        GlStateManager.disableRescaleNormal();
        if (!state.hasInventory()) {
            drawCenteredString(textRenderer, Lang.INSTANCE.t("inventory.unknown"), width / 2, top + H + 6, 0xFFAA00);
        }
        super.render(mx, my, delta);
        if (hovered != null) renderTooltip(hovered, mx, my);
    }

    @Override
    protected void keyPressed(char chr, int key) {
        if (key == 1 || key == minecraft.options.inventoryKey.getKeyCode()) {
            minecraft.openScreen(null); // back to the replay controls (they are always there)
        }
    }
}

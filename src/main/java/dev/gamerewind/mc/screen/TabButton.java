package dev.gamerewind.mc.screen;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.widget.ButtonWidget;

/**
 * A tab of the recordings overview (0.9.5). Minecraft draws a button that cannot be pressed – the open tab – with
 * grey text and the others white, which reads the wrong way round for tabs (client: "die Schriftfarbe von dem
 * ausgewählten Tab grau und die nicht ausgewählten weiß. Ich will es genau andersherum"). This is Minecraft's own
 * button code, not the resource pack's: the background stays the pack's, the text is white on the open tab and
 * grey on the others (yellow under the mouse).
 */
final class TabButton extends ButtonWidget {
    TabButton(int id, int x, int y, int width, int height) {
        super(id, x, y, width, height, "");
    }

    /** The open tab: drawn pressed (Minecraft's look of a button that cannot be pressed), white text. */
    void setOpen(boolean open) {
        active = !open;
    }

    @Override
    public void render(Minecraft mc, int mouseX, int mouseY) {
        if (!visible) return;
        String text = message;
        message = ""; // Minecraft (and mods that restyle buttons) draw the background only
        try {
            super.render(mc, mouseX, mouseY);
        } finally {
            message = text;
        }
        int color = !active ? 0xFFFFFF : hovered ? 0xFFFFA0 : 0xA0A0A0;
        drawCenteredString(mc.textRenderer, text, x + width / 2, y + (height - 8) / 2, color);
    }
}

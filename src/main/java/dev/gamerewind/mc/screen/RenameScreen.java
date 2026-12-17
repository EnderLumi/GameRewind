package dev.gamerewind.mc.screen;

import dev.gamerewind.library.LibraryFiles;
import dev.gamerewind.ui.Lang;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;

import java.util.function.Consumer;

/** Minecraft-style rename dialog (like "Rename World"): a text field, Rename and Cancel. */
public final class RenameScreen extends Screen {
    private static final int ID_OK = 0;
    private static final int ID_CANCEL = 1;

    private final Screen parent;
    private final String initial;
    private final Consumer<String> onRename;
    private TextFieldWidget field;
    private ButtonWidget ok;

    public RenameScreen(Screen parent, String initial, Consumer<String> onRename) {
        this.parent = parent;
        this.initial = initial;
        this.onRename = onRename;
    }

    private static String t(String key, Object... args) {
        return Lang.INSTANCE.t(key, args);
    }

    @Override
    public void init() {
        String text = field == null ? initial : field.getText(); // keep the typed text on resize
        buttons.clear();
        buttons.add(ok = new ButtonWidget(ID_OK, width / 2 - 100, height / 4 + 96 + 12, t("library.rename.confirm")));
        buttons.add(new ButtonWidget(ID_CANCEL, width / 2 - 100, height / 4 + 120 + 12, t("library.cancel")));
        field = new TextFieldWidget(2, textRenderer, width / 2 - 100, 60, 200, 20);
        field.setMaxLength(LibraryFiles.MAX_NAME);
        field.setText(text);
        field.setFocused(true);
        updateOk();
    }

    private void updateOk() {
        ok.active = !LibraryFiles.sanitize(field.getText()).isEmpty();
    }

    @Override
    public void tick() {
        field.tick();
    }

    @Override
    protected void buttonClicked(ButtonWidget button) {
        if (!button.active) return;
        if (button.id == ID_OK) {
            String name = field.getText();
            minecraft.openScreen(parent);
            onRename.accept(name);
        } else if (button.id == ID_CANCEL) {
            minecraft.openScreen(parent);
        }
    }

    @Override
    protected void keyPressed(char chr, int key) {
        if (key == 1) {
            minecraft.openScreen(parent);
            return;
        }
        field.keyPressed(chr, key);
        updateOk();
        if ((key == 28 || key == 156) && ok.active) buttonClicked(ok);
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int button) {
        super.mouseClicked(mouseX, mouseY, button);
        field.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public void render(int mouseX, int mouseY, float delta) {
        renderBackground();
        drawCenteredString(textRenderer, t("library.rename.title"), width / 2, 20, 0xFFFFFF);
        drawString(textRenderer, t("library.rename.label"), width / 2 - 100, 47, 0xA0A0A0);
        field.render();
        super.render(mouseX, mouseY, delta);
    }
}

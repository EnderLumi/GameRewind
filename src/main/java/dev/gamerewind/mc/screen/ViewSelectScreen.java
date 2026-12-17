package dev.gamerewind.mc.screen;

import dev.gamerewind.Replays;
import dev.gamerewind.replay.CameraViews;
import dev.gamerewind.replay.ReplayPlayer;
import dev.gamerewind.ui.Lang;
import net.minecraft.client.entity.living.player.ClientPlayerEntity;
import net.minecraft.client.gui.GuiElement;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.ListWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.client.network.PlayerInfo;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.resource.Identifier;
import net.minecraft.scoreboard.team.Team;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * View selection (spec 9.4, key V or the "View" button): Freecam, My view, then every player – first the ones
 * that are loaded right now (closest first), then the other players of the tab list, greyed out because they
 * are not in view distance at this moment. Head from the skin, name in team colour. Search field from 17
 * players on. Minecraft style like the recordings overview.
 */
public final class ViewSelectScreen extends Screen {
    private static final int ID_SELECT = 1;
    private static final int ID_BACK = 2;
    private static final int ROW_WIDTH = 220;
    private static final Pattern PLAYER_NAME = Pattern.compile("[A-Za-z0-9_]{1,16}");

    /** One line of the list. */
    private record Entry(CameraViews.Kind kind, UUID uuid, String name, String display, Identifier skin,
                         boolean loaded) {}

    private final ReplayPlayer replay;
    private final List<Entry> all = new ArrayList<>();
    private final List<Entry> shown = new ArrayList<>();
    private int selected = -1;
    private EntryList list;
    private TextFieldWidget search;
    private ButtonWidget select;

    /** Where "Select"/"Back" lead: the replay (null) or the export dialog that opened this list. */
    private final Screen returnTo;

    public ViewSelectScreen(ReplayPlayer replay) {
        this(replay, null);
    }

    public ViewSelectScreen(ReplayPlayer replay, Screen returnTo) {
        this.replay = replay;
        this.returnTo = returnTo;
    }

    private static String t(String key, Object... args) {
        return Lang.INSTANCE.t(key, args);
    }

    @Override
    public boolean shouldPauseGame() {
        return false;
    }

    @Override
    public void init() {
        collect();
        boolean withSearch = all.size() - 2 > 16;
        int listTop = withSearch ? 56 : 32;
        list = new EntryList(listTop);
        buttons.clear();
        int cx = width / 2;
        buttons.add(select = new ButtonWidget(ID_SELECT, cx - 154, height - 28, 150, 20, t("views.select")));
        buttons.add(new ButtonWidget(ID_BACK, cx + 4, height - 28, 150, 20, t("views.back")));
        search = null;
        if (withSearch) {
            search = new TextFieldWidget(3, textRenderer, cx - 100, 30, 200, 18);
            search.setMaxLength(16);
            search.setFocused(true);
        }
        filter();
    }

    /** Freecam, My view, loaded players (closest first), then the rest of the tab list. */
    private void collect() {
        all.clear();
        all.add(new Entry(CameraViews.Kind.FREECAM, null, t("viewer.view.freecam"), t("viewer.view.freecam"), null, true));
        PlayerEntity self = replay.recordedSelf();
        Identifier selfSkin = self instanceof ClientPlayerEntity c ? c.getSkinTextureLocation() : null;
        all.add(new Entry(CameraViews.Kind.SELF, null, t("viewer.view.self"), t("viewer.view.self"), selfSkin, true));
        Set<UUID> seen = new HashSet<>();
        if (self != null) seen.add(self.getUuid());
        List<PlayerEntity> loaded = new ArrayList<>();
        if (minecraft.world != null) {
            for (PlayerEntity p : minecraft.world.players) {
                if (p == minecraft.player || p.removed || p.getNetworkId() == replay.recordedSelfId()) continue;
                if (seen.add(p.getUuid())) loaded.add(p);
            }
        }
        var camera = minecraft.player;
        if (camera != null) loaded.sort(Comparator.comparingDouble(p -> p.distanceTo(camera)));
        for (PlayerEntity p : loaded) {
            Identifier skin = p instanceof ClientPlayerEntity c ? c.getSkinTextureLocation() : null;
            all.add(new Entry(CameraViews.Kind.PLAYER, p.getUuid(), p.getName(), display(p.getName()), skin, true));
        }
        List<Entry> rest = new ArrayList<>();
        for (PlayerInfo info : replay.tabList()) {
            var profile = info.getProfile();
            if (profile == null || profile.getId() == null || profile.getName() == null) continue;
            UUID id = profile.getId();
            String name = profile.getName();
            // real players only: NPCs and tab-list decorations use other UUID versions or no proper name
            if (id.version() != 4 || !PLAYER_NAME.matcher(name).matches() || !seen.add(id)) continue;
            rest.add(new Entry(CameraViews.Kind.PLAYER, id, name, display(name), info.getSkinTexture(), false));
        }
        rest.sort(Comparator.comparing(e -> e.name().toLowerCase(Locale.ROOT)));
        all.addAll(rest);
    }

    /** Name with the team colour/prefix the server gave it (like in the tab list). */
    private String display(String name) {
        if (minecraft.world == null) return name;
        Team team = minecraft.world.getScoreboard().getTeamOfMember(name);
        return team == null ? name : Team.getMemberDisplayName(team, name);
    }

    private void filter() {
        shown.clear();
        String q = search == null ? "" : search.getText().trim().toLowerCase(Locale.ROOT);
        for (Entry e : all) {
            if (q.isEmpty() || e.kind() != CameraViews.Kind.PLAYER || e.name().toLowerCase(Locale.ROOT).contains(q)) {
                shown.add(e);
            }
        }
        selected = -1;
        for (int i = 0; i < shown.size(); i++) if (isCurrent(shown.get(i))) selected = i;
        updateButtons();
    }

    private boolean isCurrent(Entry e) {
        CameraViews v = replay.views();
        if (e.kind() != v.kind()) return false;
        return e.kind() != CameraViews.Kind.PLAYER || e.uuid().equals(v.target());
    }

    private void updateButtons() {
        select.active = selected >= 0 && selected < shown.size() && shown.get(selected).loaded();
    }

    private void choose(Entry e) {
        if (!e.loaded()) return;
        CameraViews v = replay.views();
        switch (e.kind()) {
            case FREECAM -> v.freecam("view list");
            case SELF -> v.self("view list");
            case PLAYER -> Replays.INSTANCE.viewPlayer(e.uuid(), e.name(), "view list");
        }
        minecraft.openScreen(returnTo); // back to the replay controls (they are always there) or the export dialog
    }

    @Override
    protected void buttonClicked(ButtonWidget button) {
        if (button.id == ID_SELECT && selected >= 0 && selected < shown.size()) choose(shown.get(selected));
        else if (button.id == ID_BACK) minecraft.openScreen(returnTo);
    }

    @Override
    protected void keyPressed(char chr, int key) {
        if (key == 1) {
            minecraft.openScreen(returnTo);
            return;
        }
        if (key == 28 || key == 156) { // Enter
            if (select.active) choose(shown.get(selected));
            return;
        }
        if (search != null && search.keyPressed(chr, key)) filter();
    }

    @Override
    protected void mouseClicked(int mx, int my, int button) {
        super.mouseClicked(mx, my, button);
        if (search != null) search.mouseClicked(mx, my, button);
    }

    @Override
    public void tick() {
        if (search != null) search.tick();
        if (Replays.INSTANCE.current() != replay) minecraft.openScreen(null);
    }

    @Override
    public void handleMouse() {
        super.handleMouse();
        list.handleMouse();
    }

    @Override
    public void render(int mx, int my, float delta) {
        list.render(mx, my, delta);
        drawCenteredString(textRenderer, t("views.title"), width / 2, 12, 0xFFFFFF);
        if (search != null) search.render();
        super.render(mx, my, delta);
    }

    private final class EntryList extends ListWidget {
        EntryList(int top) {
            super(ViewSelectScreen.this.minecraft, ViewSelectScreen.this.width, ViewSelectScreen.this.height, top,
                ViewSelectScreen.this.height - 36, 24);
        }

        @Override
        protected int size() {
            return shown.size();
        }

        @Override
        protected void entryClicked(int index, boolean doubleClick, int mouseX, int mouseY) {
            if (index < 0 || index >= shown.size()) return;
            selected = index;
            updateButtons();
            if (doubleClick) choose(shown.get(index));
        }

        @Override
        protected boolean isEntrySelected(int index) {
            return index == selected;
        }

        @Override
        protected void renderBackground() {
            ViewSelectScreen.this.renderBackground();
        }

        @Override
        protected void renderEntry(int index, int x, int y, int rowHeight, int mouseX, int mouseY) {
            if (index >= shown.size()) return;
            Entry e = shown.get(index);
            var tr = ViewSelectScreen.this.textRenderer;
            int textX = x + 24;
            if (e.skin() != null) {
                minecraft.getTextureManager().bind(e.skin());
                GlStateManager.color4f(1f, 1f, 1f, e.loaded() ? 1f : 0.45f);
                GlStateManager.enableBlend();
                GuiElement.drawTexture(x + 2, y + 2, 8f, 8f, 8, 8, 16, 16, 64f, 64f);  // face
                GuiElement.drawTexture(x + 2, y + 2, 40f, 8f, 8, 8, 16, 16, 64f, 64f); // hat layer
                GlStateManager.color4f(1f, 1f, 1f, 1f);
            }
            String label = e.loaded() ? e.display() : "\u00A77" + e.name();
            drawString(tr, tr.trim(label, ROW_WIDTH - 30), textX, y + 2, 0xFFFFFF);
            String sub;
            if (isCurrent(e)) sub = t("views.current");
            else if (!e.loaded()) sub = t("views.notLoaded");
            else if (e.kind() == CameraViews.Kind.PLAYER) sub = t("views.player");
            else sub = t(e.kind() == CameraViews.Kind.FREECAM ? "views.freecam.desc" : "views.self.desc");
            drawString(tr, tr.trim(sub, ROW_WIDTH - 30), textX, y + 12, e.loaded() ? 0x808080 : 0x555555);
        }

        @Override
        public int getRowWidth() {
            return ROW_WIDTH;
        }

        @Override
        protected int getScrollbarPosition() {
            return this.width / 2 + ROW_WIDTH / 2 + 6;
        }
    }
}

package dev.gamerewind.mc.screen;

import dev.gamerewind.replay.CameraViews;
import dev.gamerewind.replay.HealthScore;
import dev.gamerewind.replay.RecordedSelfState;
import dev.gamerewind.replay.ReplayPlayer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiElement;
import net.minecraft.client.render.TextRenderer;
import net.minecraft.client.render.entity.ItemRenderer;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.client.render.platform.Lighting;
import net.minecraft.entity.living.effect.StatusEffect;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.resource.Identifier;
import net.minecraft.scoreboard.Scoreboard;
import net.minecraft.scoreboard.ScoreboardObjective;
import net.minecraft.scoreboard.ScoreboardScore;
import net.minecraft.scoreboard.criterion.ScoreboardCriterion;

import java.util.Random;

/**
 * The game HUD of the viewed player, drawn exactly like Minecraft 1.8.9 draws its own (same textures, same
 * positions, same little animations): hotbar with items, hearts, armor, hunger, XP bar and the item name
 * after switching slots (spec 8.4, decisions of 2026-12-08).
 * <ul>
 *   <li>My view: everything from the recording ({@link RecordedSelfState}; effects, absorption and max health
 *       from your recorded entity).</li>
 *   <li>Another player: the item in their hand in hotbar slot 1, hearts if the server shows their health as a
 *       score under the name or in the tab list ({@link HealthScore}), otherwise if it sent their health in the
 *       entity data; armor from their armor; hunger and XP are never sent for others, so they are not shown.</li>
 * </ul>
 * No crosshair: Minecraft (or a crosshair mod) draws its own. Drawn by ViewerOverlay; with the setting
 * "Hotbar moves up" the HUD moves up by {@code lift} pixels while the controls are visible.
 */
public final class PlayerViewHud extends GuiElement {
    private static final Identifier WIDGETS = new Identifier("textures/gui/widgets.png");

    private final Random random = new Random();
    // heart blinking after damage/healing (like vanilla)
    private int shownHealth = -1;
    private int highlightHealth;
    private long blinkUntilTick;
    private long healthChangedMs;
    // item name after switching the hotbar slot
    private int lastSlot = -1;
    private ItemStack lastHeld;
    private int nameTicksLeft;
    private long lastTick = -1;
    private Object lastTarget;

    public void render(Minecraft mc, ReplayPlayer replay, int width, int height, int lift) {
        CameraViews views = replay.views();
        if (views.kind() == CameraViews.Kind.FREECAM || views.targetMissing()) {
            lastTarget = null;
            return;
        }
        boolean self = views.kind() == CameraViews.Kind.SELF;
        PlayerEntity entity = self ? replay.recordedSelf() : views.viewedPlayer();
        Object target = self ? "self" : views.target();
        if (target != lastTarget) { // another person: no blinking / item name from the previous one
            lastTarget = target;
            shownHealth = -1;
            lastSlot = -1;
            lastHeld = null;
            nameTicksLeft = 0;
        }
        RecordedSelfState state = replay.selfState();
        int ticks = mc.gui.getTicks();
        if (ticks != lastTick) {
            if (lastTick >= 0 && nameTicksLeft > 0) nameTicksLeft -= (int) Math.max(1, ticks - lastTick);
            lastTick = ticks;
        }

        int slot = self ? state.selectedSlot() : 0;
        ItemStack held = self ? state.heldItem() : entity == null ? null : entity.getItemInHand();
        if (slot != lastSlot || !ItemStack.matches(held, lastHeld)) {
            if (lastSlot >= 0 && held != null) nameTicksLeft = 40;
            else if (held == null) nameTicksLeft = 0;
            lastSlot = slot;
            lastHeld = held == null ? null : held.copy();
        }

        int bottom = height - lift;
        int left = width / 2 - 91;
        int right = width / 2 + 91;
        GlStateManager.color4f(1f, 1f, 1f, 1f);
        GlStateManager.enableBlend();
        GlStateManager.blendFuncSeparate(770, 771, 1, 0);

        drawHotbar(mc, self, state, held, slot, width, bottom);

        // status bars
        mc.getTextureManager().bind(ICONS_LOCATION);
        GlStateManager.color4f(1f, 1f, 1f, 1f);
        GlStateManager.enableBlend();
        float scored = self || entity == null ? Float.NaN : scoreboardHealth(mc, entity.getName());
        boolean healthKnown = self ? state.hasHealth() || entity != null
            : entity != null && (!Float.isNaN(scored) || replay.isHealthKnown(entity.getNetworkId()));
        float health = self && state.hasHealth() ? state.health()
            : !Float.isNaN(scored) ? scored : entity == null ? 0 : entity.getHealth();
        float maxHealth = entity == null ? 20f : entity.getMaxHealth();
        float absorption = entity == null ? 0f : entity.getAbsorption();
        int armor = self && state.hasInventory() ? state.armorPoints() : entity == null ? 0 : entity.getArmorProtection();
        int top = bottom - 39;
        int healthRows = healthKnown ? ceil((maxHealth + absorption) / 2f / 10f) : 1;
        int rowHeight = Math.max(10 - (healthRows - 2), 3);
        int armorTop = top - (healthRows - 1) * rowHeight - 10;
        drawArmor(armor, left, armorTop);
        if (healthKnown) drawHearts(mc, entity, health, maxHealth, absorption, ticks, left, top, rowHeight);
        if (self) {
            drawFood(entity, state, ticks, right, top);
            drawXp(mc, state, width, bottom);
        }
        drawItemName(mc, held, width, bottom);
        GlStateManager.color4f(1f, 1f, 1f, 1f);
    }

    /** Health of another player shown as a score under the name (slot 2) or in the tab list (0), or NaN. */
    private static float scoreboardHealth(Minecraft mc, String name) {
        if (mc.world == null || name == null) return Float.NaN;
        Scoreboard board = mc.world.getScoreboard();
        for (int slot : new int[] {2, 0}) {
            ScoreboardObjective o = board.getDisplayObjective(slot);
            if (o == null || !HealthScore.isHealthObjective(o.getName(), o.getDisplayName(),
                o.getRenderType() == ScoreboardCriterion.RenderType.HEARTS)) continue;
            ScoreboardScore score = board.getScores(name).get(o); // reading only: creates nothing
            if (score != null) return score.get();
        }
        return Float.NaN;
    }

    private void drawHotbar(Minecraft mc, boolean self, RecordedSelfState state, ItemStack held, int slot, int width,
                            int bottom) {
        mc.getTextureManager().bind(WIDGETS);
        int cx = width / 2;
        drawTexture(cx - 91, bottom - 22, 0, 0, 182, 22);
        drawTexture(cx - 91 - 1 + slot * 20, bottom - 22 - 1, 0, 22, 24, 22);
        GlStateManager.enableRescaleNormal();
        GlStateManager.enableBlend();
        GlStateManager.blendFuncSeparate(770, 771, 1, 0);
        Lighting.turnOnGui();
        ItemRenderer items = mc.getItemRenderer();
        TextRenderer text = mc.textRenderer;
        for (int i = 0; i < 9; i++) {
            ItemStack s = self ? state.hotbar(i) : i == 0 ? held : null;
            if (s == null) continue;
            int x = cx - 90 + i * 20 + 2;
            int y = bottom - 16 - 3;
            items.renderGuiItem(s, x, y);
            items.renderGuiItemDecoration(text, s, x, y);
        }
        Lighting.turnOff();
        GlStateManager.disableRescaleNormal();
        GlStateManager.color4f(1f, 1f, 1f, 1f);
    }

    private void drawArmor(int armor, int left, int y) {
        if (armor <= 0) return;
        for (int i = 0; i < 10; i++) {
            int x = left + i * 8;
            if (i * 2 + 1 < armor) drawTexture(x, y, 34, 9, 9, 9);
            if (i * 2 + 1 == armor) drawTexture(x, y, 25, 9, 9, 9);
            if (i * 2 + 1 > armor) drawTexture(x, y, 16, 9, 9, 9);
        }
    }

    private void drawHearts(Minecraft mc, PlayerEntity entity, float healthF, float maxHealth, float absorption,
                            int ticks, int left, int top, int rowHeight) {
        int health = ceil(healthF);
        long now = System.currentTimeMillis();
        if (shownHealth < 0) {
            shownHealth = health;
            highlightHealth = health;
            healthChangedMs = now;
        } else if (health < shownHealth) {
            blinkUntilTick = ticks + 20;
            healthChangedMs = now;
        } else if (health > shownHealth) {
            blinkUntilTick = ticks + 10;
            healthChangedMs = now;
        }
        if (now - healthChangedMs > 1000) {
            highlightHealth = health;
            healthChangedMs = now;
        }
        shownHealth = health;
        boolean blink = blinkUntilTick > ticks && (blinkUntilTick - ticks) / 3 % 2 == 1;

        random.setSeed(ticks * 312871L);
        int regen = -1;
        if (entity != null && entity.hasStatusEffect(StatusEffect.REGENERATION)) regen = ticks % ceil(maxHealth + 5f);
        int u = 16;
        if (entity != null && entity.hasStatusEffect(StatusEffect.POISON)) u += 36;
        else if (entity != null && entity.hasStatusEffect(StatusEffect.WITHER)) u += 72;
        int v = mc.world != null && mc.world.getData().isHardcore() ? 5 : 0;
        float absorbLeft = absorption;
        for (int i = ceil((maxHealth + absorption) / 2f) - 1; i >= 0; i--) {
            int row = ceil((i + 1) / 10f) - 1;
            int x = left + i % 10 * 8;
            int y = top - row * rowHeight;
            if (health <= 4) y += random.nextInt(2);
            if (i == regen) y -= 2;
            drawTexture(x, y, 16 + (blink ? 9 : 0), 9 * v, 9, 9);
            if (blink) {
                if (i * 2 + 1 < highlightHealth) drawTexture(x, y, u + 54, 9 * v, 9, 9);
                if (i * 2 + 1 == highlightHealth) drawTexture(x, y, u + 63, 9 * v, 9, 9);
            }
            if (absorbLeft > 0f) {
                if (absorbLeft == absorption && absorption % 2f == 1f) drawTexture(x, y, u + 153, 9 * v, 9, 9);
                else drawTexture(x, y, u + 144, 9 * v, 9, 9);
                absorbLeft -= 2f;
            } else {
                if (i * 2 + 1 < health) drawTexture(x, y, u + 36, 9 * v, 9, 9);
                if (i * 2 + 1 == health) drawTexture(x, y, u + 45, 9 * v, 9, 9);
            }
        }
    }

    private void drawFood(PlayerEntity entity, RecordedSelfState state, int ticks, int right, int top) {
        int food = state.food();
        boolean hunger = entity != null && entity.hasStatusEffect(StatusEffect.HUNGER);
        for (int i = 0; i < 10; i++) {
            int y = top;
            int u = 16;
            int bg = 0;
            if (hunger) {
                u += 36;
                bg = 13;
            }
            if (state.saturation() <= 0f && ticks % (food * 3 + 1) == 0) y = top + (random.nextInt(3) - 1);
            int x = right - i * 8 - 9;
            drawTexture(x, y, 16 + bg * 9, 27, 9, 9);
            if (i * 2 + 1 < food) drawTexture(x, y, u + 36, 27, 9, 9);
            if (i * 2 + 1 == food) drawTexture(x, y, u + 45, 27, 9, 9);
        }
    }

    private void drawXp(Minecraft mc, RecordedSelfState state, int width, int bottom) {
        int left = width / 2 - 91;
        int top = bottom - 32 + 3;
        drawTexture(left, top, 0, 64, 182, 5);
        int filled = (int) (state.xpProgress() * 183f);
        if (filled > 0) drawTexture(left, top, 0, 69, Math.min(182, filled), 5);
        int level = state.xpLevel();
        if (level <= 0) return;
        TextRenderer text = mc.textRenderer;
        String s = Integer.toString(level);
        int x = (width - text.getWidth(s)) / 2;
        int y = bottom - 31 - 4;
        text.draw(s, x + 1, y, 0);
        text.draw(s, x - 1, y, 0);
        text.draw(s, x, y + 1, 0);
        text.draw(s, x, y - 1, 0);
        text.draw(s, x, y, 8453920);
        mc.getTextureManager().bind(ICONS_LOCATION);
    }

    private void drawItemName(Minecraft mc, ItemStack held, int width, int bottom) {
        if (nameTicksLeft <= 0 || held == null) return;
        String name = held.getHoverName();
        int alpha = Math.min(255, nameTicksLeft * 256 / 10);
        if (alpha <= 0) return;
        int y = bottom - 59;
        TextRenderer text = mc.textRenderer;
        int x = (width - text.getWidth(name)) / 2;
        GlStateManager.pushMatrix();
        GlStateManager.enableBlend();
        GlStateManager.blendFuncSeparate(770, 771, 1, 0);
        text.drawWithShadow(name, x, y, 0xFFFFFF | alpha << 24);
        GlStateManager.disableBlend();
        GlStateManager.popMatrix();
    }

    private static int ceil(float f) {
        int i = (int) f;
        return f > i ? i + 1 : i;
    }
}

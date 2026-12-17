package dev.gamerewind.replay;

/**
 * The swing of a player in slow motion, in the camera's ticks (0.9.6). Minecraft-independent, tested.
 * <p>
 * In slow motion the viewed player's swing moves only on the world's ticks, but the viewed body (F5) and the
 * first-person hand are drawn with Minecraft's partial tick, between the camera's ticks. So at every game tick the
 * swing is set to where the world's partial tick would show it at this game tick ({@code from}) and at the next one
 * ({@code to}): drawn with Minecraft's partial tick it then runs exactly like the world's swing.
 * <p>
 * 0.9.6 (client: "das Zittern in Zeitlupe … sowohl bei anderen Spielern als auch bei mir"): until 0.9.5 the
 * first-person hand took these values and drew them a second time with the world's partial tick (0.9.1's way, from
 * before the values were set per game tick in 0.9.3) – the swing went in jumps, three a world tick at 0.25×; and at
 * the end of every swing the values went back from 5/6 to 0 instead of on to 1 (Minecraft's swing counts 0, 1/6 …
 * 5/6, 0), so the hand made a whole swing within one game tick. Measured with {@code devtools/SwingSim}.
 */
final class SlowSwing {
    private SlowSwing() {
    }

    /**
     * Minecraft's {@code getAttackAnimationProgress}: between the swing at the last tick and the swing now, going on
     * past 1 when the swing starts anew ({@code now < last}). Kept below 1 (1 and 0 are drawn the same).
     */
    static float at(float last, float now, float partial) {
        float step = now - last;
        if (step < 0F) step += 1F;
        float swing = last + step * partial;
        return swing >= 1F ? swing - 1F : swing;
    }
}

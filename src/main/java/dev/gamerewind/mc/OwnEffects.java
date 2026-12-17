package dev.gamerewind.mc;

import dev.gamerewind.Replays;
import dev.gamerewind.Sessions;
import net.minecraft.client.Minecraft;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.s2c.play.BlockMiningProgressS2CPacket;
import net.minecraft.network.packet.s2c.play.SoundEventS2CPacket;
import net.minecraft.network.packet.s2c.play.WorldEventS2CPacket;
import net.minecraft.util.math.BlockPos;

/**
 * What your own game makes only for you and the server therefore never sends back (Minecraft 1.8.9): every
 * sound of your own player ({@code LocalClientPlayerEntity.playSound}: footsteps, being hit, falling, eating,
 * drinking, swimming, a breaking tool …), the hit sounds while you mine, your block breaking (sound and
 * particles, World Event 2001), your other world events (doors …) and your mining cracks. The server sends all of
 * this to the other players, so it belongs into the recording: written as {@code OWN_EFFECT} records (mixins
 * call in here). Only while recording a real connection, never in a replay. Client thread only.
 */
public final class OwnEffects {
    private OwnEffects() {}

    private static int mining;
    private static int breaking;

    /** Called by the mixins around {@code ClientPlayerInteractionManager.tickBlockMining}. */
    public static void miningTick(boolean begin) {
        mining = Math.max(0, mining + (begin ? 1 : -1));
    }

    /** Called by the mixins around {@code ClientPlayerInteractionManager.finishMiningBlock}. */
    public static void blockBreak(boolean begin) {
        breaking = Math.max(0, breaking + (begin ? 1 : -1));
    }

    /** End of every client tick: the markers can never stay set (e.g. after an exception in between). */
    public static void tickEnd() {
        mining = 0;
        breaking = 0;
    }

    public static boolean inMining() {
        return mining > 0;
    }

    public static boolean inBlockBreak() {
        return breaking > 0;
    }

    public static boolean recording() {
        return Sessions.INSTANCE.getCurrent() != null && !Replays.isActive();
    }

    public static void sound(String name, double x, double y, double z, float volume, float pitch) {
        if (name == null || name.isEmpty()) return;
        emit(new SoundEventS2CPacket(name, x, y, z, volume, pitch));
    }

    public static void worldEvent(int event, BlockPos pos, int data) {
        emit(new WorldEventS2CPacket(event, pos, data, false));
    }

    public static void miningProgress(int entityId, BlockPos pos, int progress) {
        emit(new BlockMiningProgressS2CPacket(entityId, pos, progress));
    }

    /** Is {@code id} your own player (the one being recorded)? */
    public static boolean isOwnId(int id) {
        var p = Minecraft.getInstance().player;
        return p != null && p.getNetworkId() == id;
    }

    private static void emit(Packet<?> packet) {
        try {
            Sessions.recordOwnEffect(packet);
        } catch (RuntimeException e) {
            // never disturb the game for a sound
        }
    }
}

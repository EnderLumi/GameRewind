package dev.gamerewind.mc;

import dev.gamerewind.core.Log;
import dev.gamerewind.export.AudioMix;
import dev.gamerewind.export.OggDecoder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.sound.Sound;
import net.minecraft.client.sound.SoundCategory;
import net.minecraft.client.sound.SoundPool;
import net.minecraft.client.sound.instance.SoundInstance;
import net.minecraft.client.sound.system.SoundManager;
import net.minecraft.resource.Identifier;

import java.util.ArrayList;
import java.util.List;

/**
 * The sounds of a video export (0.8.1), written down while the frames are drawn: each with the time of the tick it
 * was played in, and per frame where the ears were (the camera – in a player view the viewed player's eyes).
 * Minecraft's background music is left out (it is no part of the replay). Mixed by {@link AudioMix} afterwards, with
 * the sound files read through Minecraft's resource manager (resource packs included). Client thread, except
 * {@link #decoder}.
 *
 * <p>Where (0.9.0): at {@code SoundManager.play} – every sound of the game goes through it – and the sound is not
 * played (the export draws at its own pace). 0.8.1 listened inside Minecraft's sound engine instead; the client's
 * videos stayed silent ("0 sounds" in his log) because the mod SoundFix replaces that engine with its own. So the
 * engine's choices are made here the way vanilla makes them: a random file of the sound's pool, volume = sound ×
 * file (at most 1) × category slider × master slider, pitch = sound × file (0.5–2), fade distance 16 blocks × the
 * sound's volume if louder than 1; unknown sounds, a master volume of 0 and volume 0 are skipped like vanilla does.
 */
public final class SoundCapture {
    private SoundCapture() {}

    private static boolean silent;
    private static boolean capturing;
    private static long frameUs;
    private static final List<AudioMix.Played> played = new ArrayList<>();
    private static final List<AudioMix.Ears> ears = new ArrayList<>();
    private static int music;

    /** No sound is played while exporting (the export draws at its own pace); see {@link #offer}. */
    public static boolean silences() {
        return silent;
    }

    public static boolean capturing() {
        return capturing;
    }

    static void silence(boolean on) {
        silent = on;
    }

    /** From frame 0 on: everything played is written down. */
    static void start() {
        played.clear();
        ears.clear();
        music = 0;
        frameUs = 0;
        capturing = true;
    }

    /** The frame the next sounds belong to (they come in the ticks before it is drawn). */
    static void frame(long videoUs) {
        frameUs = videoUs;
    }

    /** The ears of the frame just drawn. */
    static void ears(Minecraft mc, long videoUs, float partialTick) {
        var p = mc.player;
        if (p == null) return;
        double x = p.lastX + (p.x - p.lastX) * partialTick;
        double y = p.lastY + (p.y - p.lastY) * partialTick + p.getEyeHeight();
        double z = p.lastZ + (p.z - p.lastZ) * partialTick;
        float yaw = p.lastYaw + (p.yaw - p.lastYaw) * partialTick;
        float pitch = p.lastPitch + (p.pitch - p.lastPitch) * partialTick;
        ears.add(new AudioMix.Ears(videoUs, x, y, z, yaw, pitch));
    }

    /**
     * {@code SoundManager.play} during an export (the sound is not played): written down if capturing.
     * {@code delayTicks}: {@code play(sound, delay)} – Minecraft starts it that many ticks later.
     */
    public static void offer(SoundManager manager, SoundInstance instance, int delayTicks) {
        if (!capturing || instance == null) return;
        Minecraft mc = Minecraft.getInstance();
        Identifier location = instance.getLocation();
        SoundPool pool = location == null ? null : manager.get(location);
        if (pool == null) return; // unknown sound: Minecraft does not play it either
        if (pool.getCategory() == SoundCategory.MUSIC) {
            music++;
            return;
        }
        Sound file = pool.get();
        if (file == null || file == SoundManager.MISSING_SOUND || file.getLocation() == null) return;
        float master = mc.options.getSoundCategoryVolume(SoundCategory.MASTER);
        if (master <= 0f) return; // Minecraft skips everything at master 0
        SoundCategory category = pool.getCategory();
        float slider = category != null && category != SoundCategory.MASTER ? mc.options.getSoundCategoryVolume(category) : 1f;
        float volume = (float) Math.max(0.0, Math.min(1.0, instance.getVolume() * file.getVolume())) * slider * master;
        if (volume <= 0f) return;
        float pitch = (float) Math.max(0.5, Math.min(2.0, instance.getPitch() * file.getPitch()));
        float range = instance.getAttenuationType() == SoundInstance.Attenuation.LINEAR
            ? 16f * Math.max(1f, instance.getVolume()) : 0f;
        played.add(new AudioMix.Played(frameUs + Math.max(0, delayTicks) * dev.gamerewind.export.FrameClock.TICK_US,
            file.getLocation().toString(), volume, pitch, instance.getX(), instance.getY(), instance.getZ(), range));
    }

    /** Stops writing down; returns what was written (the lists are handed over). */
    static Track stop() {
        capturing = false;
        silent = false;
        Track t = new Track(new ArrayList<>(played), new ArrayList<>(ears), music);
        played.clear();
        ears.clear();
        return t;
    }

    static void cancel() {
        capturing = false;
        silent = false;
        played.clear();
        ears.clear();
    }

    record Track(List<AudioMix.Played> played, List<AudioMix.Ears> ears, int musicLeftOut) {}

    /** Sound files through Minecraft's resource manager (resource packs count); any thread. */
    static AudioMix.Decoder decoder(Minecraft mc) {
        return name -> {
            Identifier id = new Identifier(name);
            return OggDecoder.decode(name, () -> mc.getResourceManager().getResource(id).asStream());
        };
    }

    static void logSummary(Track t, AudioMix.Result r) {
        Log.info(String.format("Video export: sound track with %d sounds (%d files missing, %d music tracks left out), peak %.2f",
            r.sounds(), r.missing(), t.musicLeftOut(), r.peak()));
    }
}

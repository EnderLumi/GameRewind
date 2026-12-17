package dev.gamerewind.replay;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class SoundPerspectiveTest {
    @Test
    void footstepsAndMiningHitsOnlyForTheirPlayerUnlessTheServerSendsThem() {
        assertTrue(SoundPerspective.isStepLike("step.stone"));
        assertTrue(SoundPerspective.isStepLike("game.player.swim"));
        assertFalse(SoundPerspective.isStepLike("game.player.hurt"));
        assertFalse(SoundPerspective.isStepLike("dig.stone"));
        // your own footstep: in your view and the free camera, not in the opponent's (Minemen sends none)
        assertTrue(SoundPerspective.ownSoundAudible("step.grass", true, false, false));
        assertTrue(SoundPerspective.ownSoundAudible("step.grass", false, true, false));
        assertFalse(SoundPerspective.ownSoundAudible("step.grass", false, false, false));
        assertTrue(SoundPerspective.ownSoundAudible("step.grass", false, false, true));
        // being hit, eating, falling: a server sends those to everybody around
        assertTrue(SoundPerspective.ownSoundAudible("game.player.hurt", false, false, false));
        assertTrue(SoundPerspective.ownSoundAudible("random.eat", false, false, false));
    }

    @Test
    void readsTheSoundNameOfASoundEffectPacket() {
        byte[] name = "game.player.hurt.fall.big".getBytes(StandardCharsets.UTF_8);
        byte[] p = new byte[2 + name.length + 17];
        p[0] = 0x29;
        p[1] = (byte) name.length;
        System.arraycopy(name, 0, p, 2, name.length);
        assertEquals("game.player.hurt.fall.big", SoundPerspective.soundName(p));
        assertNull(SoundPerspective.soundName(new byte[] {0x28, 3}));
        assertNull(SoundPerspective.soundName(new byte[] {0x29, 50, 1}));
    }
}

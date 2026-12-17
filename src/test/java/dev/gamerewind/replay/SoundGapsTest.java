package dev.gamerewind.replay;

import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SoundGapsTest {
    @Test
    void recordedSoundsAroundTheActionCount() {
        SoundGaps g = new SoundGaps();
        g.recorded(1_000_000, "dig.cloth", 10.5, 64.5, 3.5);
        // the place sound came 21 ms before the block appeared (measured median)
        assertTrue(g.heard(1_021_000, null, 10.5, 64.5, 3.5, 1.5, 250_000, 150_000, List.of()));
        // another place, 2 blocks away: not this sound
        assertFalse(g.heard(1_021_000, null, 12.5, 64.5, 3.5, 1.5, 250_000, 150_000, List.of()));
        // too long ago
        assertFalse(g.heard(1_400_000, null, 10.5, 64.5, 3.5, 1.5, 250_000, 150_000, List.of()));
        // wrong name
        assertFalse(g.heard(1_021_000, "random.bow", 10.5, 64.5, 3.5, 1.5, 250_000, 150_000, List.of()));
    }

    @Test
    void soundsAheadInTheFileCount() {
        SoundGaps g = new SoundGaps();
        var ahead = List.of(new SoundGaps.Heard(2_000_100, "game.player.die", 0, 64, 0));
        // a killing blow: Minecraft plays "hurt", the server sent "die" – any game.player. sound there counts
        assertTrue(g.heard(2_000_000, "game.player.", 0.3, 64.2, 0, 2.5, 250_000, 150_000, ahead));
        assertFalse(g.heard(2_000_000, "random.eat", 0.3, 64.2, 0, 2.5, 250_000, 150_000, ahead));
        assertFalse(g.heard(1_800_000, "game.player.", 0.3, 64.2, 0, 2.5, 250_000, 150_000, ahead)); // too far ahead
    }

    @Test
    void oldSoundsAreForgottenAndAJumpClearsAll() {
        SoundGaps g = new SoundGaps();
        g.recorded(0, "random.bow", 0, 0, 0);
        g.recorded(SoundGaps.KEEP_US + 10, "random.eat", 50, 0, 0);
        assertFalse(g.heard(SoundGaps.KEEP_US / 2, "random.bow", 0, 0, 0, 3, SoundGaps.KEEP_US, 0, List.of()));
        assertTrue(g.heard(SoundGaps.KEEP_US + 10, "random.eat", 50, 0, 0, 3, 0, 0, List.of()));
        g.clear();
        assertFalse(g.heard(SoundGaps.KEEP_US + 10, "random.eat", 50, 0, 0, 3, 0, 0, List.of()));
    }

    @Test
    void parsesTheSoundEffectPacket() {
        byte[] name = "random.bow".getBytes(StandardCharsets.UTF_8);
        ByteBuffer b = ByteBuffer.allocate(64);
        b.put((byte) 7); // something before the record
        int start = b.position();
        b.put((byte) 0x29).put((byte) name.length).put(name);
        b.putInt(-80).putInt(520).putInt(12).putFloat(1.0f).put((byte) 63);
        int len = b.position() - start;
        SoundGaps.Heard h = SoundGaps.parse(5, b, start, len);
        assertNotNull(h);
        assertEquals("random.bow", h.name());
        assertEquals(-10.0, h.x());
        assertEquals(65.0, h.y());
        assertEquals(1.5, h.z());
        assertNull(SoundGaps.parse(5, b, 0, len)); // not a sound packet
        assertNull(SoundGaps.parse(5, b, start, 8)); // cut off
    }

    @Test
    void bowPitchFollowsTheDraw() {
        // full draw: arrow 3 blocks/tick → 1/(r·0.4+1.2) + 0.5
        assertEquals(1.0 / 1.2 + 0.5, SoundGaps.bowPitch(3.0, 0f), 1e-6);
        assertEquals(1.0 / 1.6 + 0.25, SoundGaps.bowPitch(1.5, 1f), 1e-6);
        assertEquals(1.0 / 1.2 + 0.5, SoundGaps.bowPitch(9.0, 0f), 1e-6); // clamped
    }
}

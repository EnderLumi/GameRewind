package dev.gamerewind.mc;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class BlurCompatTest {
    /** Shapes the exclusion list had in the versions of Blur we know of. */
    static class FakeConfig {
        public static List<String> blurExclusions = new ArrayList<>(List.of("net.minecraft.client.gui.screen.ChatScreen"));
        public static List<String> guiExclusions = List.of("a.B");          // immutable, replaceable
        public static String[] excludedScreens = {"x.Y"};
        public static final List<String> forceDisabledScreens = List.of(); // immutable and final: cannot change
        public static int radius = 8;
    }

    private static final String NAME = "dev.gamerewind.mc.screen.ExportScreen";

    @Test
    void recognisesExclusionListsByName() {
        assertTrue(BlurCompat.looksLikeExclusionList("blurExclusions"));
        assertTrue(BlurCompat.looksLikeExclusionList("guiExclusions"));
        assertTrue(BlurCompat.looksLikeExclusionList("excludedScreens"));
        assertTrue(BlurCompat.looksLikeExclusionList("forceDisabledScreens"));
        assertFalse(BlurCompat.looksLikeExclusionList("radius"));
        assertFalse(BlurCompat.looksLikeExclusionList("forceEnabledScreens"));
    }

    @Test
    void addsTheScreenToEveryKindOfList() throws Exception {
        assertTrue(BlurCompat.addTo(FakeConfig.class.getField("blurExclusions"), NAME));
        assertTrue(FakeConfig.blurExclusions.contains(NAME));
        assertTrue(BlurCompat.addTo(FakeConfig.class.getField("blurExclusions"), NAME)); // twice: no duplicate
        assertEquals(2, FakeConfig.blurExclusions.size());

        assertTrue(BlurCompat.addTo(FakeConfig.class.getField("guiExclusions"), NAME));
        assertEquals(List.of("a.B", NAME), FakeConfig.guiExclusions);

        assertTrue(BlurCompat.addTo(FakeConfig.class.getField("excludedScreens"), NAME));
        assertArrayEquals(new String[] {"x.Y", NAME}, FakeConfig.excludedScreens);

        assertFalse(BlurCompat.addTo(FakeConfig.class.getField("forceDisabledScreens"), NAME));
    }
}

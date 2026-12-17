package dev.gamerewind.mc;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** 0.9.4: the GUI scale of a video ("Auto" = the same share of the picture as in the game window). */
class VideoGuiScaleTest {
    @Test
    void autoKeepsTheShareOfThePicture() {
        // his exports: 1080p window at 4× – a 1440p video got 4× (a quarter smaller in the picture), now 5×
        assertEquals(5, VideoExport.guiScaleFor(0, 4, 1080, 1440));
        assertEquals(4, VideoExport.guiScaleFor(0, 4, 1080, 1080));
        assertEquals(3, VideoExport.guiScaleFor(0, 4, 1080, 720));
        assertEquals(2, VideoExport.guiScaleFor(0, 2, 1080, 1080));
        assertEquals(1, VideoExport.guiScaleFor(0, 1, 1440, 720)); // never below 1
        assertEquals(3, VideoExport.guiScaleFor(0, 3, 0, 720));    // window size unknown: the window's scale
    }

    @Test
    void aChosenScaleIsTaken() {
        assertEquals(2, VideoExport.guiScaleFor(2, 4, 1080, 1440));
        assertEquals(6, VideoExport.guiScaleFor(6, 1, 720, 720)); // Minecraft lowers it if the picture is too small
    }
}

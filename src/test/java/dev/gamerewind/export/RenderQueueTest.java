package dev.gamerewind.export;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** M8: clips waiting for their video survive a restart; deleted clips drop out. */
class RenderQueueTest {
    @Test
    void addListRemove() throws Exception {
        Path dir = Files.createTempDirectory("queue");
        Path a = Files.writeString(dir.resolve("Clip_a.grw"), "a");
        Path b = Files.writeString(dir.resolve("Clip b (2).grw"), "b");
        RenderQueue q = new RenderQueue(dir.resolve("render-queue.json"));
        assertEquals(List.of(), q.list());
        q.add(a);
        q.add(b);
        q.add(a); // once only
        assertEquals(List.of(a.toAbsolutePath(), b.toAbsolutePath()), new RenderQueue(dir.resolve("render-queue.json")).list());
        Files.delete(a);
        assertEquals(List.of(b.toAbsolutePath()), q.list());
        q.remove(b);
        assertEquals(List.of(), q.list());
    }

    @Test
    void aBrokenFileStartsANewList() throws Exception {
        Path dir = Files.createTempDirectory("queue");
        Path file = Files.writeString(dir.resolve("render-queue.json"), "{ not json");
        RenderQueue q = new RenderQueue(file);
        assertEquals(List.of(), q.list());
        Path c = Files.writeString(dir.resolve("c.grw"), "c");
        q.add(c);
        assertEquals(List.of(c.toAbsolutePath()), q.list());
    }
}

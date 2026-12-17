package dev.gamerewind.export;

import dev.gamerewind.core.Json;
import dev.gamerewind.core.JsonReader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Clips that still need a video (spec 12.2, setting "Also render clips as video"): a clip is saved at once as a
 * replay file; making the video needs the game world, so it waits in this list ({@code render-queue.json}) until the
 * main menu or until started by hand. Survives restarts; clips deleted meanwhile drop out. Minecraft-independent;
 * the list is small, every call reads and writes the file.
 */
public final class RenderQueue {
    private final Path file;

    public RenderQueue(Path file) {
        this.file = file;
    }

    /** The waiting clips that still exist, oldest first. */
    public synchronized List<Path> list() {
        List<Path> out = new ArrayList<>();
        for (Path p : read()) if (Files.isRegularFile(p)) out.add(p);
        return out;
    }

    public synchronized void add(Path clip) throws IOException {
        List<Path> all = read();
        Path abs = clip.toAbsolutePath().normalize();
        if (!all.contains(abs)) all.add(abs);
        write(all);
    }

    public synchronized void remove(Path clip) throws IOException {
        List<Path> all = read();
        all.remove(clip.toAbsolutePath().normalize());
        all.removeIf(p -> !Files.isRegularFile(p));
        write(all);
    }

    private List<Path> read() {
        List<Path> out = new ArrayList<>();
        if (!Files.isRegularFile(file)) return out;
        try {
            Map<String, Object> m = JsonReader.object(Files.readString(file, StandardCharsets.UTF_8));
            if (m.get("clips") instanceof List<?> l) {
                for (Object o : l) {
                    if (o instanceof String s) {
                        try {
                            Path p = Path.of(s).toAbsolutePath().normalize();
                            if (!out.contains(p)) out.add(p);
                        } catch (RuntimeException ignored) {
                            // not a path any more
                        }
                    }
                }
            }
        } catch (IOException | RuntimeException ignored) {
            // unreadable list: start a new one
        }
        return out;
    }

    private void write(List<Path> clips) throws IOException {
        List<String> names = new ArrayList<>();
        for (Path p : clips) names.add(p.toString());
        Files.createDirectories(file.toAbsolutePath().getParent());
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.write(tmp, Json.obj().put("clips", names).toBytes());
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }
}

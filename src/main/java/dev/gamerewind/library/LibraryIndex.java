package dev.gamerewind.library;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Lists a library folder with the details of each file. Details are cached per file (size + last change),
 * so opening the overview again is instant. Thread-safe; call it from the IO thread.
 */
public final class LibraryIndex {
    private LibraryIndex() {}

    private record Cached(long size, long modified, ReplayInfo info) {}

    private record Key(Path file, boolean clips) {}

    private static final Map<Key, Cached> CACHE = new ConcurrentHashMap<>();

    public static List<ReplayInfo> load(Path dir, boolean clips) {
        List<ReplayInfo> out = new ArrayList<>();
        for (Path p : LibraryFiles.list(dir)) {
            long size;
            long modified;
            try {
                size = Files.size(p);
                modified = Files.getLastModifiedTime(p).toMillis();
            } catch (IOException e) {
                continue; // deleted meanwhile
            }
            Key key = new Key(p, clips);
            Cached c = CACHE.get(key);
            if (c == null || c.size != size || c.modified != modified) {
                c = new Cached(size, modified, ReplayInfo.read(p, clips));
                CACHE.put(key, c);
            }
            out.add(c.info);
        }
        return out;
    }

    /** Forget a file (renamed or deleted). */
    public static void forget(Path p) {
        CACHE.remove(new Key(p, true));
        CACHE.remove(new Key(p, false));
    }
}

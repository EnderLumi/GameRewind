package dev.gamerewind.mc;

import dev.gamerewind.core.Log;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.render.PostChain;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * Keeps GUI blur mods away from the replay controls: they lie over the running replay, which has to stay sharp
 * (decision 2026-12-09). Two ways, because blur mods for 1.8.9 work in two ways:
 * <ul>
 *   <li>Blur+ ports ("LegacyGuiBlur", mod id {@code blur}) and similar: every loaded mod with "blur" in its id
 *       or name is looked at once, and our screen class is added to its list of screens it leaves alone;</li>
 *   <li>the original "Blur" style: a blur shader in Minecraft's own post-processing slot, which
 *       {@link #stopPostBlur} switches off while the controls are open.</li>
 * </ul>
 * The only way that works for every possible mod is controls that are not a Minecraft screen at all (a bigger
 * change, proposed to the client).
 *
 * <p>Blur has, in all its versions, a list of screen classes it leaves alone (called {@code blurExclusions},
 * {@code guiExclusions} or similar, compared with the screen's class name). The 1.8.9 port is not on our
 * classpath and has no API, so its config classes are looked through once at runtime and our screen class
 * is added to every such list in memory. Nothing happens without that mod; what was found is logged once, so
 * a later version of the mod with other names shows up in the log instead of breaking anything.
 */
public final class BlurCompat {
    private BlurCompat() {}

    private static final String MOD_ID = "blur";
    private static boolean done;

    /** Client thread; cheap after the first call. Looks at every loaded mod with "blur" in its id or name. */
    public static void exclude(Class<?> screen) {
        if (done) return;
        done = true;
        try {
            for (ModContainer mod : FabricLoader.getInstance().getAllMods()) {
                String id = mod.getMetadata().getId();
                String name = mod.getMetadata().getName();
                if (!id.toLowerCase(Locale.ROOT).contains("blur")
                    && (name == null || !name.toLowerCase(Locale.ROOT).contains("blur"))) continue;
                excludeIn(mod, screen.getName());
            }
        } catch (Throwable t) {
            Log.warn("Blur compatibility failed (the replay controls may be blurred)", t);
        }
    }

    private static void excludeIn(ModContainer mod, String name) throws java.io.IOException {
        String id = mod.getMetadata().getId();
        List<String> added = new ArrayList<>();
        List<String> seen = new ArrayList<>();
        for (String cls : configClasses(mod)) {
            Class<?> c;
            try {
                c = Class.forName(cls, true, BlurCompat.class.getClassLoader());
            } catch (Throwable t) {
                continue;
            }
            for (Field f : c.getDeclaredFields()) {
                if (!Modifier.isStatic(f.getModifiers())) continue;
                seen.add(c.getSimpleName() + "." + f.getName() + ":" + f.getType().getSimpleName());
                if (!looksLikeExclusionList(f.getName())) continue;
                try {
                    if (addTo(f, name)) added.add(c.getName() + "." + f.getName());
                } catch (Throwable t) {
                    // not a list we can change: ignore
                }
            }
        }
        String version = mod.getMetadata().getVersion().getFriendlyString();
        if (!added.isEmpty()) {
            Log.info("Blur compatibility: mod '" + id + "' " + version + " leaves the replay controls alone ("
                + String.join(", ", added) + ")");
        } else if (MOD_ID.equals(id)) {
            Log.warn("Blur compatibility: no exclusion list found in mod '" + id + "' " + version
                + "; static fields: " + seen);
        } else {
            Log.info("Blur compatibility: mod '" + id + "' " + version + " has no screen exclusion list");
        }
    }

    private static boolean postBlurLogged;

    /**
     * Blur mods in the style of the original "Blur" put a blur shader into Minecraft's own post-processing slot
     * when a screen opens. While the replay controls are open nothing else uses that slot (it is for spectating
     * mobs and "Super Secret Settings"), so a blur shader found there is switched off – motion blur is left
     * alone. Client thread, every frame of the viewer (cheap: usually there is no shader).
     */
    public static void stopPostBlur(Minecraft mc) {
        try {
            PostChain shader = mc.gameRenderer.getShader();
            if (shader == null) return;
            String n = shader.getName() == null ? "" : shader.getName().toLowerCase(Locale.ROOT);
            if (!n.contains("blur") || n.contains("motion")) return;
            mc.gameRenderer.closeShader();
            if (!postBlurLogged) {
                postBlurLogged = true;
                Log.info("Blur compatibility: switched off the blur shader " + shader.getName() + " behind the replay controls");
            }
        } catch (Throwable t) {
            // never break the viewer for this
        }
    }

    static boolean looksLikeExclusionList(String field) {
        String f = field.toLowerCase(Locale.ROOT);
        return f.contains("exclu") || f.contains("disabledscreen") || f.contains("blacklist")
            || f.contains("ignoredscreen");
    }

    @SuppressWarnings("unchecked")
    static boolean addTo(Field f, String name) throws ReflectiveOperationException {
        f.setAccessible(true);
        Object value = f.get(null);
        if (value instanceof Collection<?> c) {
            if (c.contains(name)) return true;
            try {
                ((Collection<Object>) c).add(name);
                return true;
            } catch (UnsupportedOperationException immutable) {
                if (Modifier.isFinal(f.getModifiers())) return false;
                ArrayList<Object> copy = new ArrayList<>(c);
                copy.add(name);
                if (!f.getType().isAssignableFrom(ArrayList.class)) return false;
                f.set(null, copy);
                return true;
            }
        }
        if (value instanceof String[] arr && !Modifier.isFinal(f.getModifiers())) {
            for (String s : arr) if (name.equals(s)) return true;
            String[] more = java.util.Arrays.copyOf(arr, arr.length + 1);
            more[arr.length] = name;
            f.set(null, more);
            return true;
        }
        return false;
    }

    /** Classes of the mod that hold settings: "...Config..." or the main class "...Blur" (never mixins). */
    private static List<String> configClasses(ModContainer mod) throws java.io.IOException {
        List<String> out = new ArrayList<>();
        for (Path root : mod.getRootPaths()) {
            try (Stream<Path> s = Files.walk(root)) {
                s.filter(p -> p.toString().endsWith(".class")).forEach(p -> {
                    String rel = root.relativize(p).toString().replace('\\', '/');
                    String cls = rel.substring(0, rel.length() - ".class".length()).replace('/', '.');
                    String lower = cls.toLowerCase(Locale.ROOT);
                    if (lower.contains(".mixin")) return;
                    String simple = lower.substring(lower.lastIndexOf('.') + 1);
                    if (simple.contains("config") || simple.equals("blur")) out.add(cls);
                });
            }
        }
        return out;
    }
}

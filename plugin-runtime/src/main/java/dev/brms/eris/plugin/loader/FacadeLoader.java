// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.loader;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.List;

/**
 * The loader of the CraftBukkit facade (ADR-012, ADR-013): the one place that can see both the
 * Paper API (plugin layer) and Minecraft (game layer).
 *
 * <p>The facade classes extend binding classes (so they need the plugin layer) and return {@code
 * net.minecraft} types from {@code getHandle()} (so they need the game layer). Neither existing
 * loader can serve both: the plugin layer must never see Minecraft (ADR-007, every plugin shares
 * it), and the game layer cannot see the Paper API. This loader sits between them:
 *
 * <ol>
 *   <li>the facade's own packages ({@link ParentPolicy#FACADE_PREFIXES}) and {@link
 *       ParentPolicy#WATCHDOG_CLASS} come from its own jar, child first;
 *   <li>Minecraft and its libraries ({@link ParentPolicy#NMS_PREFIXES}), and the few NeoForge
 *       classes the facade links ({@code ParentPolicy#FACADE_GAME_CLASSES}), come from the game
 *       layer;
 *   <li>everything else comes from the plugin layer (Paper API, binding, JDK).
 * </ol>
 *
 * <p>It is created only when at least one plugin holds the NMS grant. Plugins reach its classes
 * only through the per-plugin {@link ParentPolicy.Overlay}, never through the layer, so a plugin
 * without the grant cannot load a facade class. No reflection: the game layer is reached through
 * {@link ClassLoader#loadClass(String)} on a loader the platform hands in.
 */
public final class FacadeLoader extends URLClassLoader {

    static {
        ClassLoader.registerAsParallelCapable();
    }

    private final ClassLoader gameLayer;

    /**
     * @param jars the facade jars (data files, never mods)
     * @param pluginLayer the plugin layer loader (Paper API, binding)
     * @param gameLayer the loader that serves Minecraft
     */
    public FacadeLoader(List<Path> jars, ClassLoader pluginLayer, ClassLoader gameLayer)
            throws IOException {
        super("eris-craftbukkit-facade", urls(jars), pluginLayer);
        this.gameLayer = gameLayer;
    }

    private static URL[] urls(List<Path> jars) throws IOException {
        URL[] urls = new URL[jars.size()];
        for (int i = 0; i < urls.length; i++) {
            urls[i] = jars.get(i).toUri().toURL();
        }
        return urls;
    }

    @Override
    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
        synchronized (getClassLoadingLock(name)) {
            Class<?> loaded = findLoadedClass(name);
            if (loaded == null) {
                if (fromFacadeJar(name)) {
                    loaded = findClass(name);
                } else if (ParentPolicy.isNms(name)
                        || ParentPolicy.FACADE_GAME_CLASSES.contains(name)) {
                    loaded = gameLayer.loadClass(name);
                } else {
                    loaded = getParent().loadClass(name);
                }
            }
            if (resolve) {
                resolveClass(loaded);
            }
            return loaded;
        }
    }

    private static boolean fromFacadeJar(String name) {
        return ParentPolicy.isFacade(name) || ParentPolicy.WATCHDOG_CLASS.equals(name);
    }

    /**
     * The overlay of the facade-only tier (ADR-036 item 5): the facade classes and nothing of
     * Minecraft. A facade class links in this loader, which sees the game layer, so a plugin that
     * only reflects on one ({@code
     * Class.forName("org.bukkit.craftbukkit.entity.CraftHumanEntity")}, then {@code
     * getDeclaredField("perm")}) never needs a Minecraft name itself; Minecraft stays invisible
     * through the plugin's own linkage (a visibility boundary, not a security one: a facade
     * object's class loader can still load a Minecraft name).
     */
    public ParentPolicy.Overlay facadeOnlyOverlay() {
        return name -> {
            if (ParentPolicy.isFacade(name)) {
                try {
                    return loadClass(name);
                } catch (ClassNotFoundException notThere) {
                    // Not a class of the facade: the plugin's own jar is next.
                }
            }
            return null;
        };
    }

    /** The overlay that gives one plugin the facade and Minecraft. */
    public ParentPolicy.Overlay overlay() {
        return name -> {
            try {
                if (ParentPolicy.isNms(name)) {
                    return gameLayer.loadClass(name);
                }
                if (fromFacadeJar(name)) {
                    return loadClass(name);
                }
            } catch (ClassNotFoundException notThere) {
                // Not a class of the game or of the facade: the plugin's own jar is next.
            }
            return null;
        };
    }
}

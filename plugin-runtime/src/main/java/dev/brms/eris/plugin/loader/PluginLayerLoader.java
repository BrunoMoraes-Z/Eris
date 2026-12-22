// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.loader;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;

/**
 * The plugin layer (ADR-007): one class loader holding the Paper API, Adventure, snakeyaml, the
 * other libraries and the Paper binding, apart from the game layer that FML builds.
 *
 * <p>What the layer can see of the outside is decided by its parent, {@link Gate}:
 *
 * <ul>
 *   <li>{@code dev.brms.eris.bridge.*} and {@code dev.brms.eris.plugin.*} come from the game layer,
 *       so the platform and the binding share one {@code GameBridge} and one {@code PluginBinding};
 *   <li>classes of the JDK itself (every {@code java.*}, {@code javax.*}, {@code jdk.*}, {@code
 *       sun.*} and {@code org.w3c.*}-style class that lives in a JDK module) come from the platform
 *       class loader. Nothing is decided by package prefix: a {@code javax.annotation} from jsr305
 *       or {@code javax.inject} is not a JDK class, so it is loaded from the layer's own jar, never
 *       from the game layer's copy. Guava needs {@code sun.misc.Unsafe}, which is why {@code
 *       sun.*}/{@code jdk.*} are not blocked;
 *   <li>everything else is a {@link ClassNotFoundException} at the parent, so the layer falls back
 *       to its own jars. Minecraft, NeoForge, mods and the Guava/Gson/Log4j of the game layer are
 *       never reachable from a plugin. The exception, observed on real servers (2026-12-22) and
 *       awaiting an architect's decision: the platform class loader also resolves some boot-layer
 *       modules, so every plugin can see {@code cpw.mods.securejarhandler}, {@code
 *       cpw.mods.bootstraplauncher}, {@code JarJarFileSystems} and all of ASM. ModLauncher, FML,
 *       Mixin and nightconfig stay hidden, and Minecraft is hidden without a grant.
 * </ul>
 *
 * <p>The allow-list and the per-plugin overlay hook are a {@link ParentPolicy}.
 *
 * <p>Resources are not delegated at all: a plugin cannot read a game-layer resource.
 */
public final class PluginLayerLoader extends URLClassLoader {

    static {
        ClassLoader.registerAsParallelCapable();
    }

    private final ParentPolicy policy;

    /**
     * @param jars the layer jars (data files, never mods)
     * @param gameLayer the loader that serves the shared {@code dev.brms.eris.*} packages
     */
    public PluginLayerLoader(List<Path> jars, ClassLoader gameLayer) throws IOException {
        this(jars, gameLayer, ParentPolicy.standard());
    }

    /**
     * @param jars the layer jars (data files, never mods)
     * @param gameLayer the loader that serves the shared packages
     * @param policy which game-layer packages are shared, and the per-plugin overlays
     */
    public PluginLayerLoader(List<Path> jars, ClassLoader gameLayer, ParentPolicy policy)
            throws IOException {
        super("eris-plugin-layer", urls(jars), new Gate(gameLayer, policy));
        this.policy = policy;
    }

    /** The policy this layer was built with. */
    public ParentPolicy policy() {
        return policy;
    }

    private static URL[] urls(List<Path> jars) throws IOException {
        URL[] urls = new URL[jars.size()];
        for (int i = 0; i < urls.length; i++) {
            urls[i] = jars.get(i).toUri().toURL();
        }
        return urls;
    }

    /** The filtered parent. */
    private static final class Gate extends ClassLoader {

        static {
            ClassLoader.registerAsParallelCapable();
        }

        private final ClassLoader gameLayer;
        private final ParentPolicy policy;

        Gate(ClassLoader gameLayer, ParentPolicy policy) {
            super("eris-plugin-layer-gate", null);
            this.gameLayer = gameLayer;
            this.policy = policy;
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            if (policy.shared(name)) {
                return gameLayer.loadClass(name);
            }
            // Never the game layer. Besides the JDK this also reaches some boot-layer modules
            // (see the class Javadoc; awaiting an architect's decision).
            return ClassLoader.getPlatformClassLoader().loadClass(name);
        }

        @Override
        public URL getResource(String name) {
            return null;
        }

        @Override
        public Enumeration<URL> getResources(String name) {
            return Collections.emptyEnumeration();
        }
    }
}

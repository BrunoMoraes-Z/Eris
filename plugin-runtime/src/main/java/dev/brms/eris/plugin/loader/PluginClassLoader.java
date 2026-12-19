// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.loader;

import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Function;

/**
 * The class loader of one plugin.
 *
 * <p>Lookup order: the parent (the plugin layer: Paper API, Adventure, the binding and the
 * runtime's own packages), then the plugin's own jar, then the jars of the dependencies this plugin
 * declared with {@code join-classpath} (ADR-007). A plugin never sees a plugin it did not declare,
 * which is stricter than Paper's legacy global group.
 *
 * <p>Subclasses add the interfaces the Paper API expects of a loader.
 */
public class PluginClassLoader extends URLClassLoader {

    static {
        ClassLoader.registerAsParallelCapable();
    }

    private final String pluginName;
    private final List<String> visibleDependencies;
    private final Function<String, PluginClassLoader> registry;

    /**
     * @param pluginName the owning plugin
     * @param jar the plugin jar
     * @param parent the plugin layer loader
     * @param visibleDependencies names of the plugins whose classes this plugin may load
     * @param registry resolves a plugin name to its loader, or null when it is not loaded
     */
    public PluginClassLoader(
            String pluginName,
            Path jar,
            ClassLoader parent,
            List<String> visibleDependencies,
            Function<String, PluginClassLoader> registry)
            throws MalformedURLException {
        super(pluginName, new URL[] {jar.toUri().toURL()}, parent);
        this.pluginName = pluginName;
        this.visibleDependencies = List.copyOf(visibleDependencies);
        this.registry = registry;
    }

    /** The owning plugin's name. */
    public final String pluginName() {
        return pluginName;
    }

    @Override
    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
        synchronized (getClassLoadingLock(name)) {
            Class<?> loaded = findLoadedClass(name);
            if (loaded == null) {
                try {
                    loaded = getParent().loadClass(name);
                } catch (ClassNotFoundException ignored) {
                    // Not in the plugin layer: try this plugin, then its declared dependencies.
                    try {
                        loaded = findClass(name);
                    } catch (ClassNotFoundException own) {
                        loaded = fromDependencies(name, own);
                    }
                }
            }
            if (resolve) {
                resolveClass(loaded);
            }
            return loaded;
        }
    }

    private Class<?> fromDependencies(String name, ClassNotFoundException own)
            throws ClassNotFoundException {
        for (String dependency : visibleDependencies) {
            PluginClassLoader other = registry.apply(dependency);
            if (other != null && other != this) {
                Class<?> found = other.findOwnClass(name);
                if (found != null) {
                    return found;
                }
            }
        }
        throw own;
    }

    /** Loads {@code name} from this plugin's jar only, or returns null. Used by dependents. */
    public final Class<?> findOwnClass(String name) {
        synchronized (getClassLoadingLock(name)) {
            Class<?> loaded = findLoadedClass(name);
            if (loaded != null) {
                return loaded;
            }
            try {
                return findClass(name);
            } catch (ClassNotFoundException e) {
                return null;
            }
        }
    }

    @Override
    public void close() throws IOException {
        super.close();
    }
}

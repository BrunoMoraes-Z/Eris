// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.plugin.loader.PluginClassLoader;
import dev.brms.eris.plugin.loader.PluginClassTransformer;
import io.papermc.paper.plugin.configuration.PluginMeta;
import io.papermc.paper.plugin.provider.classloader.ConfiguredPluginClassLoader;
import io.papermc.paper.plugin.provider.classloader.PluginClassLoaderGroup;
import java.io.File;
import java.io.IOException;
import java.net.MalformedURLException;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Function;
import java.util.logging.Logger;
import org.bukkit.Server;
import org.bukkit.plugin.PluginDescriptionFile;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * The loader {@code JavaPlugin} requires: its constructor throws unless {@code
 * getClass().getClassLoader()} is a {@link ConfiguredPluginClassLoader}, and then calls {@link
 * #init(JavaPlugin)}, where this loader hands the plugin its server, description, data folder, jar,
 * meta and logger. This is the same contract Paper's {@code PaperPluginClassLoader} fulfils (Paper
 * ver/1.21.4, {@code io.papermc.paper.plugin.provider.classloader}).
 *
 * <p>Class definition goes through the {@link PluginClassTransformer} seam of the runtime's {@code
 * PluginClassLoader#findClass} (roadmap G5): the legacy API rewrite and the reflection redirects,
 * composed by {@code PluginTransformers}; with both off it is the identity and the unmodified
 * {@code URLClassLoader} path.
 */
final class PaperPluginClassLoader extends PluginClassLoader
        implements ConfiguredPluginClassLoader {

    static {
        // Registration is per class: the superclass registered itself, the subclass must too, or
        // class loading locks the whole loader and two plugins that see each other can deadlock.
        ClassLoader.registerAsParallelCapable();
    }

    private final Server server;
    private final PluginDescriptionFile description;
    private final PluginMeta meta;
    private final File dataFolder;
    private final File jar;
    private final Logger logger;
    private volatile JavaPlugin plugin;

    PaperPluginClassLoader(
            Server server,
            PluginDescriptionFile description,
            PluginMeta meta,
            Path dataFolder,
            Path jar,
            Logger logger,
            ClassLoader parent,
            List<String> visibleDependencies,
            Function<String, PluginClassLoader> registry,
            PluginClassTransformer transformer)
            throws MalformedURLException {
        super(description.getName(), jar, parent, visibleDependencies, registry, transformer);
        this.server = server;
        this.description = description;
        this.meta = meta;
        this.dataFolder = dataFolder.toFile();
        this.jar = jar.toFile();
        this.logger = logger;
    }

    @Override
    public PluginMeta getConfiguration() {
        return meta;
    }

    @Override
    public Class<?> loadClass(
            String name, boolean resolve, boolean checkGlobal, boolean checkLibraries)
            throws ClassNotFoundException {
        return loadClass(name, resolve);
    }

    @Override
    public void init(JavaPlugin plugin) {
        if (this.plugin != null) {
            throw new IllegalArgumentException("Plugin already initialized!");
        }
        this.plugin = plugin;
        plugin.init(server, description, dataFolder, jar, this, meta, logger);
    }

    @Override
    public JavaPlugin getPlugin() {
        return plugin;
    }

    /** For tests: whether per-class loading locks are in effect. */
    boolean parallelCapable() {
        return isRegisteredAsParallelCapable();
    }

    @Override
    public PluginClassLoaderGroup getGroup() {
        return null;
    }

    @Override
    public void close() throws IOException {
        super.close();
    }
}

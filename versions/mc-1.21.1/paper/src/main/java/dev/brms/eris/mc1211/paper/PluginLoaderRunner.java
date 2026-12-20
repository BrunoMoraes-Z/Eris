// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import io.papermc.paper.plugin.bootstrap.PluginProviderContext;
import io.papermc.paper.plugin.configuration.PluginMeta;
import io.papermc.paper.plugin.loader.PluginClasspathBuilder;
import io.papermc.paper.plugin.loader.PluginLoader;
import io.papermc.paper.plugin.loader.library.ClassPathLibrary;
import io.papermc.paper.plugin.loader.library.LibraryStore;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.logger.slf4j.ComponentLogger;

/**
 * Runs a plugin's {@code PluginLoader} ({@code loader:} of {@code paper-plugin.yml}, {@code
 * paper-plugin-loader:} of {@code plugin.yml}) the way Paper does at provider time: the loader
 * class is read from the plugin jar through a temporary class loader whose parent is the plugin
 * layer (Paper's {@code PaperSimplePluginClassLoader}, closed straight after), it receives a {@link
 * PluginClasspathBuilder}, and the {@link ClassPathLibrary} instances it adds are registered into a
 * {@link LibraryStore} that collects the jars in order. The jars then become the plugin's library
 * loader; nothing here puts them anywhere else.
 *
 * <p>Paper 1.21.1 build 133: {@code PaperPluginProviderFactory#build} and {@code
 * SpigotPluginProviderFactory#build}, {@code PaperClasspathBuilder#buildLibraryPaths}.
 */
final class PluginLoaderRunner {

    private PluginLoaderRunner() {}

    /**
     * @param loaderClass the class named by the descriptor
     * @param jar the plugin jar
     * @param layer the plugin layer loader, the parent of the temporary loader
     * @param context what the loader may read about the plugin
     * @return the library jars the loader asked for, in order
     */
    static List<Path> run(
            String loaderClass, Path jar, ClassLoader layer, PluginProviderContext context)
            throws Exception {
        Collector builder = new Collector(context);
        try (URLClassLoader temporary =
                new URLClassLoader(
                        "loader-of-" + jar.getFileName(), new URL[] {jar.toUri().toURL()}, layer)) {
            Class<?> type = Class.forName(loaderClass, true, temporary);
            if (!PluginLoader.class.isAssignableFrom(type)) {
                throw new IllegalStateException(
                        "The loader class "
                                + loaderClass
                                + " does not implement "
                                + PluginLoader.class.getName());
            }
            PluginLoader loader =
                    (PluginLoader)
                            type.asSubclass(PluginLoader.class)
                                    .getDeclaredConstructor()
                                    .newInstance();
            loader.classloader(builder);
            // Registered while the loader is still open: Paper closes its temporary loader first,
            // but that loader defines classes from a jar file the provider factory keeps open, so
            // a closed one still works there; a closed URLClassLoader would not, and a plugin's own
            // ClassPathLibrary may load another class of the plugin in register().
            return builder.paths();
        }
    }

    /** Paper's {@code PaperClasspathBuilder} and {@code PaperLibraryStore} in one. */
    private static final class Collector implements PluginClasspathBuilder, LibraryStore {
        private final PluginProviderContext context;
        private final List<ClassPathLibrary> libraries = new ArrayList<>();
        private final List<Path> paths = new ArrayList<>();

        Collector(PluginProviderContext context) {
            this.context = context;
        }

        @Override
        public PluginClasspathBuilder addLibrary(ClassPathLibrary library) {
            libraries.add(library);
            return this;
        }

        @Override
        public PluginProviderContext getContext() {
            return context;
        }

        @Override
        public void addLibrary(Path library) {
            paths.add(library);
        }

        List<Path> paths() {
            for (ClassPathLibrary library : libraries) {
                library.register(this);
            }
            return paths;
        }
    }

    /** The {@link PluginProviderContext} of a plugin; the logger is created on first use. */
    static PluginProviderContext context(PluginMeta meta, Path dataDirectory, Path source) {
        return new PluginProviderContext() {
            private ComponentLogger logger;

            @Override
            public PluginMeta getConfiguration() {
                return meta;
            }

            @Override
            public Path getDataDirectory() {
                return dataDirectory;
            }

            @Override
            public synchronized ComponentLogger getLogger() {
                if (logger == null) {
                    logger = ComponentLogger.logger(meta.getName());
                }
                return logger;
            }

            @Override
            public Path getPluginSource() {
                return source;
            }
        };
    }
}

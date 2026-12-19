// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin;

import dev.brms.eris.plugin.descriptor.YamlTreeParser;
import dev.brms.eris.plugin.loader.PluginClassLoader;
import java.io.IOException;
import java.util.function.Function;

/**
 * What the Paper binding supplies to the runtime: the YAML reader (a plugin-layer library), the
 * class-loader subclass that satisfies the Paper API, and plugin construction.
 */
public interface PluginHost {

    /** The YAML tree parser for descriptors. */
    YamlTreeParser yaml();

    /** Creates the class loader of {@code plugin}. */
    PluginClassLoader createClassLoader(
            LoadedPlugin plugin, ClassLoader parent, Function<String, PluginClassLoader> registry)
            throws IOException;

    /** Constructs the plugin through its class loader. */
    PluginInstance instantiate(LoadedPlugin plugin) throws Exception;
}

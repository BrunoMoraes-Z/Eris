// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.GameBridge;
import dev.brms.eris.plugin.BuiltIn;
import dev.brms.eris.plugin.LoadedPlugin;
import dev.brms.eris.plugin.NmsAccess;
import dev.brms.eris.plugin.PluginBinding;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

/**
 * The {@link PluginBinding} service the platform discovers through {@code ServiceLoader} on the
 * plugin layer. It only defers to {@link PaperBinding}: ServiceLoader needs a public no-argument
 * constructor, and nothing may happen before {@link #start}.
 */
public final class PaperPluginBinding implements PluginBinding {

    private PaperBinding binding;
    private dev.brms.eris.plugin.loader.LibraryConfig libraries;
    private dev.brms.eris.plugin.remap.MappingsProvider mappings;

    /** Called by {@code ServiceLoader}; does nothing. */
    public PaperPluginBinding() {}

    @Override
    public void start(
            GameBridge bridge, ClassLoader pluginLayer, Path pluginsDirectory, System.Logger logger)
            throws IOException {
        start(bridge, pluginLayer, pluginsDirectory, logger, null);
    }

    @Override
    public void start(
            GameBridge bridge,
            ClassLoader pluginLayer,
            Path pluginsDirectory,
            System.Logger logger,
            NmsAccess nms)
            throws IOException {
        start(bridge, pluginLayer, pluginsDirectory, logger, nms, Set.of());
    }

    @Override
    public void start(
            GameBridge bridge,
            ClassLoader pluginLayer,
            Path pluginsDirectory,
            System.Logger logger,
            NmsAccess nms,
            Set<BuiltIn> builtIns)
            throws IOException {
        PaperBinding created = new PaperBinding(bridge, pluginLayer, pluginsDirectory, logger, nms);
        created.builtIns(List.copyOf(builtIns));
        created.libraryConfig(libraries);
        created.mappings(mappings);
        created.load();
        binding = created;
    }

    @Override
    public void mappings(dev.brms.eris.plugin.remap.MappingsProvider provider) {
        this.mappings = provider;
    }

    @Override
    public void libraries(dev.brms.eris.plugin.loader.LibraryConfig config) {
        this.libraries = config;
    }

    @Override
    public void enable(dev.brms.eris.plugin.descriptor.LoadStage stage) {
        PaperBinding current = binding;
        if (current != null) {
            current.enable(stage);
        }
    }

    @Override
    public List<LoadedPlugin> plugins() {
        return binding == null ? List.of() : binding.runtime().plugins();
    }

    @Override
    public void close() {
        PaperBinding current = binding;
        binding = null;
        if (current != null) {
            current.close();
        }
    }
}

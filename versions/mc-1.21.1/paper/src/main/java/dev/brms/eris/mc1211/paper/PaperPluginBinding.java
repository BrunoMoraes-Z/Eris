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
    private boolean layerStillInUse;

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
        // ADR-057: before anything initialises EntityType or Biome.
        ModdedEnums.publish(
                id -> bridge.items().keys(id), key -> bridge.items().entityType(key), logger);
        // ADR-029 Amendment A: before anything initialises Material, and before any plugin loads.
        ModdedMaterials.publish(
                id -> bridge.items().keys(id),
                key -> bridge.items().item(key),
                pluginsDirectory.toAbsolutePath().getParent(),
                logger);
        ModdedMaterials.initialise();
        PaperBinding created = new PaperBinding(bridge, pluginLayer, pluginsDirectory, logger, nms);
        created.builtIns(List.copyOf(builtIns));
        created.libraryConfig(libraries);
        created.mappings(bridge.mappings());
        created.load();
        binding = created;
    }

    @Override
    public java.util.Optional<dev.brms.eris.bridge.ConfigurationOrderPort> configurationOrder() {
        PaperBinding started = binding;
        return started == null
                ? java.util.Optional.empty()
                : java.util.Optional.of(
                        new dev.brms.eris.plugin.scheduler.SchedulerConfigurationOrder(
                                started.scheduler()));
    }

    @Override
    public dev.brms.eris.plugin.compat.CompatDecisions compat(
            Path pluginsDirectory,
            dev.brms.eris.plugin.compat.CompatSettings settings,
            System.Logger logger) {
        return compat(pluginsDirectory, settings, Set.of(), logger);
    }

    @Override
    public dev.brms.eris.plugin.compat.CompatDecisions compat(
            Path pluginsDirectory,
            dev.brms.eris.plugin.compat.CompatSettings settings,
            Set<BuiltIn> builtIns,
            System.Logger logger) {
        dev.brms.eris.mc1211.paper.compat.CompatDatabase database = null;
        try {
            database = dev.brms.eris.mc1211.paper.compat.CompatDatabase.load();
        } catch (IOException | RuntimeException e) {
            logger.log(
                    System.Logger.Level.ERROR,
                    "The plugin compatibility database is unreadable and is ignored; the lists"
                            + " and the scan still apply: "
                            + e.getMessage());
        }
        Path root = pluginsDirectory.toAbsolutePath().getParent();
        return dev.brms.eris.mc1211.paper.compat.CompatLoader.decide(
                pluginsDirectory,
                settings,
                PaperPluginHost.yamlParser(),
                database,
                new dev.brms.eris.mc1211.paper.compat.CompatScanner(
                        (root == null ? Path.of(".") : root).resolve(".eris").resolve("compat"),
                        message -> logger.log(System.Logger.Level.WARNING, message)),
                builtIns,
                logger);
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
    public boolean managesPermissions() {
        PaperBinding current = binding;
        return current != null && current.permissionsManagedByPlugin();
    }

    @Override
    public List<LoadedPlugin> plugins() {
        return binding == null ? List.of() : binding.runtime().plugins();
    }

    @Override
    public void processEndsAfterClose() {
        PaperBinding current = binding;
        if (current != null) {
            current.processEndsAfterClose();
        }
    }

    @Override
    public boolean layerStillInUse() {
        return layerStillInUse;
    }

    @Override
    public void close() {
        PaperBinding current = binding;
        binding = null;
        if (current != null) {
            current.close();
            layerStillInUse = current.layerStillInUse();
        }
    }
}

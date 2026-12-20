// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin;

import dev.brms.eris.plugin.boundary.FailureBoundary;
import dev.brms.eris.plugin.descriptor.DescriptorException;
import dev.brms.eris.plugin.descriptor.DescriptorParser;
import dev.brms.eris.plugin.descriptor.LoadOrder;
import dev.brms.eris.plugin.descriptor.LoadStage;
import dev.brms.eris.plugin.descriptor.PluginDependency;
import dev.brms.eris.plugin.descriptor.PluginDescriptor;
import dev.brms.eris.plugin.event.EventBus;
import dev.brms.eris.plugin.graph.DependencyGraph;
import dev.brms.eris.plugin.graph.LoadPlan;
import dev.brms.eris.plugin.loader.LibraryClassLoader;
import dev.brms.eris.plugin.loader.LibraryRepository;
import dev.brms.eris.plugin.loader.PluginClassLoader;
import dev.brms.eris.plugin.loader.PluginLibraries;
import dev.brms.eris.plugin.scheduler.Scheduler;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;

/**
 * Discovers, loads, enables and disables plugins. It owns the load order, the per-plugin class
 * loaders and failure boundaries, and the cleanup when a plugin is disabled; construction and the
 * API objects come from the {@link PluginHost}.
 *
 * <p>A plugin whose descriptor is invalid, whose required dependency is missing or failed, or whose
 * {@code onLoad}/{@code onEnable} throws is marked {@link PluginState#FAILED} and the others carry
 * on. This mirrors Paper's behaviour of disabling a plugin that throws in {@code onEnable} ({@code
 * PaperPluginInstanceManager.enablePlugin}, Paper ver/1.21.4).
 */
public final class PluginRuntime {

    private final PluginHost host;
    private final ClassLoader pluginLayer;
    private final EventBus events;
    private final Scheduler scheduler;
    private final BooleanSupplier onMainThread;
    private final System.Logger logger;

    private final Map<String, LoadedPlugin> plugins =
            Collections.synchronizedMap(new LinkedHashMap<>());
    private final Map<String, PluginClassLoader> loaders = new ConcurrentHashMap<>();
    private final List<LoadedPlugin> loadOrder = new ArrayList<>();
    // Owner of runtime housekeeping tasks. Not a plugin boundary: a tripped plugin must still be
    // disabled, and its own boundary skips every task it owns.
    private final FailureBoundary system;
    // What the server provides under plugin names (ADR-021); set before loadAll.
    private volatile List<BuiltIn> builtIns = List.of();
    // Resolves plugin.yml libraries (ADR-026); null when the binding offers none.
    private volatile PluginLibraries libraries;

    /**
     * @param host the binding
     * @param pluginLayer parent of every plugin class loader
     * @param events the shared event bus
     * @param scheduler the shared scheduler
     * @param onMainThread whether the calling thread is the server thread
     * @param logger log sink
     */
    public PluginRuntime(
            PluginHost host,
            ClassLoader pluginLayer,
            EventBus events,
            Scheduler scheduler,
            BooleanSupplier onMainThread,
            System.Logger logger) {
        this.host = host;
        this.pluginLayer = pluginLayer;
        this.events = events;
        this.scheduler = scheduler;
        this.onMainThread = onMainThread;
        this.logger = logger;
        this.system = FailureBoundary.withDefaults("eris-runtime", logger, b -> {});
    }

    /** Declares what the server provides itself; call before {@link #loadAll}. */
    public void builtIns(List<BuiltIn> builtIns) {
        this.builtIns = List.copyOf(builtIns);
    }

    /**
     * Sets what resolves the {@code libraries:} of {@code plugin.yml} (ADR-026); call before {@link
     * #loadAll}. Without one, a plugin that declares libraries fails to load.
     */
    public void libraries(PluginLibraries libraries) {
        this.libraries = libraries;
    }

    private boolean builtIn(String name) {
        for (BuiltIn builtIn : builtIns) {
            if (builtIn.name().equals(name)) {
                return true;
            }
        }
        return false;
    }

    /** All known plugins in load order, including failed ones. */
    public List<LoadedPlugin> plugins() {
        synchronized (plugins) {
            return List.copyOf(plugins.values());
        }
    }

    public Optional<LoadedPlugin> plugin(String name) {
        return Optional.ofNullable(plugins.get(name));
    }

    /**
     * Reads every {@code *.jar} in {@code directory}, plans the order, then creates class loaders,
     * constructs plugins and runs their load hooks. Nothing is enabled yet.
     */
    public List<LoadedPlugin> loadAll(Path directory) throws IOException {
        Map<String, Path> jars = new LinkedHashMap<>();
        List<PluginDescriptor> descriptors = new ArrayList<>();
        List<Path> candidates = new ArrayList<>();
        if (Files.isDirectory(directory)) {
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(directory, "*.jar")) {
                stream.forEach(candidates::add);
            }
        }
        Collections.sort(candidates);
        for (Path jar : candidates) {
            try {
                PluginDescriptor descriptor = DescriptorParser.readJar(jar, host.yaml());
                BuiltIn refused = refusedBy(descriptor);
                if (refused != null) {
                    logger.log(System.Logger.Level.INFO, refused.refusal());
                    continue;
                }
                if (jars.putIfAbsent(descriptor.name(), jar) == null) {
                    descriptors.add(descriptor);
                } else {
                    logger.log(
                            System.Logger.Level.ERROR,
                            "Ambiguous plugin name "
                                    + descriptor.name()
                                    + " in "
                                    + jar.getFileName());
                }
            } catch (DescriptorException e) {
                logger.log(
                        System.Logger.Level.ERROR,
                        "Invalid plugin " + jar.getFileName() + ": " + e.getMessage(),
                        e.getCause());
            }
        }

        LoadPlan plan =
                DependencyGraph.plan(
                        descriptors,
                        builtIns.stream().map(BuiltIn::name).collect(Collectors.toSet()));
        plan.rejected()
                .forEach((name, reason) ->
                        logger.log(
                                System.Logger.Level.ERROR,
                                "Cannot load plugin " + name + ": " + reason));

        List<LoadedPlugin> loaded = new ArrayList<>();
        for (PluginDescriptor descriptor : plan.order()) {
            LoadedPlugin plugin = create(descriptor, jars.get(descriptor.name()), directory);
            plugins.put(plugin.name(), plugin);
            loadOrder.add(plugin);
            if (load(plugin)) {
                loaded.add(plugin);
            }
        }
        return loaded;
    }

    /** Enables every loaded plugin in order, skipping plugins whose required dependency failed. */
    public void enableAll() {
        enableStage(LoadStage.STARTUP);
        enableStage(LoadStage.POSTWORLD);
    }

    /**
     * Enables the loaded plugins of one stage, in load order. A plugin is a {@code STARTUP} plugin
     * when it says {@code load: STARTUP}, and also when a {@code STARTUP} plugin depends on it
     * (hard or soft, loaded before it): the dependency is promoted so it is enabled first rather
     * than the dependent failing, and the promotion is logged. A plugin enabled at {@code STARTUP}
     * sees no world in {@code onEnable}: {@code Bukkit.getWorlds()} is empty then.
     */
    public void enableStage(LoadStage stage) {
        Set<String> startup = startupPlugins();
        for (LoadedPlugin plugin : new ArrayList<>(loadOrder)) {
            boolean isStartup = startup.contains(plugin.name());
            if (plugin.state() == PluginState.LOADED && isStartup == (stage == LoadStage.STARTUP)) {
                enable(plugin);
            }
        }
    }

    private Set<String> startupPlugins() {
        Set<String> startup = new java.util.HashSet<>();
        for (LoadedPlugin plugin : loadOrder) {
            if (plugin.descriptor().loadStage() == LoadStage.STARTUP) {
                startup.add(plugin.name());
            }
        }
        boolean changed = true;
        while (changed) {
            changed = false;
            for (LoadedPlugin plugin : loadOrder) {
                if (!startup.contains(plugin.name())) {
                    continue;
                }
                for (PluginDependency dependency : plugin.descriptor().dependencies()) {
                    if (dependency.load() == dev.brms.eris.plugin.descriptor.LoadOrder.AFTER
                            || dependency.load()
                                    == dev.brms.eris.plugin.descriptor.LoadOrder.OMIT) {
                        continue;
                    }
                    LoadedPlugin other = plugins.get(dependency.name());
                    if (other == null) {
                        other = providerOf(dependency.name());
                    }
                    if (other != null && startup.add(other.name())) {
                        logger.log(
                                System.Logger.Level.INFO,
                                "Plugin "
                                        + other.name()
                                        + " is enabled at STARTUP because "
                                        + plugin.name()
                                        + " (load: STARTUP) depends on it");
                        changed = true;
                    }
                }
            }
        }
        return startup;
    }

    /** Enables one loaded plugin. Failures are contained and recorded. */
    public boolean enable(LoadedPlugin plugin) {
        if (plugin.state() != PluginState.LOADED) {
            return false;
        }
        for (PluginDependency dependency : plugin.descriptor().dependencies()) {
            if (!mustBeReady(dependency)) {
                continue;
            }
            if (builtIn(dependency.name())) {
                continue;
            }
            LoadedPlugin other = plugins.get(dependency.name());
            if (other == null) {
                other = providerOf(dependency.name());
            }
            if (other == null || other.state() != PluginState.ENABLED) {
                fail(plugin, "required dependency " + dependency.name() + " is not enabled");
                return false;
            }
        }
        boolean ok = plugin.boundary().lifecycle("onEnable", () -> plugin.instance().enable());
        if (!ok) {
            logger.log(
                    System.Logger.Level.ERROR,
                    "Error occurred while enabling " + plugin.name() + "; disabling it");
            cleanup(plugin);
            fail(plugin, "onEnable threw");
            return false;
        }
        plugin.state(PluginState.ENABLED);
        return true;
    }

    /** Disables every enabled plugin, dependents first. */
    public void disableAll() {
        List<LoadedPlugin> reversed = new ArrayList<>(loadOrder);
        Collections.reverse(reversed);
        for (LoadedPlugin plugin : reversed) {
            disable(plugin, "server shutdown");
        }
    }

    /** Disables one plugin and releases everything registered for it. Idempotent. */
    public void disable(LoadedPlugin plugin, String reason) {
        if (plugin.state() != PluginState.ENABLED) {
            return;
        }
        logger.log(System.Logger.Level.INFO, "Disabling " + plugin.name() + " (" + reason + ")");
        cleanup(plugin);
        plugin.state(PluginState.DISABLED);
    }

    private LoadedPlugin create(PluginDescriptor descriptor, Path jar, Path directory) {
        Path data = directory.resolve(descriptor.name());
        // Declared before it exists so the trip callback can refer to the plugin.
        LoadedPlugin[] self = new LoadedPlugin[1];
        FailureBoundary boundary =
                FailureBoundary.withDefaults(
                        descriptor.name(),
                        logger,
                        tripped -> {
                            if (onMainThread.getAsBoolean()) {
                                disable(self[0], "too many failures");
                            } else {
                                scheduler.runTask(
                                        system, () -> disable(self[0], "too many failures"));
                            }
                        });
        boundary.contextLoader(pluginLayer);
        self[0] = new LoadedPlugin(descriptor, jar, data, boundary);
        return self[0];
    }

    private boolean load(LoadedPlugin plugin) {
        for (PluginDependency dependency : plugin.descriptor().dependencies()) {
            if (mustBeReady(dependency) && !builtIn(dependency.name())) {
                LoadedPlugin other = plugins.get(dependency.name());
                if (other == null) {
                    other = providerOf(dependency.name());
                }
                if (other == null || other.state() == PluginState.FAILED) {
                    fail(plugin, "required dependency " + dependency.name() + " failed to load");
                    return false;
                }
            }
        }
        try {
            PluginClassLoader loader = host.createClassLoader(plugin, pluginLayer, loaders::get);
            plugin.classLoader(loader);
            loader.libraries(openLibraries(plugin));
            // Paper: a plugin.yml (legacy) plugin joins the SpigotPluginClassLoaderGroup, which
            // falls back to every loaded plugin's classes; a paper-plugin.yml plugin gets a loader
            // group of its declared dependencies only (ConfiguredPluginClassLoader), so it keeps
            // the strict rule of ADR-007.
            if (plugin.descriptor().format()
                    == dev.brms.eris.plugin.descriptor.DescriptorFormat.BUKKIT) {
                loader.globalGroup(loaders::values);
            }
            loaders.put(plugin.name(), loader);
            plugin.instance(host.instantiate(plugin));
        } catch (Throwable t) {
            logger.log(
                    System.Logger.Level.ERROR,
                    "Could not load plugin " + plugin.name() + ": " + t,
                    t);
            fail(plugin, "construction failed: " + t);
            return false;
        }
        if (!plugin.boundary().lifecycle("onLoad", () -> plugin.instance().load())) {
            fail(plugin, "onLoad threw");
            return false;
        }
        return true;
    }

    /**
     * The libraries of {@code plugin} as one class loader, or null when it has none (no loader
     * object, no log line, zero cost). Order and log lines follow Paper's {@code LibraryLoader}:
     * the jars the plugin's own loader class adds come first, then the resolved {@code libraries:};
     * a {@code plugin.yml} plugin logs the count it declared and each jar it got.
     */
    private LibraryClassLoader openLibraries(LoadedPlugin plugin) throws Exception {
        PluginDescriptor descriptor = plugin.descriptor();
        boolean hasLoaderClass = !descriptor.loader().isEmpty();
        List<String> declared = descriptor.libraries();
        if (!hasLoaderClass && declared.isEmpty()) {
            return null;
        }
        boolean legacy =
                descriptor.format() == dev.brms.eris.plugin.descriptor.DescriptorFormat.BUKKIT;
        String label = descriptor.prefix().isEmpty() ? descriptor.name() : descriptor.prefix();
        if (legacy) {
            logger.log(
                    System.Logger.Level.INFO,
                    "[" + label + "] Loading " + declared.size() + " libraries... please wait");
        }
        List<Path> jars = new ArrayList<>(host.classpathLibraries(plugin));
        if (!declared.isEmpty()) {
            PluginLibraries resolver = libraries;
            if (resolver == null) {
                throw new IllegalStateException(
                        "Error resolving libraries: this server has no library resolver");
            }
            jars.addAll(resolver.resolve(plugin.name(), declared, List.<LibraryRepository>of()));
        }
        if (legacy) {
            for (Path jar : jars) {
                logger.log(System.Logger.Level.INFO, "[" + label + "] Loaded library " + jar);
            }
        }
        return new LibraryClassLoader(plugin.name(), jars, pluginLayer);
    }

    /**
     * Only a required dependency that loads before this plugin has to be ready first. Presence of
     * the others (OMIT, AFTER) was already checked by {@link DependencyGraph}, and they impose no
     * order, so their state at this point proves nothing.
     */
    private static boolean mustBeReady(PluginDependency dependency) {
        return dependency.required() && dependency.load() == LoadOrder.BEFORE;
    }

    private BuiltIn refusedBy(PluginDescriptor descriptor) {
        for (BuiltIn builtIn : builtIns) {
            if (builtIn.name().equals(descriptor.name())
                    && builtIn.refusedMain().equals(descriptor.main())) {
                return builtIn;
            }
        }
        return null;
    }

    private LoadedPlugin providerOf(String name) {
        synchronized (plugins) {
            for (LoadedPlugin candidate : plugins.values()) {
                if (candidate.descriptor().provides().contains(name)) {
                    return candidate;
                }
            }
        }
        return null;
    }

    /** Runs onDisable and removes listeners, tasks and the class loader. */
    private void cleanup(LoadedPlugin plugin) {
        PluginInstance instance = plugin.instance();
        if (instance != null) {
            plugin.boundary().lifecycle("onDisable", instance::disable);
        }
        plugin.boundary().retire();
        events.unregisterAll(plugin.boundary());
        scheduler.cancelAll(plugin.boundary());
        closeLoader(plugin);
    }

    private void closeLoader(LoadedPlugin plugin) {
        PluginClassLoader loader = plugin.classLoader();
        if (loader != null) {
            loaders.remove(plugin.name(), loader);
            try {
                loader.close();
            } catch (IOException e) {
                logger.log(
                        System.Logger.Level.WARNING,
                        "Could not close the class loader of " + plugin.name(),
                        e);
            }
        }
    }

    private void fail(LoadedPlugin plugin, String reason) {
        plugin.fail(reason);
        logger.log(System.Logger.Level.ERROR, "Plugin " + plugin.name() + " failed: " + reason);
        // A plugin that failed after loading must not leave its commands live (they are registered
        // at load, as Bukkit does).
        PluginInstance instance = plugin.instance();
        if (instance != null) {
            plugin.boundary().lifecycle("discard", instance::discard);
        }
        closeLoader(plugin);
    }
}

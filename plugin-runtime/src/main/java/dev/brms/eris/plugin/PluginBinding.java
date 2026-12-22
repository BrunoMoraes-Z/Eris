// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin;

import dev.brms.eris.bridge.GameBridge;
import dev.brms.eris.plugin.compat.CompatDecisions;
import dev.brms.eris.plugin.compat.CompatSettings;
import dev.brms.eris.plugin.descriptor.LoadStage;
import dev.brms.eris.plugin.loader.LibraryConfig;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * The service the plugin layer provides to the platform (ADR-007). The platform discovers it with
 * {@code ServiceLoader.load(PluginBinding.class, layerLoader)}: it never names a Paper class, and
 * the implementation (the Paper binding) lives in the plugin layer, outside the game layer.
 *
 * <p>Implementations are registered in {@code META-INF/services} and have a public no-argument
 * constructor that does nothing: construction must be cheap, all work happens in {@link #start}.
 */
public interface PluginBinding extends AutoCloseable {

    /**
     * The port that orders a configuration step behind the plugins' inbound packet hops (ADR-018
     * Amendment D), available once {@link #start} has run. Empty for a binding that has none; the
     * platform then treats the hold as unarmed.
     */
    default Optional<dev.brms.eris.bridge.ConfigurationOrderPort> configurationOrder() {
        return Optional.empty();
    }

    /**
     * The compatibility pass of ADR-036: decides, per plugin jar in {@code pluginsDirectory}, the
     * NMS grant and the Paper identity (lists, curated database, scan). Called before {@link
     * #start}, on a binding instance that is then discarded, and only when plugin jars exist and an
     * {@code *-auto} key is on. The default decides from the admin lists alone, so a binding that
     * does not know the pass behaves as before ADR-036.
     */
    default CompatDecisions compat(
            Path pluginsDirectory, CompatSettings settings, System.Logger logger) {
        return CompatDecisions.listsOnly(settings);
    }

    /**
     * As {@link #compat(Path, CompatSettings, System.Logger)}, knowing what the server provides
     * under plugin names, so that a refused plugin decides nothing (ADR-036 Amendment D).
     */
    default CompatDecisions compat(
            Path pluginsDirectory,
            CompatSettings settings,
            Set<BuiltIn> builtIns,
            System.Logger logger) {
        return compat(pluginsDirectory, settings, logger);
    }

    /**
     * Wires the binding to the game and runs the plugins found in {@code pluginsDirectory}:
     * discovery, load, then enable in dependency order. Called on the server main thread. A plugin
     * that fails is contained and recorded; only a failure of the binding itself throws.
     *
     * @param bridge the game contract
     * @param pluginLayer the plugin-layer loader (the parent of every plugin loader)
     * @param pluginsDirectory the directory scanned for plugin jars
     * @param logger log sink
     */
    void start(
            GameBridge bridge, ClassLoader pluginLayer, Path pluginsDirectory, System.Logger logger)
            throws IOException;

    /**
     * Like {@link #start(GameBridge, ClassLoader, Path, System.Logger)}, with the CraftBukkit
     * facade active (ADR-012). The default ignores {@code nms}, so a binding without a facade keeps
     * working.
     *
     * @param nms the facade loader, the live server handle and the grants
     */
    default void start(
            GameBridge bridge,
            ClassLoader pluginLayer,
            Path pluginsDirectory,
            System.Logger logger,
            NmsAccess nms)
            throws IOException {
        start(bridge, pluginLayer, pluginsDirectory, logger);
    }

    /**
     * Like {@link #start(GameBridge, ClassLoader, Path, System.Logger, NmsAccess)}, telling the
     * binding what the server provides under plugin names (ADR-021). The default ignores {@code
     * builtIns}, so a binding that does not know them keeps working.
     *
     * @param nms the facade access, or null when no plugin holds the NMS grant
     * @param builtIns what the game layer provides itself; empty for none
     */
    default void start(
            GameBridge bridge,
            ClassLoader pluginLayer,
            Path pluginsDirectory,
            System.Logger logger,
            NmsAccess nms,
            Set<BuiltIn> builtIns)
            throws IOException {
        if (nms == null) {
            start(bridge, pluginLayer, pluginsDirectory, logger);
        } else {
            start(bridge, pluginLayer, pluginsDirectory, logger, nms);
        }
    }

    /**
     * Tells the binding how plugin libraries are resolved (ADR-026): where they are cached, the
     * mirror, the timeouts and the offline and plain-HTTP switches. Called before {@code start},
     * and only when plugins exist. The default ignores it, so a binding without library support
     * keeps working (a plugin that declares libraries then fails to load).
     *
     * @param config the operator's settings, or the defaults when {@code
     *     config/eris/libraries.toml} is absent
     */
    default void libraries(LibraryConfig config) {}

    /**
     * Enables the plugins {@link #start} loaded that belong to {@code stage}. The platform calls
     * {@code start} when the server is about to start, before any world exists, then {@code
     * enable(STARTUP)} at once and {@code enable(POSTWORLD)} once the worlds are loaded, as Paper
     * enables its plugins ({@code load: POSTWORLD} is the default): {@code Bukkit.getWorlds()} is
     * complete in a POSTWORLD {@code onEnable}, which plugins such as GriefPrevention read to
     * decide where they work, and empty in a STARTUP one. A binding that enables inside {@code
     * start} keeps the default and does nothing here.
     */
    default void enable(LoadStage stage) {}

    /**
     * Whether an enabled plugin manages permissions, asked once the server has started. The default
     * says no.
     */
    default boolean managesPermissions() {
        return false;
    }

    /** Every plugin the runtime knows about, in load order, including failed ones. */
    List<LoadedPlugin> plugins();

    /**
     * The process ends soon after {@link #close()}: called once by a dedicated server. A binding
     * may then leave in place what tasks still running at close need.
     */
    default void processEndsAfterClose() {}

    /**
     * Whether, after {@link #close()}, the plugin layer must stay open because plugin tasks are
     * still running in a process that is ending.
     */
    default boolean layerStillInUse() {
        return false;
    }

    /** Disables every plugin in reverse order and releases hooks and schedulers. Idempotent. */
    @Override
    void close();
}

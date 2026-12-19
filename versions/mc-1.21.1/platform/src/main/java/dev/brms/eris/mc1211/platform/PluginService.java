// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import dev.brms.eris.mc1211.platform.bridge.ErisGameBridge;
import dev.brms.eris.plugin.LoadedPlugin;
import dev.brms.eris.plugin.PluginBinding;
import dev.brms.eris.plugin.loader.LayerFiles;
import dev.brms.eris.plugin.loader.PluginLayerLoader;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.ServiceLoader;
import net.minecraft.server.MinecraftServer;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The plugin lifecycle (ARCHITECTURE 8.1). At {@code ServerAboutToStart}, when {@code <server>/
 * plugins} holds at least one jar, it extracts the embedded plugin layer, builds the layer loader,
 * finds the Paper binding by {@code ServiceLoader} and starts it; at {@code ServerStopping} it
 * disables the plugins in reverse order and releases everything.
 *
 * <p>With no plugin jar the whole thing is one directory check: nothing is extracted, created,
 * loaded or logged. This class never names a Paper class; the binding is reached only through
 * {@link PluginBinding}.
 */
public final class PluginService {

    private static final Logger LOGGER = LoggerFactory.getLogger("eris");
    private static final String LAYER_RESOURCE_ROOT = "/eris/plugin-layer/";
    private static final String LAYER_INDEX = "layer.sha256";

    private static volatile PluginService running;

    private final PluginLayerLoader layer;
    private final PluginBinding binding;
    private final ErisGameBridge bridge;

    private PluginService(PluginLayerLoader layer, PluginBinding binding, ErisGameBridge bridge) {
        this.layer = layer;
        this.binding = binding;
        this.bridge = bridge;
    }

    /** Whether plugins were started on this server. */
    public static boolean active() {
        return running != null;
    }

    /** The plugins in load order with their state; empty when none are running. */
    public static List<LoadedPlugin> plugins() {
        PluginService service = running;
        return service == null ? List.of() : service.binding.plugins();
    }

    /** The live game bridge, or {@code null} when plugins are not running (tests). */
    static ErisGameBridge bridge() {
        PluginService service = running;
        return service == null ? null : service.bridge;
    }

    /** The plugin layer loader, or {@code null} when plugins are not running. */
    public static ClassLoader layerLoader() {
        PluginService service = running;
        return service == null ? null : service.layer;
    }

    static void onAboutToStart(ServerAboutToStartEvent event) {
        MinecraftServer server = event.getServer();
        Path root = server.getServerDirectory();
        Path plugins = root.resolve("plugins");
        if (!hasJars(plugins)) {
            return;
        }
        try {
            running = start(server, root, plugins);
        } catch (Throwable t) {
            LOGGER.error(
                    "Eris could not start the plugin layer; the server runs without plugins", t);
        }
    }

    static void onStopping(ServerStoppingEvent event) {
        PluginService service = running;
        if (service != null) {
            running = null;
            service.stop();
        }
    }

    private static boolean hasJars(Path plugins) {
        if (!Files.isDirectory(plugins)) {
            return false;
        }
        try (DirectoryStream<Path> jars = Files.newDirectoryStream(plugins, "*.jar")) {
            return jars.iterator().hasNext();
        } catch (IOException e) {
            LOGGER.warn("Eris could not read the plugins directory {}", plugins, e);
            return false;
        }
    }

    private static PluginService start(MinecraftServer server, Path root, Path plugins)
            throws IOException {
        List<Path> jars =
                LayerFiles.extract(
                        PluginService::openLayerResource,
                        LAYER_INDEX,
                        root.resolve(".eris").resolve("runtime").resolve("plugin-layer"));
        PluginLayerLoader layer = new PluginLayerLoader(jars, PluginService.class.getClassLoader());
        // The binding is Eris code outside every plugin's failure boundary (which installs the
        // layer
        // loader only around calls into plugin code), and the Paper API initialises through
        // ServiceLoader, so the context loader is set here as well; restored in `finally`.
        Thread thread = Thread.currentThread();
        ClassLoader previous = thread.getContextClassLoader();
        thread.setContextClassLoader(layer);
        ErisGameBridge bridge = null;
        PluginBinding binding = null;
        try {
            binding =
                    ServiceLoader.load(PluginBinding.class, layer)
                            .findFirst()
                            .orElseThrow(
                                    () -> new IOException("The plugin layer has no PluginBinding"));
            System.Logger logger = new Slf4jSystemLogger("eris");
            bridge = new ErisGameBridge(server, logger);
            binding.start(bridge, layer, plugins, logger);
            PluginService service = new PluginService(layer, binding, bridge);
            int enabled = 0;
            List<LoadedPlugin> all = binding.plugins();
            for (LoadedPlugin plugin : all) {
                if (plugin.state() == dev.brms.eris.plugin.PluginState.ENABLED) {
                    enabled++;
                }
            }
            LOGGER.info("Eris enabled {} of {} plugin(s)", enabled, all.size());
            return service;
        } catch (Throwable t) {
            release(binding, bridge, layer);
            throw t;
        } finally {
            thread.setContextClassLoader(previous);
        }
    }

    private void stop() {
        Thread thread = Thread.currentThread();
        ClassLoader previous = thread.getContextClassLoader();
        thread.setContextClassLoader(layer);
        try {
            release(binding, bridge, layer);
        } finally {
            thread.setContextClassLoader(previous);
        }
    }

    private static void release(
            PluginBinding binding, ErisGameBridge bridge, PluginLayerLoader layer) {
        try {
            if (binding != null) {
                binding.close();
            }
        } catch (Throwable t) {
            LOGGER.error("Eris failed to disable the plugins cleanly", t);
        }
        if (bridge != null) {
            bridge.close();
        }
        try {
            layer.close();
        } catch (IOException e) {
            LOGGER.warn("Eris could not close the plugin layer", e);
        }
    }

    private static InputStream openLayerResource(String name) throws IOException {
        InputStream in = PluginService.class.getResourceAsStream(LAYER_RESOURCE_ROOT + name);
        if (in == null) {
            throw new IOException(
                    "The Eris platform jar has no embedded plugin layer file " + name);
        }
        return in;
    }
}

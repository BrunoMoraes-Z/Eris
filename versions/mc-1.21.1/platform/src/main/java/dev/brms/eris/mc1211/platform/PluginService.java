// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import dev.brms.eris.mc1211.platform.bridge.ErisGameBridge;
import dev.brms.eris.plugin.LoadedPlugin;
import dev.brms.eris.plugin.NmsAccess;
import dev.brms.eris.plugin.PluginBinding;
import dev.brms.eris.plugin.loader.FacadeLoader;
import dev.brms.eris.plugin.loader.LayerFiles;
import dev.brms.eris.plugin.loader.NmsGrants;
import dev.brms.eris.plugin.loader.ParentPolicy;
import dev.brms.eris.plugin.loader.PluginLayerLoader;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.ServiceLoader;
import java.util.concurrent.atomic.AtomicReference;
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
    private static final String FACADE_RESOURCE_ROOT = "/eris/craftbukkit/";
    private static final String FACADE_INDEX = "facade.sha256";

    /** The admin allow-list of plugins that may see Minecraft (ADR-013). */
    private static final String GRANTS_FILE = "nms-plugins.txt";

    private static volatile PluginService running;

    private final PluginLayerLoader layer;
    private final FacadeLoader facade;
    private final PluginBinding binding;
    private final ErisGameBridge bridge;

    private PluginService(
            PluginLayerLoader layer,
            FacadeLoader facade,
            PluginBinding binding,
            ErisGameBridge bridge) {
        this.layer = layer;
        this.facade = facade;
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
        ClassLoader gameLayer = PluginService.class.getClassLoader();
        // The CraftBukkit facade exists only when the admin granted at least one plugin NMS access
        // (ADR-012, ADR-013): without grants nothing below is extracted, loaded or logged.
        NmsGrants grants =
                NmsGrants.load(root.resolve("config").resolve("eris").resolve(GRANTS_FILE));
        AtomicReference<ParentPolicy.Overlay> facadeOverlay = new AtomicReference<>();
        ParentPolicy policy = ParentPolicy.standard();
        if (!grants.isEmpty()) {
            // One copy of Guava, Gson, fastutil, Brigadier and JOML for the Paper API and
            // Minecraft.
            policy =
                    policy.withShared(ParentPolicy.GAME_LIBRARY_PREFIXES)
                            .withOverlays(
                                    name -> grants.granted(name) ? facadeOverlay.get() : null);
        }
        PluginLayerLoader layer = new PluginLayerLoader(jars, gameLayer, policy);
        FacadeLoader facade = null;
        NmsAccess nms = null;
        if (!grants.isEmpty()) {
            try {
                List<Path> facadeJars =
                        LayerFiles.extract(
                                PluginService::openFacadeResource,
                                FACADE_INDEX,
                                root.resolve(".eris").resolve("runtime").resolve("craftbukkit"));
                facade = new FacadeLoader(facadeJars, layer, gameLayer);
                facadeOverlay.set(facade.overlay());
                nms = new NmsAccess(facade, server, grants);
            } catch (Throwable t) {
                release(null, null, layer, facade);
                throw t;
            }
        }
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
            if (nms == null) {
                binding.start(bridge, layer, plugins, logger);
            } else {
                binding.start(bridge, layer, plugins, logger, nms);
            }
            PluginService service = new PluginService(layer, facade, binding, bridge);
            int enabled = 0;
            List<LoadedPlugin> all = binding.plugins();
            for (LoadedPlugin plugin : all) {
                if (nms != null && grants.granted(plugin.name())) {
                    LOGGER.info(
                            "Eris granted plugin {} access to Minecraft and the CraftBukkit facade"
                                    + " ({})",
                            plugin.name(),
                            "config/eris/" + GRANTS_FILE);
                }
                if (plugin.state() == dev.brms.eris.plugin.PluginState.ENABLED) {
                    enabled++;
                }
            }
            LOGGER.info("Eris enabled {} of {} plugin(s)", enabled, all.size());
            return service;
        } catch (Throwable t) {
            release(binding, bridge, layer, facade);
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
            release(binding, bridge, layer, facade);
        } finally {
            thread.setContextClassLoader(previous);
        }
    }

    private static void release(
            PluginBinding binding,
            ErisGameBridge bridge,
            PluginLayerLoader layer,
            FacadeLoader facade) {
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
            if (facade != null) {
                facade.close();
            }
            layer.close();
        } catch (IOException e) {
            LOGGER.warn("Eris could not close the plugin layer", e);
        }
    }

    private static InputStream openFacadeResource(String name) throws IOException {
        InputStream in = PluginService.class.getResourceAsStream(FACADE_RESOURCE_ROOT + name);
        if (in == null) {
            throw new IOException(
                    "The Eris platform jar has no embedded CraftBukkit facade file " + name);
        }
        return in;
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

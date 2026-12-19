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
import net.minecraft.server.dedicated.DedicatedServer;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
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
    // Set once plugins were started on this JVM; unlike `running` it survives ServerStopping.
    private static volatile boolean ran;
    private static final long LINGER_GRACE_MILLIS = 3000;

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
    public static ErisGameBridge bridge() {
        PluginService service = running;
        return service == null ? null : service.bridge;
    }

    /** The plugin layer loader, or {@code null} when plugins are not running. */
    public static ClassLoader layerLoader() {
        PluginService service = running;
        return service == null ? null : service.layer;
    }

    static void onAboutToStart(ServerAboutToStartEvent event) {
        ran = false; // per server instance: a flag left by an earlier server never leaks into
        // this one
        MinecraftServer server = event.getServer();
        Path root = server.getServerDirectory();
        Path plugins = root.resolve("plugins");
        if (!hasJars(plugins)) {
            return;
        }
        try {
            running = start(server, root, plugins);
            ran = true;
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

    /**
     * After the server stopped, plugins can leave a live non-daemon thread behind (a metrics timer
     * is the usual one), which keeps the JVM running after {@code /stop}. Paper ends the JVM with
     * {@code System.exit} at the end of {@code DedicatedServer.onServerExit} (verified in Paper's
     * {@code DedicatedServer} patch); Eris does the same, but only when plugins ran and only when
     * such a thread really remains, so a server without plugins is untouched.
     *
     * <p>{@code System.exit} must not be called from the server thread: {@code net.minecraft.server
     * .Main} registers a "Server Shutdown Thread" hook that calls {@code halt(true)}, which joins
     * the server thread, so exiting from that thread would deadlock against its own hook (Paper
     * guards the same case with {@code hasFullyShutdown}). A daemon thread waits for the server
     * thread to end, gives the JVM a grace period to exit by itself and then exits. Only the
     * dedicated server: tests and integrated servers own their exit code.
     *
     * <p>Priority: {@code EventPriority.LOWEST} runs last (verified in the sources of NeoForge's
     * event bus 8.0.5: "HIGHEST, //First to execute ... LOWEST; //Last to execute"), so every other
     * listener of the stop has run. The watchdog also waits for the server thread itself, so a
     * later LOWEST listener of another mod is not a problem either.
     *
     * <p>Exit code: always 0, on purpose. The server cannot tell us how it stopped: {@code
     * MinecraftServer.onServerCrash} is an empty method on the dedicated server, NeoForge keeps the
     * crash state in private statics, and a Mixin only for this would be out of proportion.
     * Official NeoForge also ends the JVM with 0 after a crash of the server thread (the crash
     * report is the signal), so 0 is the official behaviour, not a loss. Paper's 70 comes from its
     * own watchdog and is not reproduced.
     */
    static void onStopped(ServerStoppedEvent event) {
        if (!ran || !(event.getServer() instanceof DedicatedServer)) {
            return;
        }
        ran = false;
        Thread serverThread = Thread.currentThread();
        Thread watchdog = new Thread(() -> exitIfPluginThreadsLinger(serverThread), "Eris exit");
        watchdog.setDaemon(true);
        watchdog.start();
    }

    private static void exitIfPluginThreadsLinger(Thread serverThread) {
        try {
            serverThread.join();
            long deadline = System.nanoTime() + LINGER_GRACE_MILLIS * 1_000_000L;
            List<String> lingering = lingeringThreads();
            while (!lingering.isEmpty() && System.nanoTime() < deadline) {
                Thread.sleep(100);
                lingering = lingeringThreads();
            }
            if (!lingering.isEmpty()) {
                LOGGER.info(
                        "Eris is ending the JVM: non-daemon threads {} are still running after"
                                + " shutdown (Paper does the same)",
                        lingering);
                System.exit(0);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Live non-daemon threads that are not part of the JVM exit itself. */
    private static List<String> lingeringThreads() {
        List<String> names = new java.util.ArrayList<>();
        for (Thread thread : Thread.getAllStackTraces().keySet()) {
            String name = thread.getName();
            if (thread.isAlive()
                    && !thread.isDaemon()
                    && thread != Thread.currentThread()
                    && !name.equals("DestroyJavaVM")
                    && !name.equals("Server Shutdown Thread")) {
                names.add(name);
            }
        }
        java.util.Collections.sort(names);
        return names;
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

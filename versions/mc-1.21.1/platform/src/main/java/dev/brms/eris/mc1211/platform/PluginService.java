// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import dev.brms.eris.mc1211.platform.bridge.ErisGameBridge;
import dev.brms.eris.mc1211.platform.bridge.KickDelivery;
import dev.brms.eris.mc1211.platform.bridge.VetoSettings;
import dev.brms.eris.mc1211.platform.bridge.WorldSettings;
import dev.brms.eris.meta.config.ErisConfigFile;
import dev.brms.eris.meta.config.PluginGrantSettings;
import dev.brms.eris.plugin.BuiltIn;
import dev.brms.eris.plugin.LoadedPlugin;
import dev.brms.eris.plugin.NmsAccess;
import dev.brms.eris.plugin.PluginBinding;
import dev.brms.eris.plugin.compat.CompatDecisions;
import dev.brms.eris.plugin.compat.CompatSettings;
import dev.brms.eris.plugin.compat.NewerJavaSupport;
import dev.brms.eris.plugin.descriptor.LoadStage;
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
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedServer;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.server.permission.PermissionAPI;
import net.neoforged.neoforge.server.permission.handler.DefaultPermissionHandler;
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
    private static final String GRANTS_SOURCE = "[plugins] nms-plugins of eris.toml";

    private static final String IDENTITY_SOURCE = "[plugins] paper-identity of eris.toml";

    private static volatile PluginService running;
    // Set once plugins were started on this JVM; unlike `running` it survives ServerStopping.
    private static volatile boolean ran;
    private static final long LINGER_GRACE_MILLIS = 3000;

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
        PlatformHooks.STOP_LOOP.setActive(false);
        PlatformHooks.DOMESTICATION.setActive(false);
        PlatformHooks.CRAFT_REMAINDER.setActive(false);
        KickDelivery.starting();
        ran = false; // per server instance: a flag left by an earlier server never leaks into
        // this one
        NegotiationGuard.disarm(); // nor the armed flag (ADR-018 E.3)
        MinecraftServer server = event.getServer();
        Path root = server.getServerDirectory();
        Path plugins = root.resolve("plugins");
        if (server instanceof DedicatedServer) {
            createPluginsDirectory(plugins);
        }
        if (!hasJars(plugins)) {
            return;
        }
        startOrDisarm(() -> {
            running = start(server, root, plugins);
            ran = true;
            PlatformHooks.STOP_LOOP.setActive(true);
            return null;
        });
        // On while the plugins were enabling; off again if the start failed.
        if (running == null) {
            PlatformHooks.DOMESTICATION.setActive(false);
            PlatformHooks.CRAFT_REMAINDER.setActive(false);
        }
    }

    /** A failed start leaves nothing armed, whatever it had armed before it failed. */
    static void startOrDisarm(Callable<Void> start) {
        try {
            start.call();
        } catch (Throwable t) {
            NegotiationGuard.disarm();
            LOGGER.error(
                    "Eris could not start the plugin layer; the server runs without plugins", t);
        }
    }

    /** Enables one stage and arms for what it enabled, also when it failed part-way (E.3). */
    static void enableAndArm(PluginBinding binding, LoadStage stage) {
        try {
            binding.enable(stage);
        } finally {
            NegotiationGuard.recompute();
        }
    }

    /**
     * {@code ServerStartingEvent}: the worlds are loaded, so the plugins loaded at {@code
     * ServerAboutToStartEvent} are enabled now, as Paper enables its default {@code POSTWORLD}
     * plugins after the worlds (verified with a real GriefPrevention, which enables claims per
     * world found at enable).
     */
    static void onStarting(net.neoforged.neoforge.event.server.ServerStartingEvent event) {
        PluginService service = running;
        if (service == null) {
            return;
        }
        Thread thread = Thread.currentThread();
        ClassLoader previous = thread.getContextClassLoader();
        thread.setContextClassLoader(service.layer);
        try {
            enableAndArm(service.binding, LoadStage.POSTWORLD);
            int enabled = 0;
            List<LoadedPlugin> all = service.binding.plugins();
            for (LoadedPlugin plugin : all) {
                if (plugin.state() == dev.brms.eris.plugin.PluginState.ENABLED) {
                    enabled++;
                }
            }
            LOGGER.info("Eris enabled {} of {} plugin(s)", enabled, all.size());
        } catch (Throwable t) {
            LOGGER.error("Eris could not enable the plugins", t);
        } finally {
            thread.setContextClassLoader(previous);
        }
    }

    /**
     * Once the server has started: a permission plugin next to NeoForge's default permission
     * handler does not reach the mods that ask through NeoForge's {@code PermissionAPI} (ADR-014,
     * Amendment D.8), so one INFO line says so and names the setting. Silent without plugins, with
     * no permission plugin and with any other handler.
     */
    static void onStarted(net.neoforged.neoforge.event.server.ServerStartedEvent event) {
        PluginService service = running;
        if (service == null
                || !service.binding.managesPermissions()
                || !DefaultPermissionHandler.IDENTIFIER.equals(
                        PermissionAPI.getActivePermissionHandler())) {
            return;
        }
        LOGGER.info(
                "A permission plugin is installed while NeoForge's default permission handler is"
                        + " active: mods that ask through NeoForge's PermissionAPI are not covered"
                        + " by it. To cover them, set permissionHandler = \"eris:bridge\" in"
                        + " config/neoforge-server.toml");
    }

    static void onStopping(ServerStoppingEvent event) {
        NegotiationGuard.disarm();
        PluginService service = running;
        if (service != null) {
            try {
                KickDelivery.stopping(event.getServer());
            } finally {
                // Whatever happened there, the plugins are disabled and save their data.
                running = null;
                service.stop();
            }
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
        stopped(event, running);
    }

    /**
     * {@link #onStopped} with the service to release as a parameter, {@code null} for none. A test
     * on a live server passes {@code null}: closing the bridge's reads cannot be undone.
     */
    static void stopped(ServerStoppedEvent event, PluginService service) {
        PlatformHooks.STOP_LOOP.setActive(false);
        PlatformHooks.DOMESTICATION.setActive(false);
        PlatformHooks.CRAFT_REMAINDER.setActive(false);
        NegotiationGuard.disarm(); // a crash skips ServerStoppingEvent
        if (service != null) {
            service.bridge.stopAsyncReads(); // the same: releases the readers of a crashed server
        }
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

    /**
     * Creates an empty {@code plugins} directory on a dedicated server when it is missing, as Paper
     * does on its first start, so the owner can see where plugin jars go. Nothing else changes: an
     * empty directory still means no plugin layer. A failure is ignored (the directory is only a
     * convenience).
     */
    private static void createPluginsDirectory(Path plugins) {
        if (Files.isDirectory(plugins)) {
            return;
        }
        try {
            Files.createDirectories(plugins);
        } catch (IOException | RuntimeException ignored) {
            // Read-only server directory or a file named "plugins": the server runs without
            // plugins.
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

    /** The spark profiler as seen by plugins (ADR-021); the log line follows Paper's wording. */
    private static final BuiltIn SPARK =
            new BuiltIn(
                    "spark",
                    "me.lucko.spark.bukkit.BukkitSparkPlugin",
                    "The spark plugin will not be loaded as this server bundles the spark"
                            + " profiler.",
                    List.of("me.lucko.spark.api."));

    private static boolean sparkLoaded() {
        ModList mods = ModList.get();
        return mods != null && mods.isLoaded("spark");
    }

    /** Whether the negotiation guard is armed: only a full NMS grant reaches the pipeline. */
    static boolean guardNeeded(NmsGrants grants) {
        return !grants.isEmpty();
    }

    /**
     * The six {@code [plugins]} keys of ADR-036; an absent file gives the defaults, an unreadable
     * one turns the automatic modes off.
     */
    private static CompatSettings compatSettings(Path root) {
        PluginGrantSettings keys =
                PluginGrantSettings.load(root.resolve(ErisConfigFile.FILE_NAME), LOGGER::warn);
        return new CompatSettings(
                keys.nmsAuto(),
                NmsGrants.parse(keys.nmsPlugins()),
                NmsGrants.parse(keys.nmsDeny()),
                keys.paperIdentityAuto(),
                NmsGrants.parse(keys.paperIdentity()),
                NmsGrants.parse(keys.paperIdentityDeny()));
    }

    /**
     * The ADR-036 pass runs in a throw-away loader over the layer jars, because the real layer's
     * policy (shared libraries, overlays) must be fixed before it exists and depends on the result.
     * It is skipped, and nothing is opened, when both auto keys are off.
     */
    private static CompatDecisions decideCompat(
            List<Path> layerJars,
            ClassLoader gameLayer,
            Path plugins,
            CompatSettings settings,
            Set<BuiltIn> builtIns,
            System.Logger logger)
            throws IOException {
        if (!settings.anyAuto()) {
            return CompatDecisions.listsOnly(settings);
        }
        Thread thread = Thread.currentThread();
        ClassLoader previous = thread.getContextClassLoader();
        try (PluginLayerLoader scratch = new PluginLayerLoader(layerJars, gameLayer)) {
            thread.setContextClassLoader(scratch);
            return ServiceLoader.load(PluginBinding.class, scratch)
                    .findFirst()
                    .orElseThrow(() -> new IOException("The plugin layer has no PluginBinding"))
                    .compat(plugins, settings, builtIns, logger);
        } finally {
            thread.setContextClassLoader(previous);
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
        // The CraftBukkit facade exists only when at least one plugin holds a full or facade-only
        // grant, from the lists or from auto mode (ADR-012, ADR-013, ADR-036): without one nothing
        // below is extracted, loaded or logged.
        CompatSettings settings = compatSettings(root);
        System.Logger compatLogger = new Slf4jSystemLogger("eris");
        // A spark mod is the one instance, so the spark plugin is refused (ADR-021).
        Set<BuiltIn> builtIns = sparkLoaded() ? Set.of(SPARK) : Set.of();
        CompatDecisions decisions =
                decideCompat(jars, gameLayer, plugins, settings, builtIns, compatLogger);
        NmsGrants grants = decisions.nmsGrants();
        // Every decision source, and before any plugin class loads.
        NewerJavaSupport.prepare(grants.granted("ProtocolLib"), compatLogger);
        // ADR-036 item 5: plugins on the facade-only tier see the facade classes but not Minecraft.
        NmsGrants facadeOnly = decisions.facadeOnlyGrants();
        boolean facadeOn = !grants.isEmpty() || !facadeOnly.isEmpty();
        AtomicReference<ParentPolicy.Overlay> facadeOverlay = new AtomicReference<>();
        AtomicReference<ParentPolicy.Overlay> facadeOnlyOverlay = new AtomicReference<>();
        ParentPolicy policy = ParentPolicy.standard();
        // A spark mod (the bundled copy or the pack's own) is the one instance: its API is served
        // by the game layer, so SparkProvider is a single class, and the spark plugin is refused
        // (ADR-021, ADR-007 amendment). With no spark mod none of this applies.
        if (!builtIns.isEmpty()) {
            policy = policy.withShared(SPARK.sharedPrefixes());
        }
        if (facadeOn) {
            // One copy of Guava, Gson, fastutil, Brigadier and JOML for the Paper API and
            // Minecraft.
            policy =
                    policy.withShared(ParentPolicy.GAME_LIBRARY_PREFIXES)
                            .withOverlays(name ->
                                    grants.granted(name)
                                            ? facadeOverlay.get()
                                            : facadeOnly.granted(name)
                                                    ? facadeOnlyOverlay.get()
                                                    : null);
        }
        // ADR-035 item 2: the plugins listed in paper-identity are told the server is Paper (two
        // marker classes served by their own loader only). Matched like nms-plugins.
        if (decisions.anyIdentity()) {
            policy = policy.withPaperIdentity(decisions::identity);
        }
        // ADR-035 Amendment E: org.spigotmc.SpigotConfig, for the plugins whose decision says so.
        if (decisions.anySpigotConfig()) {
            policy = policy.withSpigotConfig(decisions::spigotConfig);
        }
        PluginLayerLoader layer = new PluginLayerLoader(jars, gameLayer, policy);
        FacadeLoader facade = null;
        NmsAccess nms = null;
        if (facadeOn) {
            // ADR-036 item 8 (default A): grant anyway, and name the plugins the facade may break.
            List<String> affected = decisions.facadeAffected();
            LOGGER.warn(
                    "The CraftBukkit facade is on (granted: {}): plugins see CraftBukkit entity"
                            + " classes that forward to the Eris entities{}",
                    Stream.concat(
                                    decisions.nmsNames().stream(),
                                    decisions.facadeOnlyNames().stream()
                                            .map(n -> n + " (facade-only)"))
                            .sorted()
                            .collect(Collectors.joining(", ")),
                    affected.isEmpty()
                            ? ""
                            : "; installed and possibly affected: "
                                    + String.join(", ", affected)
                                    + " (add the grantee to nms-deny to keep the facade off)");
            try {
                List<Path> facadeJars =
                        LayerFiles.extract(
                                PluginService::openFacadeResource,
                                FACADE_INDEX,
                                root.resolve(".eris").resolve("runtime").resolve("craftbukkit"));
                facade = new FacadeLoader(facadeJars, layer, gameLayer);
                facadeOverlay.set(facade.overlay());
                facadeOnlyOverlay.set(facade.facadeOnlyOverlay());
                nms = new NmsAccess(facade, server, grants, decisions);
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
            // How plugin libraries are resolved (ADR-026). Read here, never created: with no plugin
            // this method is not reached, and a plugin without libraries never opens the directory.
            binding.libraries(
                    LibrarySettings.load(
                            root.resolve(ErisConfigFile.FILE_NAME),
                            root.resolve(".eris").resolve("plugin-libraries"),
                            LOGGER));
            // ADR-031: which plugin cancels are final against mods, read before any plugin event.
            VetoSettings.load(root.resolve(ErisConfigFile.FILE_NAME), LOGGER);
            // ADR-068: whether plugins may create worlds; off unless switched on.
            WorldSettings.load(root.resolve(ErisConfigFile.FILE_NAME), LOGGER);
            System.Logger logger = new Slf4jSystemLogger("eris");
            bridge = new ErisGameBridge(server, logger);
            PlatformHooks.DOMESTICATION.setActive(true);
            PlatformHooks.CRAFT_REMAINDER.setActive(true);
            if (nms == null && builtIns.isEmpty()) {
                binding.start(bridge, layer, plugins, logger);
            } else {
                binding.start(bridge, layer, plugins, logger, nms, builtIns);
            }
            if (server instanceof DedicatedServer) {
                binding.processEndsAfterClose();
            }
            PluginService service = new PluginService(layer, facade, binding, bridge);
            if (guardNeeded(grants)) {
                // Only a full grant reaches the pipeline; a server whose only tier is facade-only
                // (ADR-036 item 5) has no such plugin.
                // ADR-018 Amendment D: the hold behind the plugins' inbound hops. Published
                // before the flag can be set (E.3).
                binding.configurationOrder().ifPresent(ConfigPongHold::publish);
                // ADR-018 D2 and E.3: armed once a granted plugin is enabled.
                PluginBinding started = binding;
                NegotiationGuard.expect(
                        () -> NegotiationGuard.enabledGranted(started.plugins(), grants::granted));
            }
            // STARTUP plugins enable now, with no world (Paper: before the worlds load).
            enableAndArm(binding, LoadStage.STARTUP);
            for (LoadedPlugin plugin : binding.plugins()) {
                // ADR-036 item 6: a plugin auto mode took part in was logged by the pass; one an
                // admin list decided keeps its pre-ADR-036 line.
                if (nms != null
                        && grants.granted(plugin.name())
                        && listDecided(decisions, plugin)) {
                    LOGGER.info(
                            "Eris granted plugin {} access to Minecraft and the CraftBukkit facade"
                                    + " ({})",
                            plugin.name(),
                            GRANTS_SOURCE);
                }
                decisions.denyLines(plugin.name()).forEach(LOGGER::info);
                if (decisions.identity(plugin.name()) && listDecided(decisions, plugin)) {
                    LOGGER.info(
                            "Eris tells plugin {} that this server is Paper ({}): the plugin takes"
                                    + " its Paper-only code paths",
                            plugin.name(),
                            IDENTITY_SOURCE);
                }
            }
            return service;
        } catch (Throwable t) {
            release(binding, bridge, layer, facade);
            throw t;
        } finally {
            thread.setContextClassLoader(previous);
        }
    }

    /** Whether the compatibility pass logged no line for the plugin (or no pass ran). */
    private static boolean listDecided(CompatDecisions decisions, LoadedPlugin plugin) {
        return decisions.all().stream()
                .noneMatch(d -> d.name().equals(plugin.name()) && d.loggedByPass());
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
        if (bridge != null) {
            bridge.stopAsyncReads();
            bridge.deliverDeferredCloses();
        }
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
        if (binding != null && binding.layerStillInUse()) {
            // Tasks that outlived the wait still load classes; the process is ending.
            return;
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

// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EntityDeath;
import dev.brms.eris.bridge.EntityKind;
import dev.brms.eris.bridge.EntitySpawn;
import dev.brms.eris.bridge.EntityTeleport;
import dev.brms.eris.bridge.GameBridge;
import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.LoginResult;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.PlayerChangedWorld;
import dev.brms.eris.bridge.PlayerChat;
import dev.brms.eris.bridge.PlayerCommand;
import dev.brms.eris.bridge.PlayerJoin;
import dev.brms.eris.bridge.PlayerKick;
import dev.brms.eris.bridge.PlayerLogin;
import dev.brms.eris.bridge.PlayerMove;
import dev.brms.eris.bridge.PlayerPreLogin;
import dev.brms.eris.bridge.PlayerQuit;
import dev.brms.eris.bridge.PlayerRespawn;
import dev.brms.eris.bridge.ProfileData;
import dev.brms.eris.bridge.ProfileProperty;
import dev.brms.eris.bridge.SenderKind;
import dev.brms.eris.bridge.ServerCommand;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.bridge.WorldLoad;
import dev.brms.eris.bridge.WorldUnload;
import dev.brms.eris.plugin.BuiltIn;
import dev.brms.eris.plugin.NmsAccess;
import dev.brms.eris.plugin.PluginRuntime;
import dev.brms.eris.plugin.boundary.FailureBoundary;
import dev.brms.eris.plugin.scheduler.Scheduler;
import java.io.IOException;
import java.net.InetAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.function.Supplier;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntitySpawnEvent;
import org.bukkit.event.entity.EntityTeleportEvent;
import org.bukkit.event.entity.ItemDespawnEvent;
import org.bukkit.event.entity.ItemMergeEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerKickEvent;
import org.bukkit.event.player.PlayerLoginEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.server.RemoteServerCommandEvent;
import org.bukkit.event.server.ServerCommandEvent;
import org.bukkit.event.server.ServerLoadEvent;
import org.bukkit.event.vehicle.VehicleCreateEvent;
import org.bukkit.event.world.WorldLoadEvent;
import org.bukkit.event.world.WorldUnloadEvent;

/**
 * Composition root of the Paper binding: wires the runtime, the Bukkit objects and the bridge
 * hooks, then loads and enables the plugins found in a directory. The platform creates one of these
 * only when there is at least one plugin to run, so a mods-only server never touches this module.
 */
public final class PaperBinding implements AutoCloseable {

    private JulRootBridge rootBridge;

    private static final int ASYNC_THREADS =
            Math.max(2, Runtime.getRuntime().availableProcessors() / 2);
    private static final int ASYNC_QUEUE = 4096;

    private final Path pluginsDirectory;
    private final boolean reflectionRemap;
    private final ErisServer server;
    private final ErisPluginManager manager;
    private final Scheduler scheduler;
    private final PluginRuntime runtime;
    private final PaperPluginHost host;
    private final NmsAccess nms;
    private final List<Subscription> subscriptions =
            new java.util.concurrent.CopyOnWriteArrayList<>();
    private SparkService sparkService;
    private dev.brms.eris.plugin.loader.LibraryConfig libraryConfig;
    private List<java.sql.Driver> drivers = List.of();
    private final System.Logger logger;
    private final ClassLoader pluginLayer;
    private boolean processEnds;
    private boolean layerStillInUse;
    private boolean loadEventFired;
    private volatile boolean hooksReady;
    private Subscription preLoginSubscription;
    private Subscription moveSubscription;
    private Subscription loginSubscription;
    private Subscription kickSubscription;

    /**
     * @param bridge the game contract
     * @param pluginLayer the loader that is the parent of every plugin loader: it must see the
     *     Paper API, this module and the runtime
     * @param pluginsDirectory directory scanned for plugin jars
     * @param logger log sink for the runtime
     */
    public PaperBinding(
            GameBridge bridge,
            ClassLoader pluginLayer,
            Path pluginsDirectory,
            System.Logger logger) {
        this(bridge, pluginLayer, pluginsDirectory, logger, null);
    }

    /**
     * @param nms the CraftBukkit facade and the live server handle, or null when no plugin holds
     *     the NMS grant (the facade is then never loaded: zero cost)
     */
    public PaperBinding(
            GameBridge bridge,
            ClassLoader pluginLayer,
            Path pluginsDirectory,
            System.Logger logger,
            NmsAccess nms) {
        this.pluginsDirectory = pluginsDirectory;
        this.nms = nms;
        this.logger = logger;
        this.pluginLayer = pluginLayer;
        this.server = nms == null ? new ErisServer(bridge) : facadeServer(bridge, nms);
        JulBridge.install(server.getLogger(), logger);
        ServerConfigViews.warnIfProxyFlags(server.settings().config(), logger);
        java.nio.file.Path serverRoot = pluginsDirectory.toAbsolutePath().getParent();
        if (serverRoot != null) {
            ServerConfigViews.reportStrayFiles(serverRoot, logger);
        }
        rootBridge =
                JulRootBridge.install(
                        java.util.logging.Logger.getLogger(""), JulRootBridge.best(logger));
        this.manager = new ErisPluginManager(server);
        // Subscribed before the scheduler subscribes itself, so that on the first tick
        // ServerLoadEvent fires before any task a plugin scheduled while enabling (Paper fires it
        // before the first tick as well, but earlier: right after the worlds are loaded).
        subscriptions.add(bridge.ticks().subscribe(this::onTick));
        manager.onDisable(this::reconcileHooks);
        if (!LegacyApiRewriter.enabled(pluginsDirectory)) {
            logger.log(
                    System.Logger.Level.INFO,
                    "The legacy API rewrite is off (eris.toml [plugins] legacy-api-rewrite or"
                            + " -Dpaper.disableOldApiSupport): plugins built before 1.21 may fail"
                            + " to link");
        }
        this.reflectionRemap = ReflectionRedirects.enabled(pluginsDirectory);
        server.transformerSwitches(LegacyApiRewriter.enabled(pluginsDirectory), reflectionRemap);
        if (!reflectionRemap) {
            logger.log(
                    System.Logger.Level.INFO,
                    "Reflection remapping is off (eris.toml [plugins] reflection-remap or"
                            + " -Dpaper.disablePluginRemapping): reflective lookups of Spigot names"
                            + " are not mapped");
        }
        this.scheduler = new Scheduler(bridge.ticks(), ASYNC_THREADS, ASYNC_QUEUE, logger);
        this.host =
                new PaperPluginHost(
                        server,
                        logger,
                        LegacyApiRewriter.enabled(pluginsDirectory),
                        reflectionRemap);
        if (nms != null) {
            host.nmsGrants(nms.grants()::granted);
            var decisions = nms.decisions();
            if (decisions != null) {
                host.nmsForced(decisions::nmsForced);
            }
        }
        this.runtime =
                new PluginRuntime(
                        host,
                        pluginLayer,
                        manager,
                        scheduler,
                        bridge.ticks()::isMainThread,
                        logger);
        manager.attach(runtime);
        server.install(
                manager,
                new ErisScheduler(
                        scheduler, manager::boundaryOf, manager.exceptions()::taskFailed));
    }

    /** The plugin scheduler, for the configuration-order port. */
    Scheduler scheduler() {
        return scheduler;
    }

    private static ErisServer facadeServer(GameBridge bridge, NmsAccess nms) {
        CraftFacade facade =
                ServiceLoader.load(CraftFacade.class, nms.facade())
                        .findFirst()
                        .orElseThrow(() ->
                                new IllegalStateException(
                                        "The CraftBukkit facade jar has no CraftFacade"
                                                + " service"));
        return facade.newServer(bridge, nms.serverHandle());
    }

    /**
     * What the server provides under plugin names (ADR-021); call before {@link #start}. Only the
     * spark entry has an effect beyond the runtime's rules: its API goes into the services manager.
     */
    void builtIns(List<BuiltIn> builtIns) {
        runtime.builtIns(builtIns);
        if (builtIns.stream().anyMatch(b -> b.name().equals("spark"))) {
            sparkService = new SparkService(server.getServicesManager(), logger);
        }
    }

    /** Only a full NMS grant is remapped; the facade-only tier (ADR-036 item 5) never is. */
    static boolean remapApplies(NmsAccess nms) {
        return nms != null && !nms.grants().isEmpty();
    }

    /** The host, for the tests of its wiring. */
    PaperPluginHost host() {
        return host;
    }

    /**
     * Where the Spigot to Mojang mapping file comes from (ADR-017); call before {@link #load}. The
     * remap stage exists only with a provider, the {@code [plugins] remap-spigot} switch on (the
     * default), and at least one plugin that holds a full grant (the facade-only tier is never
     * remapped): a server with none of them does no work and logs nothing.
     */
    void mappings(dev.brms.eris.bridge.MappingsProvider provider) {
        if (provider == null
                || !remapApplies(nms)
                || !PluginsConfig.flag(
                        pluginsDirectory,
                        "remap-spigot",
                        dev.brms.eris.meta.config.ErisConfigDefaults.REMAP_SPIGOT)) {
            return;
        }
        Path root = pluginsDirectory.toAbsolutePath().getParent();
        Path cache = (root == null ? Path.of(".") : root).resolve(".eris").resolve("remapped");
        dev.brms.eris.plugin.remap.SpigotRemapStage stage =
                new dev.brms.eris.plugin.remap.SpigotRemapStage(
                        true,
                        reflectionRemap,
                        nms.grants(),
                        provider,
                        new GameClassHierarchy(
                                new dev.brms.eris.plugin.remap.LoaderGameClassBytes(
                                        nms.serverHandle().getClass().getClassLoader())),
                        new SpigotRemapper(),
                        cache,
                        (root == null ? Path.of(".") : root)
                                .resolve(".eris")
                                .resolve("mappings")
                                .resolve("reobf.tiny"),
                        logger);
        if (nms.decisions() != null) {
            stage.jarHashes(nms.decisions()::sha256); // one hash per jar per start (ADR-036)
            stage.refusedByDatabase(nms.decisions()::refusedByDatabase);
        }
        host.remapStage(stage);
    }

    /**
     * How plugin libraries are resolved (ADR-026); call before {@link #load}. Without a call the
     * defaults apply and the cache is {@code .eris/plugin-libraries} next to the plugins directory.
     */
    void libraryConfig(dev.brms.eris.plugin.loader.LibraryConfig config) {
        this.libraryConfig = config;
    }

    /** Publishes the server, subscribes the hooks, then loads and enables every plugin. */
    public void start() throws IOException {
        load();
        enable(dev.brms.eris.plugin.descriptor.LoadStage.STARTUP);
        enable(dev.brms.eris.plugin.descriptor.LoadStage.POSTWORLD);
    }

    /**
     * Publishes the server, subscribes the hooks and loads every plugin ({@code onLoad}); {@link
     * #enable} follows once the worlds exist.
     */
    public void load() throws IOException {
        if (Bukkit.getServer() != null) {
            throw new IllegalStateException("Bukkit.getServer() is already set in this JVM");
        }
        Files.createDirectories(pluginsDirectory);
        Bukkit.setServer(server);
        // Before any plugin runs and before any Netty thread can reach the API (ProtocolLib does).
        ApiHolders.initialise(pluginLayer, logger);
        // Once, here, while only this thread can touch the API (class initialisation deadlock).
        ApiHolders.initialiseConstants(pluginLayer, logger);
        subscribeHooks();
        if (sparkService != null) {
            sparkService.register();
        }
        server.loadScoreboardCriteria();
        installLibraries();
        // Before any plugin loads: an onLoad may already open a connection (ADR-026 decision 7).
        registerDrivers();
        try {
            runtime.loadAll(pluginsDirectory);
        } finally {
            host.releaseRemap();
        }
    }

    /**
     * The operator's library settings and the resolver port. Only references; the Maven Resolver
     * classes load when the first plugin that declares libraries asks for them (ADR-026).
     */
    private void installLibraries() {
        dev.brms.eris.plugin.loader.LibraryConfig config = libraryConfig;
        if (config == null) {
            Path root = pluginsDirectory.toAbsolutePath().getParent();
            config =
                    dev.brms.eris.plugin.loader.LibraryConfig.defaults(
                            (root == null ? Path.of(".") : root)
                                    .resolve(".eris")
                                    .resolve("plugin-libraries"));
        }
        dev.brms.eris.mc1211.paper.library.LibrarySupport.install(config, logger);
        runtime.libraries((plugin, coordinates, repositories) ->
                new dev.brms.eris.mc1211.paper.library.MavenResolverLibraries()
                        .resolve(plugin, coordinates, repositories));
    }

    /** See {@link LazyDriver}: this runs only when the platform found a plugin jar. */
    private void registerDrivers() {
        drivers = LazyDriver.registerAll(getClass().getClassLoader());
    }

    /** Enables the loaded plugins of one stage in dependency order. */
    public void enable(dev.brms.eris.plugin.descriptor.LoadStage stage) {
        // Paper's CraftServer.enablePlugins: permissions.yml before the STARTUP plugins or after
        // the
        // POSTWORLD ones, then registerServerAliases (ADR-032 Amendment A.6 and A.7).
        java.util.logging.Logger log = server.getLogger();
        if (stage == dev.brms.eris.plugin.descriptor.LoadStage.STARTUP && permissionsFirst()) {
            ServerPermissions.register(server, server.settings().config(), log);
        }
        if (stage == dev.brms.eris.plugin.descriptor.LoadStage.STARTUP) {
            server.simpleCommandMap().bridgeBuiltIns();
        }
        runtime.enableStage(stage);
        if (stage == dev.brms.eris.plugin.descriptor.LoadStage.POSTWORLD) {
            // Where Paper declares the vanilla commands: after the plugins, so theirs win, and
            // before a late permissions.yml (ADR-014, Amendment F).
            VanillaCommandPermissions.register(server);
            BukkitCommandPermissions.register(server);
            if (!permissionsFirst()) {
                ServerPermissions.register(server, server.settings().config(), log);
            }
            server.aliases().register();
        }
    }

    private boolean permissionsFirst() {
        return ServerPermissions.beforePlugins(server.settings().config());
    }

    /** Disables every plugin, drops the hooks and stops the schedulers. */
    @Override
    public synchronized void close() {
        server.markStopping();
        // No tick follows: run what other threads queued for the next one, such as entity data
        // writes (ADR-019), while the plugins are still enabled.
        drainMainQueue();
        // Async tasks still waiting for a thread get one while their plugin is still enabled, and
        // after the plugins are disabled the server waits for them, as Paper does (ADR-009
        // Amendment C). Nothing may keep a plugin from being disabled.
        try {
            scheduler.startQueuedAsync();
        } catch (Throwable t) {
            logger.log(System.Logger.Level.WARNING, "Could not start the queued async tasks", t);
        } finally {
            runtime.disableAll();
            server.simpleCommandMap().releaseBuiltIns();
            server.permissions().releaseCoreNodes(BukkitCommandPermissions.names());
            // The rule for vanilla commands goes with the binding (ADR-014, Amendment F.4).
            server.permissions().releaseCoreNodes(VanillaCommandPermissions.names());
        }
        awaitAsyncTasks();
        // Again for what was queued during onDisable and the wait, before the world is saved.
        drainMainQueue();
        server.pendingBans().close();
        releaseWhatTasksUse();
        if (rootBridge != null) {
            rootBridge.uninstall(java.util.logging.Logger.getLogger(""));
            rootBridge = null;
        }
        if (sparkService != null) {
            sparkService.unregister();
            sparkService = null;
        }
        hooksReady = false;
        for (Subscription s :
                java.util.Arrays.asList(
                        preLoginSubscription,
                        loginSubscription,
                        kickSubscription,
                        moveSubscription)) {
            if (s != null) {
                s.close();
            }
        }
        preLoginSubscription = null;
        loginSubscription = null;
        kickSubscription = null;
        moveSubscription = null;
        subscriptions.forEach(Subscription::close);
        subscriptions.clear();
        subscribedHooks.values().forEach(Subscription::close);
        subscribedHooks.clear();
        inventorySubscriptions.values().forEach(Subscription::close);
        inventorySubscriptions.clear();
    }

    /** Never keeps the rest of {@link #close()} from running. */
    private void drainMainQueue() {
        try {
            server.mainQueue().drain();
        } catch (Throwable t) {
            logger.log(
                    System.Logger.Level.WARNING, "Could not run the queued main-thread tasks", t);
        }
    }

    /**
     * Only after the wait: onDisable and the tasks waited for may still load classes and libraries
     * or open a database connection. A task that outlived the wait in a process that is ending
     * keeps all of that, as on Paper, which never removes its drivers.
     */
    private void releaseWhatTasksUse() {
        layerStillInUse = processEnds && scheduler.asyncTasksRunning();
        if (layerStillInUse) {
            logger.log(
                    System.Logger.Level.INFO,
                    "Async tasks are still running: keeping the database drivers, the library"
                            + " resolver and the plugin layer until the process ends");
            return;
        }
        runtime.closeDeferredLoaders();
        dev.brms.eris.mc1211.paper.library.LibrarySupport.uninstall();
        LazyDriver.deregister(drivers);
        drivers = List.of();
    }

    /** See {@code PluginBinding#processEndsAfterClose}. */
    void processEndsAfterClose() {
        processEnds = true;
    }

    /** See {@code PluginBinding#layerStillInUse}. */
    boolean layerStillInUse() {
        return layerStillInUse;
    }

    /** Waits for the async tasks and names the plugins whose tasks are still running, as Paper. */
    private void awaitAsyncTasks() {
        for (FailureBoundary owner : scheduler.shutdown(Scheduler.SHUTDOWN_GRACE)) {
            runtime.plugin(owner.plugin())
                    .ifPresent(plugin ->
                            logger.log(
                                    System.Logger.Level.ERROR,
                                    "Nag author(s): '"
                                            + plugin.descriptor().authors()
                                            + "' of '"
                                            + plugin.name()
                                            + " v"
                                            + plugin.descriptor().version()
                                            + "' about the following: This plugin is not"
                                            + " properly shutting down its async tasks when"
                                            + " it is being shut down. This task may throw"
                                            + " errors during the final shutdown logs and"
                                            + " might not complete before process dies."));
        }
    }

    /** The plugin runtime, for diagnostics and {@code /eris plugins}. */
    /** Whether a plugin manages permissions (see {@code ErisPermissions#managedByPlugin}). */
    boolean permissionsManagedByPlugin() {
        return server != null && server.permissions().managedByPlugin();
    }

    public PluginRuntime runtime() {
        return runtime;
    }

    // ProjectileCollideEvent and Bukkit's knockback events, which Paper still fires.
    @SuppressWarnings({"deprecation", "removal"})
    private void subscribeHooks() {
        var hooks = server.bridge().hooks();
        subscriptions.add(hooks.join().subscribe(this::onJoin));
        subscriptions.add(hooks.quit().subscribe(this::onQuit));
        subscriptions.add(hooks.chat().subscribe(this::onChat, this::chatWantsCancelled));
        // ADR-037: the platform delivers messages only for channels a plugin listens on.
        var messaging = server.bridge().pluginMessaging();
        subscriptions.add(messaging.inbound().subscribe(this::onPluginMessage));
        lazy(
                () -> messaging.channelChange().subscribe(this::onChannelChange),
                // The registration class of both events: the one that declares getHandlerList.
                org.bukkit.event.player.PlayerChannelEvent.class);
        // The M2 hooks are subscribed when a plugin first listens for one of their events: until
        // then the game sees no subscriber and builds no payload (zero cost, ADR-008).
        var worldHooks = server.bridge().worldHooks();
        var entityHooks = server.bridge().entityHooks();
        lazy(
                () -> hooks.changedWorld().subscribe(this::onChangedWorld),
                PlayerChangedWorldEvent.class);
        lazy(() -> hooks.respawn().subscribe(this::onRespawn), PlayerRespawnEvent.class);
        lazy(
                () -> hooks.spawnLocation().subscribe(this::onSpawnLocation),
                org.spigotmc.event.player.PlayerSpawnLocationEvent.class);
        // WorldInitEvent comes from the same hook, just before the load event (ADR-059).
        lazy(
                () -> worldHooks.load().subscribe(this::onWorldLoad),
                org.bukkit.event.world.WorldInitEvent.class,
                WorldLoadEvent.class);
        // Always subscribed: the wrapper of an unloaded world must be dropped even with no
        // listener.
        subscriptions.add(worldHooks.unload().subscribe(this::onWorldUnload));
        lazy(
                () ->
                        entityHooks
                                .spawn()
                                .subscribe(
                                        this::onEntitySpawn,
                                        () ->
                                                manager.hasCancelAwareListeners(
                                                                EntitySpawnEvent.class)
                                                        || manager.hasCancelAwareListeners(
                                                                CreatureSpawnEvent.class)
                                                        || manager.hasCancelAwareListeners(
                                                                VehicleCreateEvent.class)),
                EntitySpawnEvent.class,
                CreatureSpawnEvent.class,
                VehicleCreateEvent.class,
                org.bukkit.event.entity.SpawnerSpawnEvent.class,
                org.bukkit.event.entity.TrialSpawnerSpawnEvent.class);
        itemEvents = new ItemEvents(server, manager);
        deathEvents = new DeathEvents(server, manager, logger);
        lazy(() -> entityHooks.itemMerge().subscribe(itemEvents::onMerge), ItemMergeEvent.class);
        // ADR-071 track I1: hands, armour, stands, frames, pots, lecterns and books.
        var handEvents = new HandItemEvents(server, manager);
        var handHooks = hooks.items();
        lazy(
                () -> handHooks.swapHands().subscribe(handEvents::onSwapHands),
                org.bukkit.event.player.PlayerSwapHandItemsEvent.class);
        lazy(
                () -> handHooks.pickItem().subscribe(handEvents::onPickItem),
                io.papermc.paper.event.player.PlayerPickItemEvent.class);
        lazy(
                () -> handHooks.armorChange().subscribe(handEvents::onArmorChange),
                com.destroystokyo.paper.event.player.PlayerArmorChangeEvent.class);
        lazy(
                () -> handHooks.armorStand().subscribe(handEvents::onArmorStand),
                org.bukkit.event.player.PlayerArmorStandManipulateEvent.class);
        lazy(
                () -> handHooks.frame().subscribe(handEvents::onFrame),
                io.papermc.paper.event.player.PlayerItemFrameChangeEvent.class);
        lazy(
                () -> handHooks.flowerPot().subscribe(handEvents::onFlowerPot),
                io.papermc.paper.event.player.PlayerFlowerPotManipulateEvent.class);
        lazy(
                () -> handHooks.lecternInsert().subscribe(handEvents::onLecternInsert),
                io.papermc.paper.event.player.PlayerInsertLecternBookEvent.class);
        lazy(
                () -> handHooks.lecternPage().subscribe(handEvents::onLecternPage),
                io.papermc.paper.event.player.PlayerLecternPageChangeEvent.class);
        lazy(
                () -> handHooks.editBook().subscribe(handEvents::onEditBook),
                org.bukkit.event.player.PlayerEditBookEvent.class);
        // ADR-067: the three pickup events and the arrow's. PlayerPickupArrowEvent is registered in
        // PlayerPickupItemEvent's list, so one subscription serves both hooks.
        lazy(
                () -> {
                    var inventory = server.bridge().inventoryHooks();
                    Subscription items =
                            inventory
                                    .pickup()
                                    .subscribe(
                                            pickup -> inventoryEvents.onPickup(pickup),
                                            this::pickupWantsCancelled);
                    Subscription arrows =
                            inventory
                                    .arrowPickup()
                                    .subscribe(pickup -> inventoryEvents.onArrowPickup(pickup));
                    return () -> {
                        items.close();
                        arrows.close();
                    };
                },
                org.bukkit.event.entity.EntityPickupItemEvent.class,
                org.bukkit.event.player.PlayerPickupItemEvent.class,
                org.bukkit.event.player.PlayerAttemptPickupItemEvent.class);
        lazy(
                () -> entityHooks.itemDespawn().subscribe(itemEvents::onDespawn),
                ItemDespawnEvent.class);
        // One supplier for both hooks: both events share one handler list.
        lazy(
                () -> {
                    Subscription others = entityHooks.death().subscribe(this::onEntityDeath);
                    Subscription players =
                            entityHooks.playerDeath().subscribe(deathEvents::onPlayerDeath);
                    return () -> {
                        others.close();
                        players.close();
                    };
                },
                EntityDeathEvent.class,
                PlayerDeathEvent.class);
        lazy(
                () ->
                        entityHooks
                                .teleport()
                                .subscribe(
                                        this::onEntityTeleport,
                                        () ->
                                                manager.hasCancelAwareListeners(
                                                                EntityTeleportEvent.class)
                                                        || manager.hasCancelAwareListeners(
                                                                PlayerTeleportEvent.class)),
                EntityTeleportEvent.class,
                PlayerTeleportEvent.class);
        // ADR-043: game mode, food and health. The platform does nothing until subscribed.
        var playerState = new PlayerStateEvents(server, manager);
        lazy(
                () -> hooks.gameModeChange().subscribe(playerState::onGameMode),
                org.bukkit.event.player.PlayerGameModeChangeEvent.class);
        lazy(
                () -> hooks.foodChange().subscribe(playerState::onFood),
                org.bukkit.event.entity.FoodLevelChangeEvent.class);
        lazy(
                () -> entityHooks.regainHealth().subscribe(playerState::onRegainHealth),
                org.bukkit.event.entity.EntityRegainHealthEvent.class);
        var playerAction = new PlayerActionEvents(server, manager);
        lazy(
                () -> hooks.consume().subscribe(playerAction::onConsume),
                org.bukkit.event.player.PlayerItemConsumeEvent.class);
        lazy(
                () -> hooks.bedEnter().subscribe(playerAction::onBedEnter),
                org.bukkit.event.player.PlayerBedEnterEvent.class);
        lazy(
                () -> hooks.bedLeave().subscribe(playerAction::onBedLeave),
                org.bukkit.event.player.PlayerBedLeaveEvent.class);
        var shearFish = new ShearFishEvents(server, manager);
        lazy(
                () -> entityHooks.shear().subscribe(shearFish::onShear),
                org.bukkit.event.player.PlayerShearEntityEvent.class,
                org.bukkit.event.block.BlockShearEntityEvent.class);
        lazy(
                () -> hooks.fish().subscribe(shearFish::onFish),
                org.bukkit.event.player.PlayerFishEvent.class);
        inventoryEvents = new InventoryEvents(server, manager);
        blockEvents = new BlockEvents(server, manager);
        gameplayEvents = new GameplayEvents(server, manager);
        hangingEvents = new HangingEvents(server, manager);
        vehicleEvents = new VehicleEvents(server, manager);
        lecternEvents = new LecternEvents(server, manager);
        // ADR-071 track B2: potion effects and clouds.
        var effectEvents = new EffectEvents(server, manager);
        var combatHooks = server.bridge().entityHooks().combat();
        lazy(
                () -> combatHooks.effect().subscribe(effectEvents::onEffect),
                org.bukkit.event.entity.EntityPotionEffectEvent.class);
        lazy(
                () -> combatHooks.cloudApply().subscribe(effectEvents::onCloud),
                org.bukkit.event.entity.AreaEffectCloudApplyEvent.class);
        // ADR-070: unknown commands and the suggestions about to be sent.
        var commandEvents = new CommandEvents(server, manager);
        lazy(
                () ->
                        server.bridge()
                                .commands()
                                .unknownCommand()
                                .subscribe(commandEvents::onUnknownCommand),
                org.bukkit.event.command.UnknownCommandEvent.class);
        lazy(
                () -> server.bridge().hooks().suggestions().subscribe(commandEvents::onSuggestions),
                com.destroystokyo.paper.event.brigadier.AsyncPlayerSendSuggestionsEvent.class);
        // ADR-069 track 2: one hook for both command list events.
        lazy(
                () -> server.bridge().hooks().commandList().subscribe(commandEvents::onCommandList),
                org.bukkit.event.player.PlayerCommandSendEvent.class,
                com.destroystokyo.paper.event.brigadier.AsyncPlayerSendCommandsEvent.class);
        // ADR-070: the server and the whitelist.
        var serverHooks = server.bridge().serverInfo().hooks();
        var serverEvents = new ServerEvents(server, manager);
        lazy(
                () -> serverHooks.tickStart().subscribe(serverEvents::onTickStart),
                com.destroystokyo.paper.event.server.ServerTickStartEvent.class);
        lazy(
                () -> serverHooks.tickEnd().subscribe(serverEvents::onTickEnd),
                com.destroystokyo.paper.event.server.ServerTickEndEvent.class);
        lazy(
                () -> serverHooks.reloaded().subscribe(serverEvents::onReloaded),
                io.papermc.paper.event.server.ServerResourcesReloadedEvent.class);
        lazy(
                () -> serverHooks.whitelistToggle().subscribe(serverEvents::onWhitelistToggle),
                com.destroystokyo.paper.event.server.WhitelistToggleEvent.class);
        lazy(
                () -> serverHooks.whitelistEntry().subscribe(serverEvents::onWhitelistEntry),
                io.papermc.paper.event.server.WhitelistStateUpdateEvent.class);
        lazy(
                () -> serverHooks.whitelistCheck().subscribe(serverEvents::onWhitelistCheck),
                com.destroystokyo.paper.event.profile.ProfileWhitelistVerifyEvent.class);
        // ADR-069 track 4: the server list, on a platform thread. One handler list.
        var pingEvents = new PingEvents(manager);
        lazy(
                () -> server.bridge().serverInfo().ping().subscribe(pingEvents::onPing),
                com.destroystokyo.paper.event.server.PaperServerListPingEvent.class,
                org.bukkit.event.server.ServerListPingEvent.class);
        // ADR-070 track N: profile lookups, on the thread that makes them.
        var profileHooks = server.bridge().profiles().hooks();
        var profileEvents = new ProfileEvents(server, manager);
        lazy(
                () -> profileHooks.lookup().subscribe(profileEvents::onLookup),
                com.destroystokyo.paper.event.profile.PreLookupProfileEvent.class,
                com.destroystokyo.paper.event.profile.LookupProfileEvent.class);
        lazy(
                () -> profileHooks.fill().subscribe(profileEvents::onFill),
                com.destroystokyo.paper.event.profile.PreFillProfileEvent.class,
                com.destroystokyo.paper.event.profile.FillProfileEvent.class);
        furnaceEvents = new FurnaceEvents(server, manager);
        menuEvents = new MenuEvents(server, manager);
        stationEvents = new StationEvents(server, manager);
        // ADR-050: one hook for both weather events, the handler picks by kind.
        WeatherEvents weatherEvents = new WeatherEvents(server, manager);
        lazy(
                () -> worldHooks.weather().subscribe(weatherEvents::onWeather),
                org.bukkit.event.weather.WeatherChangeEvent.class,
                org.bukkit.event.weather.ThunderChangeEvent.class);
        lazy(
                () ->
                        worldHooks
                                .lightning()
                                .subscribe(
                                        weatherEvents::onLightning,
                                        () ->
                                                manager.hasCancelAwareListeners(
                                                        org.bukkit.event.weather
                                                                .LightningStrikeEvent.class)),
                org.bukkit.event.weather.LightningStrikeEvent.class);
        // ADR-070 track W: world state and border events.
        var worldState = new WorldStateEvents(server, manager);
        lazy(
                () -> worldHooks.save().subscribe(worldState::onSave),
                org.bukkit.event.world.WorldSaveEvent.class);
        lazy(
                () -> worldHooks.timeSkip().subscribe(worldState::onTimeSkip),
                org.bukkit.event.world.TimeSkipEvent.class);
        lazy(
                () -> worldHooks.spawnChange().subscribe(worldState::onSpawnChange),
                org.bukkit.event.world.SpawnChangeEvent.class);
        lazy(
                () -> worldHooks.gameRule().subscribe(worldState::onGameRule),
                io.papermc.paper.event.world.WorldGameRuleChangeEvent.class);
        lazy(
                () -> worldHooks.border().center().subscribe(worldState::onBorderCenter),
                io.papermc.paper.event.world.border.WorldBorderCenterChangeEvent.class);
        lazy(
                () -> worldHooks.border().size().subscribe(worldState::onBorderSize),
                io.papermc.paper.event.world.border.WorldBorderBoundsChangeEvent.class);
        lazy(
                () -> worldHooks.border().finish().subscribe(worldState::onBorderFinish),
                io.papermc.paper.event.world.border.WorldBorderBoundsChangeFinishEvent.class);
        // ADR-070 track L: the loot of a container.
        var lootEvents = new LootEvents(server, manager);
        lazy(
                () -> worldHooks.loot().subscribe(lootEvents::onLoot),
                org.bukkit.event.world.LootGenerateEvent.class);
        // ADR-071 track A3: spawn, tracking and respawn.
        spawnEvents = new SpawnEvents(server, manager);
        lazy(
                () -> entityHooks.added().subscribe(spawnEvents::onAdded),
                com.destroystokyo.paper.event.entity.EntityAddToWorldEvent.class);
        lazy(
                () -> entityHooks.removed().subscribe(spawnEvents::onRemoved),
                com.destroystokyo.paper.event.entity.EntityRemoveFromWorldEvent.class);
        @SuppressWarnings("removal") // Paper marks it for removal and still fires it
        Class<?> removeEvent = org.bukkit.event.entity.EntityRemoveEvent.class;
        lazy(() -> entityHooks.discarded().subscribe(spawnEvents::onDiscarded), removeEvent);
        lazy(
                () -> hooks.track().subscribe(spawnEvents::onTrack),
                io.papermc.paper.event.player.PlayerTrackEntityEvent.class);
        lazy(
                () -> hooks.untrack().subscribe(spawnEvents::onUntrack),
                io.papermc.paper.event.player.PlayerUntrackEntityEvent.class);
        lazy(
                () -> hooks.respawned().subscribe(spawnEvents::onRespawned),
                com.destroystokyo.paper.event.player.PlayerPostRespawnEvent.class);
        // ADR-071 track E1: animals.
        var animalEvents = new AnimalEvents(server, manager);
        var animals = entityHooks.animals();
        lazy(
                () -> animals.breed().subscribe(animalEvents::onBreed),
                org.bukkit.event.entity.EntityBreedEvent.class);
        lazy(
                () -> animals.love().subscribe(animalEvents::onLove),
                org.bukkit.event.entity.EntityEnterLoveModeEvent.class);
        lazy(
                () -> animals.fertilize().subscribe(animalEvents::onFertilize),
                io.papermc.paper.event.entity.EntityFertilizeEggEvent.class);
        // SheepDyeWoolEvent shares this event's handler list.
        lazy(
                () -> animals.dye().subscribe(animalEvents::onDye),
                io.papermc.paper.event.entity.EntityDyeEvent.class,
                org.bukkit.event.entity.SheepDyeWoolEvent.class);
        lazy(
                () -> animals.regrow().subscribe(animalEvents::onRegrow),
                org.bukkit.event.entity.SheepRegrowWoolEvent.class);
        lazy(
                () -> animals.sit().subscribe(animalEvents::onSit),
                io.papermc.paper.event.entity.EntityToggleSitEvent.class);
        lazy(
                () -> animals.petDeath().subscribe(animalEvents::onPetDeath),
                io.papermc.paper.event.entity.TameableDeathMessageEvent.class);
        lazy(
                () -> animals.enterBlock().subscribe(animalEvents::onEnterBlock),
                org.bukkit.event.entity.EntityEnterBlockEvent.class);
        // ADR-070 track R: raid events.
        var raidEvents = new RaidEvents(server, manager);
        lazy(
                () -> worldHooks.raids().trigger().subscribe(raidEvents::onTrigger),
                org.bukkit.event.raid.RaidTriggerEvent.class);
        lazy(
                () -> worldHooks.raids().wave().subscribe(raidEvents::onWave),
                org.bukkit.event.raid.RaidSpawnWaveEvent.class);
        lazy(
                () -> worldHooks.raids().finish().subscribe(raidEvents::onFinish),
                org.bukkit.event.raid.RaidFinishEvent.class);
        lazy(
                () -> worldHooks.raids().stop().subscribe(raidEvents::onStop),
                org.bukkit.event.raid.RaidStopEvent.class);
        // ADR-071 track A1: what a player's client does.
        var input = new PlayerInputEvents(server, manager);
        var inputHooks = server.bridge().hooks().input();
        lazy(
                () -> inputHooks.toggle().subscribe(input::onToggle),
                org.bukkit.event.player.PlayerToggleSneakEvent.class,
                org.bukkit.event.player.PlayerToggleSprintEvent.class,
                org.bukkit.event.player.PlayerToggleFlightEvent.class);
        // PlayerAnimationEvent shares the handler list.
        lazy(
                () -> inputHooks.swing().subscribe(input::onSwing),
                io.papermc.paper.event.player.PlayerArmSwingEvent.class,
                org.bukkit.event.player.PlayerAnimationEvent.class);
        lazy(
                () -> inputHooks.options().subscribe(input::onOptions),
                com.destroystokyo.paper.event.player.PlayerClientOptionsChangeEvent.class,
                org.bukkit.event.player.PlayerChangedMainHandEvent.class);
        lazy(
                () -> inputHooks.packStatus().subscribe(input::onPackStatus),
                org.bukkit.event.player.PlayerResourcePackStatusEvent.class);
        lazy(
                () -> inputHooks.recipeBook().subscribe(input::onRecipeBook),
                org.bukkit.event.player.PlayerRecipeBookSettingsChangeEvent.class);
        lazy(
                () -> inputHooks.unknownEntity().subscribe(input::onUnknownEntity),
                com.destroystokyo.paper.event.player.PlayerUseUnknownEntityEvent.class);
        lazy(
                () ->
                        server.bridge()
                                .blocks()
                                .hooks()
                                .damageAbort()
                                .subscribe(input::onDamageAbort),
                org.bukkit.event.block.BlockDamageAbortEvent.class);
        // ADR-071 track B1: signs and leashes.
        @SuppressWarnings("removal") // Paper still fires it
        Class<?> signOpenEvent = org.bukkit.event.player.PlayerSignOpenEvent.class;
        // ADR-071 track I4: entities and blocks turned into items.
        var itemUse = new ItemUseEvents(server, manager);
        var itemUseHooks = server.bridge().hooks().items();
        lazy(
                () -> itemUseHooks.bucketEntity().subscribe(itemUse::onBucketEntity),
                org.bukkit.event.player.PlayerBucketEntityEvent.class);
        lazy(
                () -> itemUseHooks.harvest().subscribe(itemUse::onHarvest),
                org.bukkit.event.player.PlayerHarvestBlockEvent.class);
        lazy(
                () -> itemUseHooks.shearBlock().subscribe(itemUse::onShearBlock),
                io.papermc.paper.event.block.PlayerShearBlockEvent.class);
        lazy(
                () -> itemUseHooks.nameEntity().subscribe(itemUse::onNameEntity),
                io.papermc.paper.event.player.PlayerNameEntityEvent.class);
        lazy(
                () -> itemUseHooks.placeEntity().subscribe(itemUse::onPlaceEntity),
                org.bukkit.event.entity.EntityPlaceEvent.class);
        lazy(
                () -> entityHooks.dropItem().subscribe(itemUse::onDropItem),
                org.bukkit.event.entity.EntityDropItemEvent.class);
        var signLeash = new SignLeashEvents(server, manager);
        lazy(
                () -> server.bridge().blocks().hooks().signOpen().subscribe(signLeash::onOpen),
                io.papermc.paper.event.player.PlayerOpenSignEvent.class,
                signOpenEvent);
        lazy(
                () -> entityHooks.leash().subscribe(signLeash::onLeash),
                org.bukkit.event.entity.PlayerLeashEntityEvent.class);
        lazy(
                () -> entityHooks.unleash().subscribe(signLeash::onUnleash),
                org.bukkit.event.entity.EntityUnleashEvent.class,
                org.bukkit.event.player.PlayerUnleashEntityEvent.class);
        // ADR-050: entity state. One subscription per hook, whichever of its events is heard.
        var entityState = entityHooks.entityState();
        var stateEvents = new EntityStateEvents(server, manager);
        lazy(
                () -> entityState.combust().subscribe(stateEvents::onCombust),
                org.bukkit.event.entity.EntityCombustEvent.class,
                org.bukkit.event.entity.EntityCombustByBlockEvent.class,
                org.bukkit.event.entity.EntityCombustByEntityEvent.class);
        lazy(
                () -> entityState.tame().subscribe(stateEvents::onTame),
                org.bukkit.event.entity.EntityTameEvent.class);
        lazy(
                () -> entityState.convert().subscribe(stateEvents::onConvert),
                org.bukkit.event.entity.EntityTransformEvent.class,
                com.destroystokyo.paper.event.entity.EntityZapEvent.class,
                org.bukkit.event.entity.PigZapEvent.class);
        lazy(
                () -> entityState.creeperPower().subscribe(stateEvents::onCreeperPower),
                org.bukkit.event.entity.CreeperPowerEvent.class);
        lazy(
                () -> entityState.target().subscribe(stateEvents::onTarget),
                org.bukkit.event.entity.EntityTargetEvent.class,
                org.bukkit.event.entity.EntityTargetLivingEntityEvent.class);
        // ADR-064 and ADR-065. One subscription per hook, and the growth hooks strictly per event:
        // the platform changes what the game fires for bone meal while structure or fertilize has a
        // subscriber.
        var growth = server.bridge().blocks().hooks().growth();
        var growthEvents = new GrowthEvents(server, manager);
        lazy(
                () -> growth.grow().subscribe(growthEvents::onGrow),
                org.bukkit.event.block.BlockGrowEvent.class);
        lazy(
                () -> growth.fade().subscribe(growthEvents::onFade),
                org.bukkit.event.block.BlockFadeEvent.class);
        lazy(
                () -> growth.leavesDecay().subscribe(growthEvents::onLeavesDecay),
                org.bukkit.event.block.LeavesDecayEvent.class);
        // ADR-071 track I3: shots.
        var shotEvents = new ShotEvents(server, manager);
        var shotHooks = hooks.items();
        lazy(
                () -> shotHooks.launch().subscribe(shotEvents::onLaunch),
                com.destroystokyo.paper.event.player.PlayerLaunchProjectileEvent.class,
                com.destroystokyo.paper.event.player.PlayerElytraBoostEvent.class);
        lazy(
                () -> shotHooks.readyArrow().subscribe(shotEvents::onReadyArrow),
                com.destroystokyo.paper.event.player.PlayerReadyArrowEvent.class);
        lazy(
                () -> shotHooks.loadCrossbow().subscribe(shotEvents::onLoadCrossbow),
                io.papermc.paper.event.entity.EntityLoadCrossbowEvent.class);
        lazy(
                () ->
                        server.bridge()
                                .entityHooks()
                                .combat()
                                .bodyArrows()
                                .subscribe(shotEvents::onBodyArrows),
                org.bukkit.event.entity.ArrowBodyCountChangeEvent.class);
        // ADR-071 track E2: movement states of mobs.
        var mobHooks = entityHooks.mobs();
        var movement = new MobMovementEvents(server, manager);
        lazy(
                () -> mobHooks.glide().subscribe(movement::onGlide),
                org.bukkit.event.entity.EntityToggleGlideEvent.class);
        lazy(
                () -> mobHooks.swim().subscribe(movement::onSwim),
                org.bukkit.event.entity.EntityToggleSwimEvent.class);
        lazy(
                () -> mobHooks.pose().subscribe(movement::onPose),
                org.bukkit.event.entity.EntityPoseChangeEvent.class);
        lazy(
                () -> mobHooks.horseJump().subscribe(movement::onHorseJump),
                org.bukkit.event.entity.HorseJumpEvent.class);
        lazy(
                () -> mobHooks.ignite().subscribe(movement::onIgnite),
                com.destroystokyo.paper.event.entity.CreeperIgniteEvent.class);
        lazy(
                () -> mobHooks.anger().subscribe(movement::onAnger),
                org.bukkit.event.entity.PigZombieAngerEvent.class);
        lazy(
                () -> mobHooks.stare().subscribe(movement::onStare),
                com.destroystokyo.paper.event.entity.EndermanAttackPlayerEvent.class);
        lazy(
                () -> mobHooks.escape().subscribe(movement::onEscape),
                com.destroystokyo.paper.event.entity.EndermanEscapeEvent.class);
        // ADR-071 track B5: player state.
        var moments = new PlayerMomentEvents(server, manager);
        @SuppressWarnings({
            "deprecation",
            "removal"
        }) // PlayerSpawnChangeEvent, plugins listen to it
        Class<?> spawnChange = org.bukkit.event.player.PlayerSpawnChangeEvent.class;
        lazy(
                () -> hooks.spawnPoint().subscribe(moments::onSpawnPoint),
                spawnChange,
                com.destroystokyo.paper.event.player.PlayerSetSpawnEvent.class);
        lazy(
                () -> hooks.attack().subscribe(moments::onAttack),
                io.papermc.paper.event.player.PrePlayerAttackEntityEvent.class);
        lazy(
                () -> hooks.stopUsing().subscribe(moments::onStopUsing),
                io.papermc.paper.event.player.PlayerStopUsingItemEvent.class);
        lazy(
                () -> hooks.bedFail().subscribe(moments::onBedFail),
                io.papermc.paper.event.player.PlayerBedFailEnterEvent.class);
        lazy(
                () -> hooks.deepSleep().subscribe(moments::onDeepSleep),
                io.papermc.paper.event.player.PlayerDeepSleepEvent.class);
        lazy(
                () -> hooks.spectate().subscribe(moments::onSpectate),
                com.destroystokyo.paper.event.player.PlayerStartSpectatingEntityEvent.class,
                com.destroystokyo.paper.event.player.PlayerStopSpectatingEntityEvent.class);
        lazy(
                () -> hooks.attackCooldown().subscribe(moments::onCooldownReset),
                com.destroystokyo.paper.event.player.PlayerAttackEntityCooldownResetEvent.class);
        lazy(
                () -> hooks.disconnected().subscribe(moments::onConnectionClosed),
                com.destroystokyo.paper.event.player.PlayerConnectionCloseEvent.class);
        lazy(
                () -> hooks.recipeDiscover().subscribe(moments::onRecipeDiscover),
                org.bukkit.event.player.PlayerRecipeDiscoverEvent.class);
        // ADR-071 track I2: wear and totems.
        var wear = new WearEvents(server, manager);
        var wearHooks = hooks.items();
        lazy(
                () -> wearHooks.itemDamage().subscribe(wear::onDamage),
                org.bukkit.event.player.PlayerItemDamageEvent.class,
                io.papermc.paper.event.entity.EntityDamageItemEvent.class);
        lazy(
                () -> wearHooks.itemBreak().subscribe(wear::onBreak),
                org.bukkit.event.player.PlayerItemBreakEvent.class);
        lazy(
                () -> wearHooks.cooldown().subscribe(wear::onCooldown),
                io.papermc.paper.event.player.PlayerItemCooldownEvent.class);
        lazy(
                () -> wearHooks.shieldDisable().subscribe(wear::onShieldDisable),
                io.papermc.paper.event.player.PlayerShieldDisableEvent.class);
        lazy(
                () -> wearHooks.riptide().subscribe(wear::onRiptide),
                org.bukkit.event.player.PlayerRiptideEvent.class);
        lazy(
                () -> combatHooks.resurrect().subscribe(wear::onResurrect),
                org.bukkit.event.entity.EntityResurrectEvent.class);
        // ADR-071 track X1: experience.
        var experience = hooks.experience();
        var experienceEvents = new ExperienceEvents(server, manager);
        lazy(
                () -> experience.pickup().subscribe(experienceEvents::onPickup),
                com.destroystokyo.paper.event.player.PlayerPickupExperienceEvent.class);
        lazy(
                () -> experience.gain().subscribe(experienceEvents::onGain),
                org.bukkit.event.player.PlayerExpChangeEvent.class);
        lazy(
                () -> experience.level().subscribe(experienceEvents::onLevel),
                org.bukkit.event.player.PlayerLevelChangeEvent.class);
        lazy(
                () -> experience.cooldown().subscribe(experienceEvents::onCooldown),
                org.bukkit.event.player.PlayerExpCooldownChangeEvent.class);
        lazy(
                () -> experience.mend().subscribe(experienceEvents::onMend),
                org.bukkit.event.player.PlayerItemMendEvent.class);
        lazy(
                () -> experience.orbMerge().subscribe(experienceEvents::onOrbMerge),
                com.destroystokyo.paper.event.entity.ExperienceOrbMergeEvent.class);
        // ADR-071 track B4: cauldrons, farmland, fluid levels, sponges and sculk.
        var blockHooks = server.bridge().blocks().hooks();
        var levelChanges = new LevelChangeEvents(server, manager);
        lazy(
                () -> blockHooks.cauldron().subscribe(levelChanges::onCauldron),
                org.bukkit.event.block.CauldronLevelChangeEvent.class);
        lazy(
                () -> blockHooks.moisture().subscribe(levelChanges::onMoisture),
                org.bukkit.event.block.MoistureChangeEvent.class);
        lazy(
                () -> blockHooks.fluidLevel().subscribe(levelChanges::onFluidLevel),
                org.bukkit.event.block.FluidLevelChangeEvent.class);
        lazy(
                () -> blockHooks.sponge().subscribe(levelChanges::onSponge),
                org.bukkit.event.block.SpongeAbsorbEvent.class);
        lazy(
                () -> blockHooks.sculkBloom().subscribe(levelChanges::onSculkBloom),
                org.bukkit.event.block.SculkBloomEvent.class);
        // ADR-071 track B3: explosions, fireworks, knockback and velocity.
        var combat = entityHooks.combat();
        var blasts = new BlastEvents(server, manager);
        lazy(
                () -> combat.explosionPrime().subscribe(blasts::onPrime),
                org.bukkit.event.entity.ExplosionPrimeEvent.class);
        lazy(
                () -> combat.fireworkExplode().subscribe(blasts::onFirework),
                org.bukkit.event.entity.FireworkExplodeEvent.class);
        // One hook for both knockback families, each with its own handler list.
        lazy(
                () -> combat.knockback().subscribe(blasts::onKnockback),
                org.bukkit.event.entity.EntityKnockbackEvent.class,
                org.bukkit.event.entity.EntityKnockbackByEntityEvent.class,
                io.papermc.paper.event.entity.EntityKnockbackEvent.class,
                io.papermc.paper.event.entity.EntityPushedByEntityAttackEvent.class,
                com.destroystokyo.paper.event.entity.EntityKnockbackByEntityEvent.class);
        lazy(
                () -> combat.velocity().subscribe(blasts::onVelocity),
                org.bukkit.event.player.PlayerVelocityEvent.class);
        // ADR-071 track B6: TNT, bells, note blocks, placement checks and break progress.
        @SuppressWarnings("removal") // Paper still fires its own TNTPrimeEvent
        Class<?> paperPrime = com.destroystokyo.paper.event.block.TNTPrimeEvent.class;
        @SuppressWarnings("deprecation") // and these two, which plugins still listen to
        Class<?>[] bells = {
            org.bukkit.event.block.BellRingEvent.class,
            io.papermc.paper.event.block.BellRingEvent.class,
            org.bukkit.event.block.BellResonateEvent.class,
            io.papermc.paper.event.block.BellRevealRaiderEvent.class
        };
        var dispensing = new DispenseEvents(server, manager);
        var machines = blockHooks.machines();
        // ADR-071 track I7. The entity compost event has the list of CompostItemEvent.
        var cooking = new CookingEvents(server, manager);
        lazy(
                () -> machines.compost().subscribe(cooking::onCompost),
                io.papermc.paper.event.block.CompostItemEvent.class,
                io.papermc.paper.event.entity.EntityCompostItemEvent.class);
        lazy(
                () -> machines.crafter().subscribe(cooking::onCrafter),
                org.bukkit.event.block.CrafterCraftEvent.class);
        lazy(
                () -> machines.preDispense().subscribe(dispensing::onPreDispense),
                io.papermc.paper.event.block.BlockPreDispenseEvent.class);
        lazy(
                () -> machines.failedDispense().subscribe(dispensing::onFailedDispense),
                io.papermc.paper.event.block.BlockFailedDispenseEvent.class);
        lazy(
                () -> machines.dispenseLoot().subscribe(dispensing::onDispenseLoot),
                org.bukkit.event.block.BlockDispenseLootEvent.class);
        lazy(
                () -> machines.vaultDisplay().subscribe(dispensing::onVaultDisplay),
                org.bukkit.event.block.VaultDisplayItemEvent.class);
        lazy(
                () -> blockHooks.breakByBlock().subscribe(dispensing::onBreakByBlock),
                io.papermc.paper.event.block.BlockBreakBlockEvent.class);
        var blockActions = new BlockActionEvents(server, manager);
        lazy(
                () -> blockHooks.tntPrime().subscribe(blockActions::onTnt),
                org.bukkit.event.block.TNTPrimeEvent.class,
                paperPrime);
        lazy(() -> blockHooks.bell().subscribe(blockActions::onBell), bells);
        lazy(
                () -> blockHooks.note().subscribe(blockActions::onNote),
                org.bukkit.event.block.NotePlayEvent.class);
        lazy(
                () -> blockHooks.canBuild().subscribe(blockActions::onCanBuild),
                org.bukkit.event.block.BlockCanBuildEvent.class);
        lazy(
                () -> blockHooks.breakProgress().subscribe(blockActions::onBreakProgress),
                io.papermc.paper.event.block.BlockBreakProgressUpdateEvent.class);
        var structureEvents = new StructureEvents(server, manager);
        lazy(
                () -> growth.structure().subscribe(structureEvents::onStructure),
                org.bukkit.event.world.StructureGrowEvent.class);
        lazy(
                () -> growth.fertilize().subscribe(structureEvents::onFertilize),
                org.bukkit.event.block.BlockFertilizeEvent.class);
        var projectiles = entityHooks.projectiles();
        var projectileEvents = new ProjectileEvents(server, manager);
        lazy(
                () -> projectiles.hit().subscribe(projectileEvents::onHit),
                org.bukkit.event.entity.ProjectileHitEvent.class,
                com.destroystokyo.paper.event.entity.ProjectileCollideEvent.class);
        lazy(
                () -> projectiles.shootBow().subscribe(projectileEvents::onShootBow),
                org.bukkit.event.entity.EntityShootBowEvent.class);
        // WaterBottleSplashEvent is a PotionSplashEvent: its listeners receive both.
        lazy(
                () -> {
                    Subscription potions =
                            projectiles.potionSplash().subscribe(projectileEvents::onPotionSplash);
                    Subscription water =
                            projectiles.waterSplash().subscribe(projectileEvents::onWaterSplash);
                    return () -> {
                        potions.close();
                        water.close();
                    };
                },
                org.bukkit.event.entity.PotionSplashEvent.class);
        lazy(
                () -> projectiles.targetHit().subscribe(projectileEvents::onTargetHit),
                io.papermc.paper.event.block.TargetHitEvent.class);
        lazy(
                () -> projectiles.expBottle().subscribe(projectileEvents::onExpBottle),
                org.bukkit.event.entity.ExpBottleEvent.class);
        lazy(
                () -> projectiles.lingeringSplash().subscribe(projectileEvents::onLingeringSplash),
                org.bukkit.event.entity.LingeringPotionSplashEvent.class);
        var chunks = worldHooks.chunks();
        var chunkEvents = new ChunkEvents(server, manager);
        lazy(
                () -> chunks.load().subscribe(chunkEvents::onLoad),
                org.bukkit.event.world.ChunkLoadEvent.class,
                org.bukkit.event.world.ChunkPopulateEvent.class);
        lazy(
                () -> chunks.unload().subscribe(chunkEvents::onUnload),
                org.bukkit.event.world.ChunkUnloadEvent.class);
        lazy(
                () -> chunks.entitiesLoad().subscribe(chunkEvents::onEntitiesLoad),
                org.bukkit.event.world.EntitiesLoadEvent.class);
        lazy(
                () -> chunks.entitiesUnload().subscribe(chunkEvents::onEntitiesUnload),
                org.bukkit.event.world.EntitiesUnloadEvent.class);
        lazy(
                () -> chunks.playerChunk().subscribe(chunkEvents::onPlayerChunk),
                io.papermc.paper.event.packet.PlayerChunkLoadEvent.class,
                io.papermc.paper.event.packet.PlayerChunkUnloadEvent.class);
        var portals = worldHooks.portals();
        var portalEvents = new PortalEvents(server, manager);
        lazy(
                () -> portals.travel().subscribe(portalEvents::onTravel),
                org.bukkit.event.player.PlayerPortalEvent.class,
                org.bukkit.event.entity.EntityPortalEvent.class);
        lazy(
                () -> portals.create().subscribe(portalEvents::onCreate),
                org.bukkit.event.world.PortalCreateEvent.class);
        lazy(
                () -> portals.enter().subscribe(portalEvents::onEnter),
                org.bukkit.event.entity.EntityPortalEnterEvent.class);
        lazy(
                () -> portals.ready().subscribe(portalEvents::onReady),
                io.papermc.paper.event.entity.EntityPortalReadyEvent.class);
        lazy(
                () -> portals.exit().subscribe(portalEvents::onExit),
                org.bukkit.event.entity.EntityPortalExitEvent.class);
        entityWorldEvents = new EntityWorldEvents(server, manager);
        eggEvents = new EggEvents(server, manager);
        manager.onRegistration(this::listenerRegistered);
        hooksReady = true;
        refreshLoginHooks();
        refreshInventoryHooks();
    }

    /**
     * Subscribes the pre-login, login and kick hooks only while a plugin listens to the matching
     * event, so a plugin that does not listen leaves the game's login flow untouched (the platform
     * changes it only for hooks that have a subscriber).
     */
    private synchronized void refreshLoginHooks() {
        if (!hooksReady) {
            return;
        }
        var hooks = server.bridge().hooks();
        preLoginSubscription =
                follow(
                        preLoginSubscription,
                        manager.hasListeners(AsyncPlayerPreLoginEvent.class),
                        () -> hooks.preLogin().subscribe(this::onPreLogin));
        loginSubscription =
                follow(
                        loginSubscription,
                        manager.hasListeners(PlayerLoginEvent.class),
                        () -> hooks.login().subscribe(this::onLogin));
        kickSubscription =
                follow(
                        kickSubscription,
                        manager.hasListeners(PlayerKickEvent.class),
                        () -> hooks.kick().subscribe(this::onKick));
        // ADR-030: the platform's per-packet gate stays off until a plugin listens to the event.
        moveSubscription =
                follow(
                        moveSubscription,
                        manager.hasListeners(org.bukkit.event.player.PlayerMoveEvent.class),
                        () -> hooks.move().subscribe(this::onMove));
    }

    private static Subscription follow(
            Subscription current, boolean wanted, java.util.function.Supplier<Subscription> open) {
        if (wanted && current == null) {
            return open.get();
        }
        if (!wanted && current != null) {
            current.close();
            return null;
        }
        return current;
    }

    /**
     * Fires on a platform login thread, never on the server thread: the plugins may block here
     * (LuckPerms reads its data), which only delays this one login.
     */
    private void onPreLogin(PlayerPreLogin login) {
        if (!manager.hasListeners(AsyncPlayerPreLoginEvent.class)) {
            return;
        }
        InetAddress address =
                login.address() != null ? login.address() : InetAddress.getLoopbackAddress();
        ErisPlayerProfile profile = server.objects().profile(login.profile());
        AsyncPlayerPreLoginEvent event =
                new AsyncPlayerPreLoginEvent(
                        login.name(),
                        address,
                        address,
                        login.uuid(),
                        login.transferred(),
                        profile,
                        login.hostname());
        manager.callEvent(event);
        AsyncPlayerPreLoginEvent.Result result = event.getLoginResult();
        if (result != AsyncPlayerPreLoginEvent.Result.ALLOWED) {
            login.result(LoginResult.valueOf(result.name()));
            login.messageJson(GsonComponentSerializer.gson().serialize(event.kickMessage()));
            return;
        }
        // Read back from the event: a plugin may replace the profile as well as change this one.
        ProfileData changed = profileData(event.getPlayerProfile(), login.profile());
        if (changed.properties().size() > ErisPlayerProfile.MAX_PROPERTIES) {
            // The player list packet could not carry it; the game's profile stays.
            logger.log(
                    System.Logger.Level.WARNING,
                    "Ignoring a pre-login profile change: "
                            + ErisPlayerProfile.TOO_MANY_PROPERTIES);
        } else if (!changed.equals(login.profile())) {
            login.profile(changed);
        }
    }

    /** The profile as data; the id and the name stay the game's (a login cannot rename). */
    private static ProfileData profileData(
            com.destroystokyo.paper.profile.PlayerProfile profile, ProfileData original) {
        List<ProfileProperty> properties = new ArrayList<>();
        for (com.destroystokyo.paper.profile.ProfileProperty property : profile.getProperties()) {
            properties.add(
                    new ProfileProperty(
                            property.getName(),
                            property.getValue(),
                            java.util.Optional.ofNullable(property.getSignature())));
        }
        return new ProfileData(original.uuid(), original.name(), properties);
    }

    private void onLogin(PlayerLogin login) {
        // A wrapper of an earlier login that never reached the world must not carry its
        // permissible or metadata into this one; a player who is online cannot get here.
        server.objects().forget(login.player().uuid());
        if (!manager.hasListeners(PlayerLoginEvent.class)) {
            return;
        }
        Player player = server.objects().admit(login.player());
        InetAddress address =
                login.address() != null ? login.address() : InetAddress.getLoopbackAddress();
        Component initial = component(login.messageJson());
        PlayerLoginEvent event =
                new PlayerLoginEvent(
                        player,
                        login.hostname(),
                        address,
                        PlayerLoginEvent.Result.valueOf(login.result().name()),
                        initial,
                        address);
        manager.callEvent(event);
        login.result(LoginResult.valueOf(event.getResult().name()));
        if (!event.kickMessage().equals(initial)) {
            // Only a changed message replaces the game's own component (translations, ban dates).
            login.messageJson(GsonComponentSerializer.gson().serialize(event.kickMessage()));
        }
        if (login.result() != LoginResult.ALLOWED) {
            // Refused: the player never joins, so nothing would forget the wrapper later.
            server.objects().forget(login.player().uuid());
        }
    }

    private void onKick(PlayerKick kick) {
        if (!manager.hasListeners(PlayerKickEvent.class)) {
            return;
        }
        PlayerKickEvent.Cause cause;
        try {
            cause = PlayerKickEvent.Cause.valueOf(kick.cause().name());
        } catch (IllegalArgumentException unknown) {
            cause = PlayerKickEvent.Cause.UNKNOWN;
        }
        Component reason = component(kick.reasonJson());
        Component leave = component(kick.leaveMessageJson());
        PlayerKickEvent event =
                new PlayerKickEvent(server.objects().player(kick.player()), reason, leave, cause);
        manager.callEvent(event);
        if (event.isCancelled() && !kick.cancellable()) {
            event.setCancelled(
                    false); // not optional (a duplicate login): never report it as cancelled
        }
        kick.cancelled(event.isCancelled());
        // Only what a plugin changed is handed back, so the game's own JSON survives untouched.
        if (!event.reason().equals(reason)) {
            kick.reasonJson(GsonComponentSerializer.gson().serialize(event.reason()));
        }
        if (!event.leaveMessage().equals(leave)) {
            kick.leaveMessageJson(GsonComponentSerializer.gson().serialize(event.leaveMessage()));
        }
    }

    private static Component component(String json) {
        return json.isEmpty()
                ? Component.empty()
                : GsonComponentSerializer.gson().deserialize(json);
    }

    private static final int RECONCILE_TICKS = 20;

    private final Map<Class<?>, Supplier<Subscription>> lazyHooks = new HashMap<>();
    private final Map<Supplier<Subscription>, List<Class<? extends Event>>> lazyHookEvents =
            new HashMap<>();
    private final Map<Supplier<Subscription>, Subscription> subscribedHooks = new HashMap<>();
    private int ticksSinceReconcile;

    private void lazy(Supplier<Subscription> subscribe, Class<?>... events) {
        List<Class<? extends Event>> types = new ArrayList<>(events.length);
        for (Class<?> event : events) {
            lazyHooks.put(event, subscribe);
            types.add(event.asSubclass(Event.class));
        }
        lazyHookEvents.put(subscribe, types);
    }

    /**
     * Subscribes every lazy hook that has a listener and closes every one that has none. A plugin's
     * {@code HandlerList} calls are invisible to Eris, so this also runs once a second (ADR-042).
     */
    synchronized void reconcileHooks() {
        if (!hooksReady) {
            return;
        }
        refreshLoginHooks();
        refreshInventoryHooks();
        lazyHookEvents.keySet().forEach(this::reconcile);
    }

    private synchronized void reconcile(Supplier<Subscription> hook) {
        boolean wanted = false;
        for (Class<? extends Event> event : lazyHookEvents.get(hook)) {
            wanted |= manager.hasListeners(event);
        }
        Subscription next = follow(subscribedHooks.get(hook), wanted, hook);
        if (next == null) {
            subscribedHooks.remove(hook);
        } else {
            subscribedHooks.put(hook, next);
        }
    }

    private InventoryEvents inventoryEvents;
    private BlockEvents blockEvents;
    private GameplayEvents gameplayEvents;
    private HangingEvents hangingEvents;
    private VehicleEvents vehicleEvents;
    private LecternEvents lecternEvents;
    private FurnaceEvents furnaceEvents;
    private MenuEvents menuEvents;
    private StationEvents stationEvents;
    private EntityWorldEvents entityWorldEvents;
    private EggEvents eggEvents;
    private ItemEvents itemEvents;
    private SpawnEvents spawnEvents;
    private DeathEvents deathEvents;
    private final java.util.Map<Class<?>, Subscription> inventorySubscriptions =
            new java.util.HashMap<>();

    /**
     * Subscribes each item and inventory hook only while a plugin listens to the matching Bukkit
     * event, and drops the subscription with the last listener (also on plugin disable), so the
     * platform's listener or Mixin handler is installed only while it has a reason to be.
     */
    private synchronized void refreshInventoryHooks() {
        if (!hooksReady || inventoryEvents == null) {
            return;
        }
        var hooks = server.bridge().inventoryHooks();
        follow(
                org.bukkit.event.inventory.InventoryOpenEvent.class,
                () ->
                        hooks.open()
                                .subscribe(
                                        inventoryEvents::onOpen,
                                        () ->
                                                manager.hasCancelAwareListeners(
                                                        org.bukkit.event.inventory
                                                                .InventoryOpenEvent.class)));
        follow(
                org.bukkit.event.inventory.InventoryCloseEvent.class,
                () -> hooks.close().subscribe(inventoryEvents::onClose));
        follow(
                org.bukkit.event.inventory.InventoryClickEvent.class,
                () ->
                        hooks.click()
                                .subscribe(
                                        inventoryEvents::onClick,
                                        () ->
                                                manager.hasCancelAwareListeners(
                                                        org.bukkit.event.inventory
                                                                .InventoryClickEvent.class)));
        follow(
                org.bukkit.event.inventory.InventoryDragEvent.class,
                () ->
                        hooks.drag()
                                .subscribe(
                                        inventoryEvents::onDrag,
                                        () ->
                                                manager.hasCancelAwareListeners(
                                                        org.bukkit.event.inventory
                                                                .InventoryDragEvent.class)));
        follow(
                org.bukkit.event.inventory.InventoryCreativeEvent.class,
                () ->
                        hooks.creative()
                                .subscribe(
                                        inventoryEvents::onCreative,
                                        () ->
                                                manager.hasCancelAwareListeners(
                                                        org.bukkit.event.inventory
                                                                .InventoryCreativeEvent.class)));
        // ADR-039: hoppers. Neither has a NeoForge event, so no veto to hear about.
        follow(
                org.bukkit.event.inventory.InventoryMoveItemEvent.class,
                () -> hooks.moveItem().subscribe(inventoryEvents::onMoveItem));
        follow(
                org.bukkit.event.inventory.InventoryPickupItemEvent.class,
                () -> hooks.pickupItem().subscribe(inventoryEvents::onPickupItem));
        follow(
                org.bukkit.event.player.PlayerDropItemEvent.class,
                () ->
                        hooks.drop()
                                .subscribe(
                                        inventoryEvents::onDrop,
                                        () ->
                                                manager.hasCancelAwareListeners(
                                                        org.bukkit.event.player.PlayerDropItemEvent
                                                                .class)));
        follow(
                org.bukkit.event.player.PlayerItemHeldEvent.class,
                () ->
                        hooks.heldChange()
                                .subscribe(
                                        inventoryEvents::onHeld,
                                        () ->
                                                manager.hasCancelAwareListeners(
                                                        org.bukkit.event.player.PlayerItemHeldEvent
                                                                .class)));
        var blockHooks = server.bridge().blocks().hooks();
        follow(
                org.bukkit.event.block.BlockBreakEvent.class,
                () ->
                        blockHooks
                                .breakBlock()
                                .subscribe(
                                        blockEvents::onBreak,
                                        () ->
                                                manager.hasCancelAwareListeners(
                                                        org.bukkit.event.block.BlockBreakEvent
                                                                .class)));
        follow(
                org.bukkit.event.block.BlockDropItemEvent.class,
                () ->
                        blockHooks
                                .dropItems()
                                .subscribe(
                                        blockEvents::onDropItems,
                                        () ->
                                                manager.hasCancelAwareListeners(
                                                        org.bukkit.event.block.BlockDropItemEvent
                                                                .class)));
        follow(
                org.bukkit.event.block.BlockPlaceEvent.class,
                () ->
                        blockHooks
                                .placeBlock()
                                .subscribe(
                                        blockEvents::onPlace,
                                        () ->
                                                manager.hasCancelAwareListeners(
                                                        org.bukkit.event.block.BlockPlaceEvent
                                                                .class)));
        follow(
                org.bukkit.event.block.BlockDispenseEvent.class,
                () ->
                        blockHooks
                                .dispense()
                                .subscribe(
                                        blockEvents::onDispense,
                                        () ->
                                                manager.hasCancelAwareListeners(
                                                        org.bukkit.event.block.BlockDispenseEvent
                                                                .class)));
        // Its handler list is BlockDispenseEvent's, so a listener of either wants this hook.
        var armorEvents = new DispenseEvents(server, manager);
        follow(
                org.bukkit.event.block.BlockDispenseArmorEvent.class,
                () ->
                        blockHooks
                                .machines()
                                .dispenseArmor()
                                .subscribe(armorEvents::onDispenseArmor));
        // ADR-039: one hook per event, so a plugin that only listens to ignition pays for no
        // spread or burn payload.
        follow(
                org.bukkit.event.block.BlockIgniteEvent.class,
                () -> blockHooks.ignite().subscribe(blockEvents::onIgnite));
        follow(
                org.bukkit.event.block.BlockBurnEvent.class,
                () -> blockHooks.burn().subscribe(blockEvents::onBurn));
        follow(
                org.bukkit.event.block.BlockSpreadEvent.class,
                () -> blockHooks.spread().subscribe(blockEvents::onSpread));
        // ADR-039: fluids are the hottest of these hooks.
        follow(
                org.bukkit.event.block.BlockFromToEvent.class,
                () -> blockHooks.flow().subscribe(blockEvents::onFlow));
        follow(
                org.bukkit.event.block.BlockFormEvent.class,
                () -> blockHooks.form().subscribe(blockEvents::onForm));
        followAny(
                org.bukkit.event.player.PlayerBucketEmptyEvent.class,
                () -> server.bridge().hooks().bucket().subscribe(blockEvents::onBucket),
                org.bukkit.event.player.PlayerBucketEmptyEvent.class,
                org.bukkit.event.player.PlayerBucketFillEvent.class);
        // ADR-067: a block destroyed without a player, and the start of mining.
        follow(
                com.destroystokyo.paper.event.block.BlockDestroyEvent.class,
                () -> blockHooks.destroy().subscribe(blockEvents::onDestroy));
        follow(
                org.bukkit.event.block.BlockDamageEvent.class,
                () -> blockHooks.damage().subscribe(blockEvents::onDamage));
        // ADR-067: console, RCON and command blocks; the two events have their own handler lists.
        followAny(
                org.bukkit.event.server.ServerCommandEvent.class,
                () -> server.bridge().commands().serverCommand().subscribe(this::onServerCommand),
                org.bukkit.event.server.ServerCommandEvent.class,
                org.bukkit.event.server.RemoteServerCommandEvent.class);
        follow(
                org.bukkit.event.player.PlayerLocaleChangeEvent.class,
                () -> server.bridge().hooks().localeChange().subscribe(this::onLocaleChange));
        follow(
                com.destroystokyo.paper.event.server.AsyncTabCompleteEvent.class,
                () -> server.bridge().hooks().tabComplete().subscribe(this::onTabComplete));
        // ADR-039: commands. PlayerCommand is not Vetoable: mods decide later, in CommandEvent.
        follow(
                org.bukkit.event.player.PlayerCommandPreprocessEvent.class,
                () -> server.bridge().hooks().command().subscribe(this::onCommand));
        var gameplay = server.bridge().blocks().gameplay();
        follow(
                org.bukkit.event.player.PlayerInteractEvent.class,
                () ->
                        gameplay.interact()
                                .subscribe(
                                        gameplayEvents::onInteract,
                                        () ->
                                                manager.hasCancelAwareListeners(
                                                        org.bukkit.event.player.PlayerInteractEvent
                                                                .class)));
        followAny(
                org.bukkit.event.player.PlayerInteractEntityEvent.class,
                () ->
                        gameplay.interactEntity()
                                .subscribe(
                                        gameplayEvents::onInteractEntity,
                                        () ->
                                                manager.hasCancelAwareListeners(
                                                                org.bukkit.event.player
                                                                        .PlayerInteractEntityEvent
                                                                        .class)
                                                        || manager.hasCancelAwareListeners(
                                                                org.bukkit.event.player
                                                                        .PlayerInteractAtEntityEvent
                                                                        .class)),
                org.bukkit.event.player.PlayerInteractEntityEvent.class,
                org.bukkit.event.player.PlayerInteractAtEntityEvent.class);
        follow(
                org.bukkit.event.entity.EntityDamageEvent.class,
                () ->
                        gameplay.damage()
                                .subscribe(
                                        gameplayEvents::onDamage,
                                        () ->
                                                manager.hasCancelAwareListeners(
                                                        org.bukkit.event.entity.EntityDamageEvent
                                                                .class)));
        followAny(
                org.bukkit.event.entity.EntityExplodeEvent.class,
                () -> gameplay.explosion().subscribe(gameplayEvents::onExplosion),
                org.bukkit.event.entity.EntityExplodeEvent.class,
                org.bukkit.event.block.BlockExplodeEvent.class);
        followAny(
                org.bukkit.event.block.BlockPistonExtendEvent.class,
                () ->
                        gameplay.piston()
                                .subscribe(
                                        gameplayEvents::onPiston,
                                        () ->
                                                manager.hasCancelAwareListeners(
                                                                org.bukkit.event.block
                                                                        .BlockPistonExtendEvent
                                                                        .class)
                                                        || manager.hasCancelAwareListeners(
                                                                org.bukkit.event.block
                                                                        .BlockPistonRetractEvent
                                                                        .class)),
                org.bukkit.event.block.BlockPistonExtendEvent.class,
                org.bukkit.event.block.BlockPistonRetractEvent.class);
        follow(
                org.bukkit.event.block.SignChangeEvent.class,
                () -> gameplay.signEdit().subscribe(gameplayEvents::onSign));
        // ADR-039: hangings and the objects that take no living damage. No NeoForge veto to hear.
        var entityHooks = server.bridge().entityHooks();
        follow(
                org.bukkit.event.hanging.HangingPlaceEvent.class,
                () -> entityHooks.hangingPlace().subscribe(hangingEvents::onPlace));
        follow(
                org.bukkit.event.hanging.HangingBreakEvent.class,
                () -> entityHooks.hangingBreak().subscribe(hangingEvents::onBreak));
        // Its own key: the EntityDamageEvent one belongs to the living damage hook.
        followAny(
                dev.brms.eris.bridge.ObjectDamage.class,
                () -> entityHooks.objectDamage().subscribe(hangingEvents::onObjectDamage),
                org.bukkit.event.entity.EntityDamageEvent.class);
        // ADR-062: vehicles.
        var vehicles = entityHooks.vehicles();
        follow(
                org.bukkit.event.vehicle.VehicleDamageEvent.class,
                () -> vehicles.damage().subscribe(vehicleEvents::onDamage));
        follow(
                org.bukkit.event.vehicle.VehicleDestroyEvent.class,
                () -> vehicles.destroy().subscribe(vehicleEvents::onDestroy));
        follow(
                org.bukkit.event.vehicle.VehicleMoveEvent.class,
                () -> vehicles.move().subscribe(vehicleEvents::onMove));
        // ADR-070: the tick and the two collisions, which share VehicleCollisionEvent's list.
        follow(
                org.bukkit.event.vehicle.VehicleUpdateEvent.class,
                () -> vehicles.tick().subscribe(vehicleEvents::onTick));
        followAny(
                dev.brms.eris.bridge.VehicleHitEntity.class,
                () -> vehicles.hitEntity().subscribe(vehicleEvents::onHitEntity),
                org.bukkit.event.vehicle.VehicleEntityCollisionEvent.class);
        followAny(
                dev.brms.eris.bridge.VehicleHitBlock.class,
                () -> vehicles.hitBlock().subscribe(vehicleEvents::onHitBlock),
                org.bukkit.event.vehicle.VehicleBlockCollisionEvent.class);
        follow(
                org.bukkit.event.player.PlayerTakeLecternBookEvent.class,
                () -> server.bridge().hooks().lecternTake().subscribe(lecternEvents::onTake));
        // ADR-070: station results. The prepare events share the handler list of
        // PrepareInventoryResultEvent; SmithItemEvent comes with the click hook.
        followAny(
                dev.brms.eris.bridge.MenuResult.class,
                () -> hooks.menus().prepare().subscribe(menuEvents::onPrepare),
                com.destroystokyo.paper.event.inventory.PrepareResultEvent.class,
                org.bukkit.event.inventory.PrepareItemCraftEvent.class);
        follow(
                org.bukkit.event.enchantment.PrepareItemEnchantEvent.class,
                () -> hooks.menus().enchantOffers().subscribe(menuEvents::onOffers));
        follow(
                org.bukkit.event.enchantment.EnchantItemEvent.class,
                () -> hooks.menus().enchant().subscribe(menuEvents::onEnchant));
        follow(
                org.bukkit.event.inventory.TradeSelectEvent.class,
                () -> hooks.menus().tradeSelect().subscribe(menuEvents::onTradeSelect));
        // ADR-071 track I6: trades and stations. The two purchase events share a handler list.
        follow(
                io.papermc.paper.event.player.PlayerPurchaseEvent.class,
                () -> hooks.menus().trade().subscribe(stationEvents::onTrade));
        follow(
                com.destroystokyo.paper.event.block.AnvilDamagedEvent.class,
                () -> hooks.menus().anvilDamage().subscribe(stationEvents::onAnvilDamage));
        followAny(
                dev.brms.eris.bridge.RecipePick.class,
                () -> hooks.menus().pickRecipe().subscribe(stationEvents::onPick),
                io.papermc.paper.event.player.PlayerStonecutterRecipeSelectEvent.class,
                io.papermc.paper.event.player.PlayerLoomPatternSelectEvent.class);
        follow(
                io.papermc.paper.event.player.PlayerChangeBeaconEffectEvent.class,
                () -> hooks.menus().beaconChoice().subscribe(stationEvents::onBeacon));
        // ADR-070: furnaces and brewing stands. FurnaceExtractEvent has the handler list of
        // BlockExpEvent, which BlockBreakEvent listeners share.
        var furnaces = hooks.furnaces();
        follow(
                org.bukkit.event.inventory.FurnaceBurnEvent.class,
                () -> furnaces.burn().subscribe(furnaceEvents::onBurn));
        follow(
                org.bukkit.event.inventory.FurnaceStartSmeltEvent.class,
                () -> furnaces.startSmelt().subscribe(furnaceEvents::onStartSmelt));
        follow(
                org.bukkit.event.inventory.FurnaceSmeltEvent.class,
                () -> furnaces.smelt().subscribe(furnaceEvents::onSmelt));
        follow(
                org.bukkit.event.inventory.FurnaceExtractEvent.class,
                () -> furnaces.extract().subscribe(furnaceEvents::onExtract));
        // ADR-071 track X1: the same list as FurnaceExtractEvent and BlockBreakEvent.
        var blockExperience = new ExperienceEvents(server, manager);
        follow(
                org.bukkit.event.block.BlockExpEvent.class,
                () -> blockHooks.experience().subscribe(blockExperience::onBlockExperience));
        follow(
                org.bukkit.event.inventory.BrewingStandFuelEvent.class,
                () -> furnaces.brewFuel().subscribe(furnaceEvents::onBrewFuel));
        follow(
                org.bukkit.event.inventory.BrewEvent.class,
                () -> furnaces.brew().subscribe(furnaceEvents::onBrew));
        // ADR-071 track I7: BrewingStartEvent and CampfireStartEvent are in the list of
        // InventoryBlockStartEvent, the campfire's BlockCookEvent in the list of that class.
        var cookingEvents = new CookingEvents(server, manager);
        follow(
                org.bukkit.event.block.CampfireStartEvent.class,
                () -> blockHooks.machines().cookStart().subscribe(cookingEvents::onCookStart));
        follow(
                org.bukkit.event.block.BlockCookEvent.class,
                () ->
                        blockHooks
                                .machines()
                                .campfireCook()
                                .subscribe(cookingEvents::onCampfireCook));
        // ADR-062: one hook each, the vehicle event and the entity event.
        followAny(
                dev.brms.eris.bridge.EntityMount.class,
                () -> vehicles.mount().subscribe(vehicleEvents::onMount),
                org.bukkit.event.vehicle.VehicleEnterEvent.class,
                org.bukkit.event.entity.EntityMountEvent.class);
        followAny(
                dev.brms.eris.bridge.EntityDismount.class,
                () -> vehicles.dismount().subscribe(vehicleEvents::onDismount),
                org.bukkit.event.vehicle.VehicleExitEvent.class,
                org.bukkit.event.entity.EntityDismountEvent.class);
        // ADR-062 section 5: one hook, both egg events.
        followAny(
                dev.brms.eris.bridge.EggThrow.class,
                () -> server.bridge().hooks().eggThrow().subscribe(eggEvents::onThrow),
                org.bukkit.event.player.PlayerEggThrowEvent.class,
                com.destroystokyo.paper.event.entity.ThrownEggHatchEvent.class);
        // ADR-045: entities changing blocks. The keys are the payloads, since the handler lists are
        // shared with other events (EntityBreakDoorEvent, EntityBlockFormEvent) or other hooks.
        var entityWorld = entityHooks.entityWorld();
        followAny(
                dev.brms.eris.bridge.EntityBlockChange.class,
                () -> entityWorld.changeBlock().subscribe(entityWorldEvents::onChange),
                org.bukkit.event.entity.EntityChangeBlockEvent.class);
        // A player tramples with PlayerInteractEvent, any other entity with EntityInteractEvent.
        followAny(
                dev.brms.eris.bridge.EntityBlockUse.class,
                () -> entityWorld.useBlock().subscribe(entityWorldEvents::onUse),
                org.bukkit.event.entity.EntityInteractEvent.class,
                org.bukkit.event.player.PlayerInteractEvent.class);
        // EntityBlockFormEvent is registered in BlockFormEvent's list.
        followAny(
                dev.brms.eris.bridge.EntityBlockForm.class,
                () -> entityWorld.formBlock().subscribe(entityWorldEvents::onForm),
                org.bukkit.event.block.BlockFormEvent.class);
    }

    @SuppressWarnings("deprecation") // PlayerPickupItemEvent, which plugins still listen to
    private boolean pickupWantsCancelled() {
        return manager.hasCancelAwareListeners(org.bukkit.event.entity.EntityPickupItemEvent.class)
                || manager.hasCancelAwareListeners(
                        org.bukkit.event.player.PlayerPickupItemEvent.class)
                || manager.hasCancelAwareListeners(
                        org.bukkit.event.player.PlayerAttemptPickupItemEvent.class);
    }

    /** Like {@link #follow(Class, Supplier)}, for one hook that feeds several Bukkit events. */
    @SafeVarargs
    private void followAny(
            Class<?> key, Supplier<Subscription> open, Class<? extends Event>... events) {
        boolean wanted = false;
        for (Class<? extends Event> event : events) {
            wanted |= manager.hasListeners(event);
        }
        Subscription next = follow(inventorySubscriptions.get(key), wanted, open);
        if (next == null) {
            inventorySubscriptions.remove(key);
        } else {
            inventorySubscriptions.put(key, next);
        }
    }

    private void follow(Class<?> event, Supplier<Subscription> open) {
        Subscription now = inventorySubscriptions.get(event);
        Subscription next = follow(now, manager.hasListeners(event.asSubclass(Event.class)), open);
        if (next == null) {
            inventorySubscriptions.remove(event);
        } else {
            inventorySubscriptions.put(event, next);
        }
    }

    private static final java.util.Set<Class<?>> INVENTORY_EVENTS =
            java.util.Set.of(
                    org.bukkit.event.inventory.InventoryOpenEvent.class,
                    org.bukkit.event.inventory.InventoryCloseEvent.class,
                    org.bukkit.event.inventory.InventoryClickEvent.class,
                    org.bukkit.event.inventory.InventoryDragEvent.class,
                    org.bukkit.event.inventory.InventoryCreativeEvent.class,
                    // ADR-070: the handler list of the prepare events is their superclass's.
                    com.destroystokyo.paper.event.inventory.PrepareResultEvent.class,
                    com.destroystokyo.paper.event.inventory.PrepareResultEvent.class
                            .getSuperclass(),
                    org.bukkit.event.inventory.PrepareItemCraftEvent.class,
                    org.bukkit.event.enchantment.PrepareItemEnchantEvent.class,
                    org.bukkit.event.enchantment.EnchantItemEvent.class,
                    // ADR-071 track I6; PlayerTradeEvent shares the purchase event's list.
                    io.papermc.paper.event.player.PlayerPurchaseEvent.class,
                    com.destroystokyo.paper.event.block.AnvilDamagedEvent.class,
                    io.papermc.paper.event.player.PlayerStonecutterRecipeSelectEvent.class,
                    io.papermc.paper.event.player.PlayerLoomPatternSelectEvent.class,
                    io.papermc.paper.event.player.PlayerChangeBeaconEffectEvent.class,
                    org.bukkit.event.player.PlayerDropItemEvent.class,
                    org.bukkit.event.player.PlayerItemHeldEvent.class,
                    org.bukkit.event.inventory.InventoryMoveItemEvent.class,
                    org.bukkit.event.inventory.InventoryPickupItemEvent.class,
                    // BlockBreakEvent's handler list is BlockExpEvent's (Bukkit declares it there).
                    org.bukkit.event.block.BlockExpEvent.class,
                    org.bukkit.event.inventory.FurnaceBurnEvent.class,
                    // Their handler lists are those of BlockCookEvent and InventoryBlockStartEvent.
                    org.bukkit.event.block.BlockCookEvent.class,
                    org.bukkit.event.block.InventoryBlockStartEvent.class,
                    org.bukkit.event.inventory.BrewingStandFuelEvent.class,
                    org.bukkit.event.inventory.BrewEvent.class,
                    org.bukkit.event.block.BlockDropItemEvent.class,
                    org.bukkit.event.block.BlockPlaceEvent.class,
                    org.bukkit.event.block.BlockDispenseEvent.class,
                    org.bukkit.event.block.BlockIgniteEvent.class,
                    org.bukkit.event.block.BlockBurnEvent.class,
                    org.bukkit.event.block.BlockSpreadEvent.class,
                    org.bukkit.event.block.BlockFromToEvent.class,
                    org.bukkit.event.block.BlockFormEvent.class,
                    com.destroystokyo.paper.event.block.BlockDestroyEvent.class,
                    org.bukkit.event.block.BlockDamageEvent.class,
                    org.bukkit.event.player.PlayerBucketEmptyEvent.class,
                    org.bukkit.event.player.PlayerBucketFillEvent.class,
                    org.bukkit.event.player.PlayerCommandPreprocessEvent.class,
                    org.bukkit.event.player.PlayerLocaleChangeEvent.class,
                    com.destroystokyo.paper.event.server.AsyncTabCompleteEvent.class,
                    org.bukkit.event.server.ServerCommandEvent.class,
                    org.bukkit.event.server.RemoteServerCommandEvent.class,
                    org.bukkit.event.player.PlayerInteractEntityEvent.class,
                    org.bukkit.event.player.PlayerInteractAtEntityEvent.class,
                    org.bukkit.event.entity.EntityDamageEvent.class,
                    org.bukkit.event.entity.EntityExplodeEvent.class,
                    org.bukkit.event.block.BlockExplodeEvent.class,
                    org.bukkit.event.block.BlockPistonExtendEvent.class,
                    org.bukkit.event.block.BlockPistonRetractEvent.class,
                    org.bukkit.event.block.SignChangeEvent.class,
                    org.bukkit.event.hanging.HangingPlaceEvent.class,
                    // HangingBreakByEntityEvent shares this handler list.
                    org.bukkit.event.hanging.HangingBreakEvent.class,
                    org.bukkit.event.vehicle.VehicleDamageEvent.class,
                    org.bukkit.event.vehicle.VehicleDestroyEvent.class,
                    org.bukkit.event.player.PlayerTakeLecternBookEvent.class,
                    org.bukkit.event.vehicle.VehicleEnterEvent.class,
                    org.bukkit.event.vehicle.VehicleExitEvent.class,
                    org.bukkit.event.vehicle.VehicleMoveEvent.class,
                    org.bukkit.event.vehicle.VehicleUpdateEvent.class,
                    org.bukkit.event.vehicle.VehicleCollisionEvent.class,
                    org.bukkit.event.entity.EntityMountEvent.class,
                    org.bukkit.event.entity.EntityDismountEvent.class,
                    org.bukkit.event.player.PlayerInteractEvent.class,
                    // EntityBreakDoorEvent shares this handler list.
                    org.bukkit.event.entity.EntityChangeBlockEvent.class,
                    org.bukkit.event.entity.EntityInteractEvent.class);

    private void listenerRegistered(Class<?> registration) {
        if (INVENTORY_EVENTS.contains(registration)) {
            refreshInventoryHooks();
            return;
        }
        if (registration == AsyncPlayerPreLoginEvent.class
                || registration == PlayerLoginEvent.class
                || registration == PlayerKickEvent.class
                || registration == org.bukkit.event.player.PlayerMoveEvent.class) {
            refreshLoginHooks();
            return;
        }
        Supplier<Subscription> hook = lazyHooks.get(registration);
        if (hook != null) {
            reconcile(hook);
        }
    }

    // --- M2 hooks. Each checks for listeners before it builds anything, so a server whose plugins
    // do not listen allocates nothing here. -----------------------------------------------------

    private void onWorldLoad(WorldLoad load) {
        if (manager.hasListeners(org.bukkit.event.world.WorldInitEvent.class)) {
            manager.callEvent(
                    new org.bukkit.event.world.WorldInitEvent(
                            server.objects().world(load.world())));
        }
        if (manager.hasListeners(WorldLoadEvent.class)) {
            manager.callEvent(new WorldLoadEvent(server.objects().world(load.world())));
        }
    }

    /** WorldUnloadEvent is cancellable in Bukkit; the game's unload cannot be refused. */
    private void onWorldUnload(WorldUnload unload) {
        try {
            if (manager.hasListeners(WorldUnloadEvent.class)) {
                manager.callEvent(new WorldUnloadEvent(server.objects().world(unload.world())));
            }
        } finally {
            server.objects().forgetWorld(unload.world().key());
        }
    }

    private void onChangedWorld(PlayerChangedWorld changed) {
        if (!manager.hasListeners(PlayerChangedWorldEvent.class)) {
            return;
        }
        World from = server.objects().worldByKey(changed.fromWorldKey());
        if (from != null) {
            manager.callEvent(
                    new PlayerChangedWorldEvent(server.objects().player(changed.player()), from));
        }
    }

    private void onRespawn(PlayerRespawn respawn) {
        if (!manager.hasListeners(PlayerRespawnEvent.class)) {
            return;
        }
        Location target = server.objects().location(respawn.location());
        PlayerRespawnEvent event =
                new PlayerRespawnEvent(
                        server.objects().player(respawn.player()),
                        target,
                        respawn.bedSpawn(),
                        respawn.anchorSpawn(),
                        PlayerRespawnEvent.RespawnReason.valueOf(respawn.cause().name()),
                        com.google.common.collect.ImmutableSet.builder());
        manager.callEvent(event);
        Location chosen = event.getRespawnLocation();
        if (!chosen.equals(server.objects().location(respawn.location()))) {
            respawn.location(server.objects().record(chosen));
        }
    }

    private void onSpawnLocation(dev.brms.eris.bridge.PlayerSpawnLocation spawn) {
        if (!manager.hasListeners(org.spigotmc.event.player.PlayerSpawnLocationEvent.class)) {
            return;
        }
        // admit, not player(): nobody lists this player yet.
        var event =
                new org.spigotmc.event.player.PlayerSpawnLocationEvent(
                        server.objects().admit(spawn.player()),
                        server.objects().location(spawn.location()));
        manager.callEvent(event);
        Location chosen = event.getSpawnLocation();
        if (chosen == null || chosen.getWorld() == null) {
            return;
        }
        // Compared as records: a handler may change the Location it was given.
        var record = server.objects().record(chosen);
        if (!record.equals(spawn.location())) {
            spawn.location(record);
        }
    }

    /**
     * Paper picks the event class by entity kind: a living entity gets {@code CreatureSpawnEvent}
     * with the reason of its spawn type ({@link SpawnEvents#reason}), a projectile {@code
     * ProjectileLaunchEvent}, a vehicle that is not alive {@code VehicleCreateEvent} (not an {@code
     * EntitySpawnEvent}) and every other entity {@code EntitySpawnEvent}; a dropped item gets
     * {@code ItemSpawnEvent} ({@link ItemEvents}). A plugin's spawn through {@code
     * World#spawnEntity} keeps the plugin's reason ({@link PluginSpawn}).
     */
    private void onEntitySpawn(EntitySpawn spawn) {
        if (spawn.loadedFromDisk() || spawn.entity() instanceof PlayerBridge) {
            spawnEvent(spawn);
            return;
        }
        PendingSpawns pending = server.objects().pendingSpawns();
        pending.begin(spawn.entity());
        try {
            spawnEvent(spawn);
        } finally {
            pending.end(spawn);
        }
    }

    private void spawnEvent(EntitySpawn spawn) {
        if (!spawn.loadedFromDisk()
                && !(spawn.entity() instanceof PlayerBridge)
                && spawnEvents.onSpawnerSpawn(spawn)) {
            return;
        }
        if (spawn.item()) {
            itemEvents.onSpawn(spawn);
            return;
        }
        if (spawn.loadedFromDisk() || spawn.entity() instanceof PlayerBridge) {
            return;
        }
        boolean living = spawn.entity() instanceof LivingEntityBridge;
        // A pig or a horse is a Bukkit Vehicle too, and is a creature spawn first, as on Paper.
        Class<? extends Event> type =
                living
                        ? CreatureSpawnEvent.class
                        : vehicleKind(spawn.entity().entityKind())
                                ? VehicleCreateEvent.class
                                : EntitySpawnEvent.class;
        if (!manager.wants(type, spawn.vetoed())) {
            return;
        }
        Entity entity = server.objects().entity(spawn.entity());
        Event event;
        if (living) {
            CreatureSpawnEvent.SpawnReason why = PluginSpawn.current();
            if (why == CreatureSpawnEvent.SpawnReason.DEFAULT) {
                why = SpawnEvents.reason(spawn);
            }
            event = new CreatureSpawnEvent((LivingEntity) entity, why);
        } else if (entity instanceof org.bukkit.entity.Projectile) {
            // As Paper: a projectile is launched, not just spawned (the same handler list).
            event = new org.bukkit.event.entity.ProjectileLaunchEvent(entity);
        } else if (type == VehicleCreateEvent.class) {
            event = new VehicleCreateEvent((org.bukkit.entity.Vehicle) entity);
        } else {
            event = new EntitySpawnEvent(entity);
        }
        manager.dispatch(event, spawn.vetoed());
        if (spawn.vetoed()) {
            return; // ADR-028: nothing a plugin writes is applied to a mod-vetoed event
        }
        boolean cancelled = ((Cancellable) event).isCancelled();
        spawn.cancelled(cancelled);
        if (cancelled && entity instanceof ErisEntity refused) {
            refused.notAdded(); // Paper hands such an entity back with isValid() false
        }
    }

    private static boolean vehicleKind(EntityKind kind) {
        return kind == EntityKind.MINECART
                || kind == EntityKind.BOAT
                || kind == EntityKind.CHEST_BOAT
                || kind == EntityKind.VEHICLE;
    }

    private void onEntityDeath(EntityDeath death) {
        deathEvents.onDeath(death);
    }

    /**
     * Game-originated teleports: players get {@code PlayerTeleportEvent}, others the entity one.
     */
    private void onEntityTeleport(EntityTeleport teleport) {
        boolean player = teleport.entity() instanceof PlayerBridge;
        if (!manager.wants(
                player ? PlayerTeleportEvent.class : EntityTeleportEvent.class,
                teleport.vetoed())) {
            return;
        }
        Entity entity = server.objects().entity(teleport.entity());
        Location from = server.objects().location(teleport.from());
        Location to = server.objects().location(teleport.to());
        Location result;
        boolean cancelled;
        // ADR-071: through an End gateway the subclass is fired instead of the plain event.
        org.bukkit.block.EndGateway gateway = teleport.gateway().map(this::gateway).orElse(null);
        if (player) {
            PlayerTeleportEvent event =
                    gateway != null
                            ? new com.destroystokyo.paper.event.player
                                    .PlayerTeleportEndGatewayEvent(
                                    (Player) entity, from, to, gateway)
                            : new PlayerTeleportEvent(
                                    (Player) entity, from, to, ErisEntity.cause(teleport.reason()));
            manager.dispatch(event, teleport.vetoed());
            cancelled = event.isCancelled();
            result = event.getTo();
        } else {
            EntityTeleportEvent event =
                    gateway != null
                            ? new com.destroystokyo.paper.event.entity
                                    .EntityTeleportEndGatewayEvent(entity, from, to, gateway)
                            : new EntityTeleportEvent(entity, from, to);
            manager.dispatch(event, teleport.vetoed());
            cancelled = event.isCancelled();
            result = event.getTo();
        }
        if (teleport.vetoed()) {
            return; // ADR-028: nothing a plugin writes is applied to a mod-vetoed event
        }
        if (cancelled || result == null) {
            teleport.cancelled(true);
        } else if (!result.equals(to)) {
            teleport.to(server.objects().record(result));
        }
    }

    /** The state of the gateway block, or null when it is none any more. */
    private org.bukkit.block.EndGateway gateway(dev.brms.eris.bridge.BlockRef ref) {
        ErisWorld world = server.objects().worldByKey(ref.worldKey());
        return world != null
                        && world.getBlockAt(ref.pos().x(), ref.pos().y(), ref.pos().z()).getState()
                                instanceof org.bukkit.block.EndGateway state
                ? state
                : null;
    }

    /**
     * {@code PlayerMoveEvent} from the movement hook (ADR-030). Paper cancels by putting the player
     * back at {@code from} and, when a plugin changed {@code to}, teleports there; the platform
     * does both from what is written back here. {@code getTo} is read after the post, as Paper does
     * ({@code ServerGamePacketListenerImpl#handleMovePlayer}).
     */
    private void onMove(PlayerMove move) {
        if (!manager.hasListeners(org.bukkit.event.player.PlayerMoveEvent.class)) {
            return;
        }
        Player player = (Player) server.objects().entity(move.player());
        Location from = server.objects().location(move.from());
        Location to = server.objects().location(move.to());
        var event = new org.bukkit.event.player.PlayerMoveEvent(player, from, to);
        manager.callEvent(event);
        if (event.isCancelled()) {
            move.cancelled(true);
            return;
        }
        // Compared as records: a plugin may mutate the Location it got from getTo in place, so
        // the original Location cannot be the baseline (Paper clones it before the call).
        Location result = event.getTo();
        if (result != null) {
            LocationRecord changed = server.objects().record(result);
            if (!changed.equals(move.to())) {
                move.to(changed);
            }
        }
    }

    private void onTick() {
        server.mainQueue().drain();
        if (manager.registryReplaced()) {
            server.permissions().registryChanged(java.util.List.of());
        }
        server.permissions().tick();
        if (++ticksSinceReconcile >= RECONCILE_TICKS) {
            ticksSinceReconcile = 0;
            reconcileHooks();
        }
        if (!loadEventFired) {
            loadEventFired = true;
            if (manager.hasListeners(ServerLoadEvent.class)) {
                manager.callEvent(new ServerLoadEvent(ServerLoadEvent.LoadType.STARTUP));
            }
        }
    }

    private void onJoin(PlayerJoin join) {
        // Always wrapped: attachments and metadata live on the wrapper from the first moment.
        Player player = server.objects().admit(join.player());
        // Again, when the login already wrapped the player: the game knows more about a player who
        // is connected.
        server.objects().seedPlayed(join.player().uuid());
        server.objects().rememberProfile(join.player().uuid());
        if (!manager.hasListeners(PlayerJoinEvent.class)) {
            return;
        }
        // The default is the platform's own line (ADR-034), so the renamed variant and the display
        // name survive; a bridge that sends none gets Paper's translatable.
        Component initial =
                defaultLine(join.joinMessageJson(), "multiplayer.player.joined", player);
        PlayerJoinEvent event = new PlayerJoinEvent(player, initial);
        manager.callEvent(event);
        // Only a line a plugin changed is handed back, so the game's own JSON survives untouched.
        Component result = event.joinMessage();
        if (!Objects.equals(result, initial)) {
            join.joinMessageJson(lineJson(result));
        }
    }

    private void onLocaleChange(dev.brms.eris.bridge.PlayerLocaleChange change) {
        manager.callEvent(
                new org.bukkit.event.player.PlayerLocaleChangeEvent(
                        server.objects().player(change.player()), change.locale()));
    }

    /**
     * Fires on the platform's completion thread, never on the server thread. Paper's event for a
     * player: the sender, the whole line, always marked as a command, and no location.
     */
    private void onTabComplete(dev.brms.eris.bridge.PlayerTabComplete request) {
        var event =
                new com.destroystokyo.paper.event.server.AsyncTabCompleteEvent(
                        server.objects().player(request.player()), request.buffer(), true, null);
        manager.callEvent(event);
        request.handled(event.isHandled());
        request.cancelled(event.isCancelled());
        if (event.isCancelled()) {
            return;
        }
        var gson = GsonComponentSerializer.gson();
        List<dev.brms.eris.bridge.PlayerTabComplete.Completion> completions = new ArrayList<>();
        for (var completion : event.completions()) {
            Component tooltip = completion.tooltip();
            completions.add(
                    new dev.brms.eris.bridge.PlayerTabComplete.Completion(
                            completion.suggestion(),
                            tooltip == null ? null : gson.serialize(tooltip)));
        }
        request.completions(completions);
    }

    private void onPluginMessage(dev.brms.eris.bridge.PluginMessageIn message) {
        server.pluginMessenger()
                .deliver(
                        server.objects().admit(message.player()),
                        message.channel(),
                        message.data());
    }

    private void onChannelChange(dev.brms.eris.bridge.PluginChannelChange change) {
        String channel = PluginMessaging.toBukkit(change.channel());
        if (channel == null) {
            return;
        }
        Player player = server.objects().admit(change.player());
        manager.callEvent(
                change.registered()
                        ? new org.bukkit.event.player.PlayerRegisterChannelEvent(player, channel)
                        : new org.bukkit.event.player.PlayerUnregisterChannelEvent(
                                player, channel));
    }

    private void onQuit(PlayerQuit quit) {
        try {
            if (manager.hasListeners(PlayerQuitEvent.class)) {
                Player player = server.objects().admit(quit.player());
                Component initial =
                        defaultLine(quit.quitMessageJson(), "multiplayer.player.left", player);
                PlayerQuitEvent event =
                        new PlayerQuitEvent(
                                player, initial, PlayerQuitEvent.QuitReason.DISCONNECTED);
                manager.callEvent(event);
                Component result = event.quitMessage();
                if (!Objects.equals(result, initial)) {
                    quit.quitMessageJson(lineJson(result));
                }
            }
        } finally {
            // Whoever leaves has played. The data file is not asked: the game may not have saved
            // it yet when the quit fires.
            PlayerCache.Known left = server.playerCache().of(quit.player().uuid());
            left.played = true;
            left.last = System.currentTimeMillis();
            server.objects().forget(quit.player().uuid());
        }
    }

    /**
     * The default of a join or quit event: the platform's line when it sent one (null or blank
     * means it sent none and Paper's translatable stands in), parsed from JSON.
     */
    private static Component defaultLine(String json, String key, Player player) {
        if (json == null || json.isBlank()) {
            return Component.translatable(key, Component.text(player.getName()))
                    .color(NamedTextColor.YELLOW);
        }
        try {
            return GsonComponentSerializer.gson().deserialize(json);
        } catch (RuntimeException notJson) {
            return Component.translatable(key, Component.text(player.getName()))
                    .color(NamedTextColor.YELLOW);
        }
    }

    /**
     * The JSON the platform broadcasts; null when the plugin set null or the empty component (Paper
     * sends nothing for both).
     */
    private static String lineJson(Component line) {
        if (line == null || Component.empty().equals(line)) {
            return null;
        }
        return GsonComponentSerializer.gson().serialize(line);
    }

    @SuppressWarnings("deprecation") // the legacy chat event is the one implemented in F4a
    private boolean chatWantsCancelled() {
        return manager.hasCancelAwareListeners(AsyncPlayerChatEvent.class);
    }

    /**
     * ADR-039 section 6. Never log the text of the command: it may hold a password. Paper runs
     * {@code getMessage().substring(1)} after the event, so the message is handed back as the
     * plugin left it, and only when it changed.
     */
    private void onCommand(PlayerCommand command) {
        if (!manager.hasListeners(PlayerCommandPreprocessEvent.class)) {
            return;
        }
        Player player = server.objects().player(command.player());
        PlayerCommandPreprocessEvent event =
                command.sign()
                        .map(at ->
                                server.preprocessSignCommand(
                                        player, command.message(), at, command.signFront()))
                        // No sign to show (a mod's, or one an earlier line removed): the command
                        // is still asked about.
                        .orElseGet(() -> server.preprocessCommand(player, command.message()));
        if (event.isCancelled()) {
            command.cancelled(true);
        } else if (!event.getMessage().equals(command.message())) {
            command.message(event.getMessage());
        }
    }

    /**
     * {@code ServerCommandEvent}, or {@code RemoteServerCommandEvent} for RCON, which a listener of
     * the former never sees, as on Paper. The command text is never logged.
     */
    private void onServerCommand(ServerCommand command) {
        boolean remote = command.sender().kind() == SenderKind.RCON;
        Class<? extends Event> type =
                remote ? RemoteServerCommandEvent.class : ServerCommandEvent.class;
        if (!manager.hasListeners(type)) {
            return;
        }
        CommandSender sender = server.objects().sender(command.sender());
        ServerCommandEvent event =
                remote
                        ? new RemoteServerCommandEvent(sender, command.command())
                        : new ServerCommandEvent(sender, command.command());
        manager.callEvent(event);
        if (event.isCancelled()) {
            command.cancelled(true);
        } else {
            command.command(event.getCommand());
        }
    }

    private Set<Player> recipients() {
        Set<Player> recipients = new HashSet<>();
        for (var online : server.bridge().onlinePlayers()) {
            recipients.add(server.objects().player(online));
        }
        return recipients;
    }

    @SuppressWarnings("deprecation") // the legacy chat event is the one implemented in F4a
    private void onChat(PlayerChat chat) {
        if (!manager.wants(AsyncPlayerChatEvent.class, chat.vetoed())) {
            return;
        }
        AsyncPlayerChatEvent event =
                new AsyncPlayerChatEvent(
                        false,
                        server.objects().player(chat.player()),
                        chat.message(),
                        recipients());
        manager.dispatch(event, chat.vetoed());
        if (chat.vetoed()) {
            return; // ADR-028: nothing a plugin writes is applied to a mod-vetoed event
        }
        chat.message(event.getMessage());
        chat.cancelled(event.isCancelled());
    }
}
